package com.example.notepadhd.text

import com.example.notepadhd.data.TextEncoding
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * 编码自动识别。
 *
 * 取舍说明：
 * 1) 优先靠 BOM 判定 UTF-8 / UTF-16(最可靠)；
 * 2) 无 BOM 时,先用严格 UTF-8 解码探测头部 32KB,全部合法则判 UTF-8；
 * 3) 否则尝试 GBK(GB2312 是其子集),再失败则按 ANSI(Windows-1252)兜底——
 *    单字节编码永远能解码,保证"任何字节流都能打开",不会出现乱码导致的崩溃。
 * 4) GBK 与 ANSI 的区分在统计意义上不可能 100% 准确,因此 UI 提供手动切换编码入口,
 *    识别结果仅作为默认猜测。这与 Notepad++ 的行为一致。
 */
object EncodingDetector {

    private const val PROBE_BYTES = 32 * 1024

    fun detect(input: RandomAccessByteSource): DetectResult {
        val head = ByteArray(minOf(PROBE_BYTES, input.length.toInt().coerceAtLeast(0)))
        var read = 0
        while (read < head.size) {
            val n = input.read(read.toLong(), head, read, head.size - read)
            if (n <= 0) break
            read += n
        }
        val bytes = head.copyOf(read)
        return detectBytes(bytes)
    }

    fun detectBytes(bytes: ByteArray): DetectResult {
        if (bytes.size >= 3 &&
            (bytes[0].toInt() and 0xFF) == 0xEF &&
            (bytes[1].toInt() and 0xFF) == 0xBB &&
            (bytes[2].toInt() and 0xFF) == 0xBF
        ) {
            return DetectResult(TextEncoding.UTF_8, true)
        }
        if (bytes.size >= 2) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) return DetectResult(TextEncoding.UTF_16LE, true)
            if (b0 == 0xFE && b1 == 0xFF) return DetectResult(TextEncoding.UTF_16BE, true)
        }

        // UTF-16 无 BOM:统计偶数/奇数位上的 0x00 比例,谁多谁是高位字节
        if (bytes.size >= 64) {
            var evenZero = 0; var oddZero = 0
            var i = 0
            while (i + 1 < bytes.size) {
                if (bytes[i] == 0.toByte()) evenZero++
                if (bytes[i + 1] == 0.toByte()) oddZero++
                i += 2
            }
            if (evenZero > bytes.size / 8 && evenZero > oddZero * 2) {
                return DetectResult(TextEncoding.UTF_16LE, false)
            }
            if (oddZero > bytes.size / 8 && oddZero > evenZero * 2) {
                return DetectResult(TextEncoding.UTF_16BE, false)
            }
        }

        if (isValid(bytes, StandardCharsets.UTF_8)) return DetectResult(TextEncoding.UTF_8, false)
        if (isValid(bytes, gbkCharset())) return DetectResult(TextEncoding.GBK, false)
        return DetectResult(TextEncoding.ANSI, false)
    }

    private fun isValid(bytes: ByteArray, charset: java.nio.charset.Charset): Boolean {
        val decoder = charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        // 探测缓冲区尾部可能截断在一个多字节字符中间（GBK 双字节 / UTF-8 三字节）。
        // 依次尝试保留全部、去掉末尾 1~3 字节，任一能严格解码即判为该编码。
        // 此前直接砍掉固定 3 字节会把恰好横跨边界的 GBK 双字节序列切断，
        // 导致 GBK 被误判成 ANSI（表现为中文乱码），这里修正。
        for (trim in 0..3) {
            val len = bytes.size - trim
            if (len <= 0) continue
            try {
                decoder.reset()
                decoder.decode(ByteBuffer.wrap(bytes, 0, len))
                return true
            } catch (t: Throwable) {
                // 继续尝试更短的尾部
            }
        }
        return false
    }

    private fun gbkCharset(): java.nio.charset.Charset =
        try { java.nio.charset.Charset.forName("GBK") } catch (t: Throwable) { Charsets.UTF_8 }

    data class DetectResult(val encoding: TextEncoding, val hasBom: Boolean)
}

/**
 * 随机字节读取抽象 —— 同时适配普通文件与 SAF 文档。
 *
 * SAF 的 Uri 不能直接用 RandomAccessFile 打开,但通过 ContentResolver.openFileDescriptor
 * 拿到的 ParcelFileDescriptor 底层通常是一个可 seek 的真实 fd；用 FileChannel 统一读写,
 * 从而让"大文件分页索引 + 按需读取"与存储来源解耦。
 *
 * 注意（取舍）：少数 SAF Provider 返回的是管道型 fd（不可 seek）。此时实现方需回退为
 * "一次性缓存到应用私有目录再建立索引",在 FileSourceProvider 中处理并注释。
 */
interface RandomAccessByteSource : AutoCloseable {
    val length: Long
    fun read(position: Long, buffer: ByteArray, offset: Int, count: Int): Int
}
