package com.example.notepadhd.text

import com.example.notepadhd.data.LineEnding
import com.example.notepadhd.data.TextEncoding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * 行偏移索引 —— 大文件加载的核心。
 *
 * 【大文件方案与取舍】
 * 建立索引时只做一次流式扫描（256KB 分块），把每一行的起始字节偏移记入 LongArray，
 * 之后读取任意一行都是 O(1) 定位 + 一次小读取 + 一次解码，与文件总大小无关。
 * - 内存占用约为 行数 × 20 字节，100MB 日志（约 100 万行）约 20MB，平板可承受；
 * - 文本正文永不整体进内存，LazyColumn 只渲染可见行，因此滚动不随文件变大而变慢；
 * - UTF-16 以 2 字节为单位识别换行，避免把 0A00 误判成两个换行；
 * - GBK/UTF-8/ANSI 的多字节序列中没有 0A/0D，按字节扫描安全。
 *
 * 这里的 [starts]/[ends] 都是"字节偏移"，行内容通过 [readLine] 按需从源解码。
 */
class LineIndex private constructor(
    val starts: LongArray,      // 每行第一个字节的偏移
    val ends: LongArray,        // 每行最后一个内容字节的偏移（不含换行符）
    val newlineLengths: ByteArray, // 该行之后换行符的字节数（0 = 末行无换行）
    val fileLength: Long,
    val encoding: TextEncoding,
    val detectedEnding: LineEnding
) {
    val lineCount: Int get() = starts.size

    fun startOf(line: Int): Long = starts[line]
    fun endOf(line: Int): Long = ends[line]
    fun contentLength(line: Int): Int = (ends[line] - starts[line]).toInt()

    /** 读取并解码第 [line] 行（0-based），不含换行符。 */
    fun readLine(source: RandomAccessByteSource, line: Int): String {
        if (line !in 0 until lineCount) return ""
        val len = contentLength(line)
        if (len <= 0) return ""
        val buf = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = source.read(starts[line] + off, buf, off, len - off)
            if (n <= 0) break
            off += n
        }
        // UTF-8 BOM 头需跳过，否则第一行前面会出现不可见字符
        return String(buf, 0, off, encoding.charset).removePrefix("\uFEFF")
    }

    companion object {
        private const val CHUNK = 256 * 1024

        /**
         * 后台流式建立索引。分词规则与 Notepad++ 一致：LF / CR / CRLF 都算换行。
         */
        suspend fun build(source: RandomAccessByteSource, encoding: TextEncoding): LineIndex =
            withContext(Dispatchers.IO) {
                val starts = ArrayList<Long>(1024)
                val ends = ArrayList<Long>(1024)
                val nlLens = ArrayList<Byte>(1024)
                var crlf = 0; var lf = 0; var cr = 0

                val total = source.length
                val buf = ByteArray(CHUNK)
                var cursor = 0L          // 下一个待处理字节的全局偏移
                var lineStart = 0L

                val twoByte = encoding == TextEncoding.UTF_16LE || encoding == TextEncoding.UTF_16BE
                val bigEndian = encoding == TextEncoding.UTF_16BE

                if (total == 0L) {
                    // 空文件也视为 1 行，与 Notepad++ 一致
                    starts.add(0); ends.add(0); nlLens.add(0)
                }

                while (cursor < total) {
                    coroutineContext.ensureActive()
                    val want = minOf(CHUNK, (total - cursor).toInt())
                    val n = source.read(cursor, buf, 0, want)
                    if (n <= 0) break
                    // 末尾 4 字节可能与下一块拼成完整换行符，留到下一轮处理（cursor 只前进 safe）
                    val safe = if (n < want) n else (n - 4).coerceAtLeast(1)

                    var i = 0
                    while (i < safe) {
                        val g = cursor + i              // 当前字节全局偏移
                        if (!twoByte) {
                            val b = buf[i].toInt() and 0xFF
                            if (b == 0x0D) {            // CR
                                val isCrlf = i + 1 < safe && (buf[i + 1].toInt() and 0xFF) == 0x0A
                                ends.add(g); starts.add(lineStart); nlLens.add((if (isCrlf) 2 else 1).toByte())
                                if (isCrlf) { crlf++; i++ } else cr++
                                lineStart = g + if (isCrlf) 2 else 1
                            } else if (b == 0x0A) {      // LF
                                ends.add(g); starts.add(lineStart); nlLens.add(1)
                                lf++; lineStart = g + 1
                            }
                            i++
                        } else {
                            // UTF-16：按 2 字节 code unit 判定
                            if (i + 1 >= safe) break
                            val cu = if (bigEndian)
                                ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
                            else
                                (buf[i].toInt() and 0xFF) or ((buf[i + 1].toInt() and 0xFF) shl 8)
                            if (cu == 0x0D || cu == 0x0A) {
                                var nlBytes = 2
                                var countAsCrlf = false
                                if (cu == 0x0D && i + 3 < safe) {
                                    val next = if (bigEndian)
                                        ((buf[i + 2].toInt() and 0xFF) shl 8) or (buf[i + 3].toInt() and 0xFF)
                                    else
                                        (buf[i + 2].toInt() and 0xFF) or ((buf[i + 3].toInt() and 0xFF) shl 8)
                                    if (next == 0x0A) { nlBytes = 4; countAsCrlf = true }
                                }
                                ends.add(g); starts.add(lineStart); nlLens.add(nlBytes.toByte())
                                if (countAsCrlf) { crlf++; i += 2 } else if (cu == 0x0D) cr++ else lf++
                                lineStart = g + nlBytes
                                i += 2
                            } else i += 2
                        }
                    }
                    cursor += safe
                }
                // 文件以换行符结尾时，末尾还有一个"空的最后一行"（Notepad++ 行为）
                if (lineStart <= total && (starts.isEmpty() || lineStart > starts.last())) {
                    ends.add(total); starts.add(lineStart); nlLens.add(0)
                }
                val dominant = when (maxOf(crlf, lf, cr)) {
                    crlf -> LineEnding.CRLF
                    lf -> LineEnding.LF
                    cr -> LineEnding.CR
                    else -> LineEnding.CRLF
                }
                LineIndex(
                    starts = starts.toLongArray(),
                    ends = ends.toLongArray(),
                    newlineLengths = nlLens.toByteArray(),
                    fileLength = total,
                    encoding = encoding,
                    detectedEnding = dominant
                )
            }
    }
}
