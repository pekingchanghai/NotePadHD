package com.example.notepadhd.text

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.notepadhd.data.DocumentRef
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.channels.FileChannel

/**
 * 把 [DocumentRef] 打开为可随机访问的字节源。
 *
 * 内部存储文件：RandomAccessFile + FileChannel，天然支持 seek。
 * SAF 文档：先用 openFileDescriptor("r") 得到 fd，再包一层 FileInputStream。
 *   绝大多数系统文档提供者（Downloads / Documents / 外置 SD）给出的 fd 可 seek；
 *   若检测到 length<0 或 seek 异常（管道型 fd），回退方案是把文档复制进
 *   cacheDir/saf_staging/<hash> 再建立索引，牺牲一次拷贝换取随机访问能力——
 *   这样 Find in Files 与大文件分页对 SAF 依然可用，而不是砍掉功能。
 */
object FileSourceProvider {

    fun open(context: Context, ref: DocumentRef): RandomAccessByteSource {
        return when (ref) {
            is DocumentRef.FilePath -> FileBackedSource(File(ref.path))
            is DocumentRef.SafUri -> openSaf(context, ref.uri)
            is DocumentRef.NewDocument -> InMemorySource(ByteArray(0))
        }
    }

    private fun openSaf(context: Context, uri: Uri): RandomAccessByteSource {
        val pfd = try {
            context.contentResolver.openFileDescriptor(uri, "r")
        } catch (t: Throwable) {
            null
        }
        if (pfd != null) {
            try {
                val ch = FileInputStream(pfd.fileDescriptor).channel
                if (ch.size() >= 0) {
                    return object : RandomAccessByteSource {
                        override val length: Long get() = ch.size()
                        override fun read(position: Long, buffer: ByteArray, offset: Int, count: Int): Int {
                            if (position >= length) return -1
                            val bb = java.nio.ByteBuffer.wrap(buffer, offset, count)
                            return ch.read(bb, position)
                        }
                        override fun close() { ch.close(); pfd.close() }
                    }
                }
            } catch (t: Throwable) {
                // fall through 到 staging 回退
            }
        }
        // 回退：把 SAF 文档流式复制进应用私有缓存，再按普通文件随机访问
        val staging = File(context.cacheDir, "saf_staging")
        staging.mkdirs()
        val target = File(staging, uri.toString().hashCode().toString() + ".bin")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { out -> input.copyTo(out, 256 * 1024) }
        } ?: return InMemorySource(ByteArray(0))
        return FileBackedSource(target)
    }

    /** 写入字节到指定文档（保存）。SAF 走 OutputStream，普通文件走 RandomAccessFile。 */
    fun writeAll(context: Context, ref: DocumentRef, bytes: ByteArray): Result<Unit> = runCatching {
        when (ref) {
            is DocumentRef.FilePath -> {
                val f = File(ref.path)
                f.parentFile?.mkdirs()
                RandomAccessFile(f, "rw").use { raf ->
                    raf.setLength(0)
                    raf.write(bytes)
                }
            }
            is DocumentRef.SafUri -> {
                context.contentResolver.openOutputStream(ref.uri, "wt")?.use { out ->
                    out.write(bytes)
                } ?: error("无法获取 SAF 文档写权限")
            }
            is DocumentRef.NewDocument -> error("新建文档请用 SaveAs")
        }
    }

    /**
     * 从临时文件流式写出到目标文档 —— 大文件保存走这里，绝不 readBytes()，
     * 保证 50MB+ 文档保存时堆内存依然只占一个缓冲区。
     */
    fun writeFromTemp(context: Context, ref: DocumentRef, tmp: File): Result<Unit> = runCatching {
        when (ref) {
            is DocumentRef.FilePath -> {
                val target = File(ref.path)
                target.parentFile?.mkdirs()
                tmp.copyTo(target, overwrite = true)
            }
            is DocumentRef.SafUri -> {
                context.contentResolver.openOutputStream(ref.uri, "wt")?.use { out ->
                    FileInputStream(tmp).use { input -> input.copyTo(out, 256 * 1024) }
                } ?: error("无法获取 SAF 文档写权限")
            }
            is DocumentRef.NewDocument -> error("新文档请用 SaveAs")
        }
    }

    /** 新建/另存为：返回用户可见的显示名。 */
    fun displayNameOf(ref: DocumentRef): String = ref.displayName
}

/** 基于本地文件的随机访问源。 */
class FileBackedSource(file: File) : RandomAccessByteSource {
    private val raf = RandomAccessFile(file, "r")
    private val channel: FileChannel = raf.channel
    override val length: Long get() = raf.length()
    override fun read(position: Long, buffer: ByteArray, offset: Int, count: Int): Int {
        if (position >= length) return -1
        val bb = java.nio.ByteBuffer.wrap(buffer, offset, count)
        return channel.read(bb, position)
    }
    override fun close() { channel.close(); raf.close() }
}

/** 内存源（新建空文档）。 */
class InMemorySource(bytes: ByteArray) : RandomAccessByteSource {
    private val data = bytes
    override val length: Long get() = data.size.toLong()
    override fun read(position: Long, buffer: ByteArray, offset: Int, count: Int): Int {
        if (position >= data.size) return -1
        val n = minOf(count, data.size - position.toInt())
        System.arraycopy(data, position.toInt(), buffer, offset, n)
        return n
    }
    override fun close() { /* nothing */ }
}
