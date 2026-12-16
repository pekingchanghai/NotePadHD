package com.example.notepadhd.text

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.notepadhd.data.DocumentRef
import com.example.notepadhd.data.LineEnding
import com.example.notepadhd.data.MatchOccurrence
import com.example.notepadhd.data.SearchOptions
import com.example.notepadhd.data.TextEncoding
import com.example.notepadhd.search.SearchEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.Charset

/**
 * 单个打开的文档模型。
 *
 * 【双模式策略 —— 对应"大文件禁止全量读入"】
 * - SMALL（< [SMALL_FILE_LIMIT]）：全文放进内存，使用 Compose TextField 获得完整编辑体验
 *   （自由光标、跨行选区、输入法、原生撤销重做语义），同时保留自己的撤销栈。
 * - LARGE：只保留 [LineIndex] 行偏移索引 + 行级修改补丁（HashMap<行号,新文本>），
 *   正文按需读取。Find/Replace 逐行流式进行，保存时逐行重写临时文件，堆内存始终只占单行。
 *   取舍：大文件模式为行编辑模型（点击行编辑、不跨行），因为连续文本组件必须持有全文，
 *   与"数十 MB 不 OOM"不可兼得。此取舍在 README 与代码注释中明确说明，未砍掉查找/替换/跳转功能。
 */
class DocumentModel(
    private val context: Context,
    val ref: DocumentRef,
    private val defaultEncoding: TextEncoding,
    private val tabWidth: Int,
    private val onDirtyChanged: (DocumentModel) -> Unit = {}
) {
    companion object {
        const val SMALL_FILE_LIMIT = 1024L * 1024L   // 1MB 以下走全量编辑
        const val MAX_UNDO = 40
    }

    enum class Mode { SMALL, LARGE }

    var mode by mutableStateOf(Mode.SMALL)
        private set
    var encoding by mutableStateOf(defaultEncoding)
        private set
    var lineEnding by mutableStateOf(LineEnding.CRLF)
        private set
    var isDirty by mutableStateOf(false)
        private set
    var lineCount by mutableIntStateOf(1)
        private set
    var sizeBytes by mutableStateOf(0L)
        private set
    /** 内容版本号：任何编辑都会 +1，UI 依赖它触发重组。 */
    var revision by mutableIntStateOf(0)
        private set

    private var source: RandomAccessByteSource? = null
    private var index: LineIndex? = null

    // ---- SMALL 模式状态 ----
    private var fullText: String = ""
    /** 行起始偏移缓存：随 fullText 引用变化惰性重建，避免 getLine/匹配偏移 O(N²) 扫描。 */
    private var smallStartsSource: String? = null
    private var smallStarts = IntArray(0)
    private var undoStack = ArrayDeque<Edit>()
    private var redoStack = ArrayDeque<Edit>()

    // ---- LARGE 模式状态 ----
    private val lineEdits = HashMap<Int, String>()
    private val lineCache = object : LinkedHashMap<Int, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, String>?): Boolean = size > 256
    }

    sealed class Edit {
        data class WholeText(val before: String, val after: String) : Edit()
        data class OneLine(val line: Int, val before: String?, val after: String) : Edit()
    }

    /** 打开文档：检测编码 → 建立索引 → 决定是否全量载入。 */
    suspend fun load(forcedEncoding: TextEncoding? = null): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val src = FileSourceProvider.open(context, ref)
            source = src
            sizeBytes = src.length
            val detected = if (forcedEncoding != null) {
                EncodingDetector.DetectResult(forcedEncoding, false)
            } else EncodingDetector.detect(src)
            encoding = detected.encoding
            val idx = LineIndex.build(src, encoding)
            index = idx
            lineEnding = idx.detectedEnding
            lineCount = idx.lineCount
            mode = if (src.length <= SMALL_FILE_LIMIT) Mode.SMALL else Mode.LARGE

            if (mode == Mode.SMALL) {
                val sb = StringBuilder()
                for (i in 0 until idx.lineCount) {
                    sb.append(idx.readLine(src, i))
                    if (i < idx.lineCount - 1) sb.append('\n')
                }
                fullText = sb.toString()
            }
            isDirty = false
            undoStack.clear(); redoStack.clear(); lineEdits.clear(); lineCache.clear()
            bump()
            Unit
        }.onFailure {
            // 打开失败时释放已占用资源
            runCatching { source?.close() }
            source = null
        }
    }

    private fun bump() {
        revision++
        onDirtyChanged(this)
    }

    private fun markDirty() {
        if (!isDirty) isDirty = true
        bump()
    }

    // ------------------------------------------------------------------
    // 读取
    // ------------------------------------------------------------------

    /** 小文件全文（仅 SMALL 模式调用）。 */
    fun getFullText(): String = fullText

    /** 统一设置全文（仅 SMALL 模式）。用于 TextField onValueChange。 */
    fun setFullText(next: String, recordUndo: Boolean = true) {
        if (mode != Mode.SMALL || next == fullText) return
        if (recordUndo) {
            pushUndo(Edit.WholeText(fullText, next))
            redoStack.clear()
        }
        fullText = next
        lineCount = if (next.isEmpty()) 1 else next.count { it == '\n' } + 1
        markDirty()
    }

    /** 按行读取（两种模式都可用，LARGE 时按需从磁盘解码）。 */
    fun getLine(i: Int): String {
        if (i !in 0 until lineCount) return ""
        return when (mode) {
            Mode.SMALL -> {
                val starts = ensureSmallStarts()
                val start = starts.getOrElse(i) { return "" }
                val end = if (i + 1 < starts.size) starts[i + 1] - 1 else fullText.length
                fullText.substring(start, end.coerceAtLeast(start))
            }
            Mode.LARGE -> {
                lineEdits[i] ?: lineCache[i] ?: run {
                    val idx = index
                    val src = source
                    val text = if (idx != null && src != null) idx.readLine(src, i) else ""
                    lineCache[i] = text
                    text
                }
            }
        }
    }

    private fun ensureSmallStarts(): IntArray {
        if (smallStartsSource !== fullText) {
            val s = fullText
            val count = if (s.isEmpty()) 1 else s.count { it == '\n' } + 1
            val arr = IntArray(count)
            var line = 1
            for (pos in s.indices) {
                if (s[pos] == '\n' && line < count) {
                    arr[line] = pos + 1
                    line++
                }
            }
            smallStarts = arr
            smallStartsSource = s
        }
        return smallStarts
    }

    /** SMALL 模式某行在全文中的起始字符偏移（O(1)）。供匹配高亮换算用。 */
    fun lineStartOffset(i: Int): Int {
        if (mode != Mode.SMALL) return 0
        return ensureSmallStarts().getOrElse(i) { 0 }
    }

    /** 大文件模式：替换单行（可含制表符，不含换行）。 */
    fun setLine(i: Int, text: String) {
        if (mode != Mode.LARGE || i !in 0 until lineCount) return
        val old = lineEdits[i] ?: getLine(i)
        if (old == text) return
        pushUndo(Edit.OneLine(i, old, text))
        redoStack.clear()
        lineEdits[i] = text
        lineCache[i] = text
        markDirty()
    }

    private fun pushUndo(edit: Edit) {
        undoStack.addLast(edit)
        while (undoStack.size > MAX_UNDO) undoStack.removeFirst()
    }

    fun canUndo(): Boolean = undoStack.isNotEmpty()
    fun canRedo(): Boolean = redoStack.isNotEmpty()

    fun undo(): Boolean {
        val edit = undoStack.removeLastOrNull() ?: return false
        when (edit) {
            is Edit.WholeText -> {
                redoStack.addLast(Edit.WholeText(fullText, edit.before))
                fullText = edit.before
                lineCount = if (fullText.isEmpty()) 1 else fullText.count { it == '\n' } + 1
            }
            is Edit.OneLine -> {
                redoStack.addLast(Edit.OneLine(edit.line, lineEdits[edit.line] ?: getLine(edit.line), edit.before ?: ""))
                if (edit.before == null) lineEdits.remove(edit.line)
                else lineEdits[edit.line] = edit.before
                lineCache.remove(edit.line)
            }
        }
        markDirty(); return true
    }

    fun redo(): Boolean {
        val edit = redoStack.removeLastOrNull() ?: return false
        when (edit) {
            is Edit.WholeText -> {
                undoStack.addLast(Edit.WholeText(fullText, edit.after))
                fullText = edit.after
                lineCount = if (fullText.isEmpty()) 1 else fullText.count { it == '\n' } + 1
            }
            is Edit.OneLine -> {
                undoStack.addLast(Edit.OneLine(edit.line, lineEdits[edit.line] ?: getLine(edit.line), edit.after))
                lineEdits[edit.line] = edit.after
                lineCache[edit.line] = edit.after
            }
        }
        markDirty(); return true
    }

    // ------------------------------------------------------------------
    // 编辑辅助
    // ------------------------------------------------------------------

    /** Tab 键插入的内容，受"Tab 替换为空格"与宽度设置控制。 */
    fun tabInsertion(insertSpaces: Boolean): String =
        if (insertSpaces) " ".repeat(tabWidth) else "\t"

    /** 转换换行符（会标脏，保存时生效）。 */
    fun convertLineEnding(target: LineEnding) {
        if (mode == Mode.SMALL) {
            val normalized = fullText.replace("\r\n", "\n").replace('\r', '\n')
            val next = when (target) {
                LineEnding.LF -> normalized
                LineEnding.CR -> normalized.replace('\n', '\r')
                LineEnding.CRLF -> normalized.replace("\n", "\r\n")
            }
            setFullText(next)
        }
        lineEnding = target
        markDirty()
    }

    /** 手动切换编码：重新按目标编码解码。 */
    suspend fun switchEncoding(target: TextEncoding): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val src = FileSourceProvider.open(context, ref)
            source?.close()
            source = src
            val idx = LineIndex.build(src, target)
            index = idx
            encoding = target
            lineEnding = idx.detectedEnding
            lineCount = idx.lineCount
            if (mode == Mode.SMALL) {
                val sb = StringBuilder()
                for (i in 0 until idx.lineCount) {
                    sb.append(idx.readLine(src, i))
                    if (i < idx.lineCount - 1) sb.append('\n')
                }
                fullText = sb.toString()
            } else {
                lineEdits.clear(); lineCache.clear()
            }
            bump()
        }
    }

    // ------------------------------------------------------------------
    // 查找 / 替换（当前文档）
    // ------------------------------------------------------------------

    /**
     * 当前文档查找。LARGE 模式逐行扫描，不载入全文。
     * 返回全部匹配；调用方可用 index 做"下一个/上一个"循环跳转。
     */
    suspend fun findAll(query: String, options: SearchOptions, maxResults: Int): List<MatchOccurrence> =
        withContext(Dispatchers.IO) {
            SearchEngine.findAllInDocument(this@DocumentModel, query, options, maxResults)
        }

    /** 替换全部；返回替换次数。 */
    suspend fun replaceAll(query: String, replacement: String, options: SearchOptions): Int =
        withContext(Dispatchers.IO) {
            SearchEngine.replaceAllInDocument(this@DocumentModel, query, replacement, options)
        }

    // ------------------------------------------------------------------
    // 保存
    // ------------------------------------------------------------------

    /** 保存到原位置。LARGE 模式逐行写临时文件后原子替换，堆内存只占单行。 */
    suspend fun save(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            when (ref) {
                is DocumentRef.NewDocument -> error("新文档请另存为")
                else -> {
                    if (mode == Mode.SMALL) {
                        FileSourceProvider.writeAll(context, ref, encodeText(fullText)).getOrThrow()
                    } else {
                        val tmp = writeLargeToTempFile()
                        FileSourceProvider.writeFromTemp(context, ref, tmp).getOrThrow()
                    }
                    isDirty = false
                    bump()
                }
            }
        }
    }

    /** 另存为指定文档：把当前内容编码后写出，并把本模型指向新文档。 */
    suspend fun saveAs(target: DocumentRef): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (mode == Mode.SMALL) {
                FileSourceProvider.writeAll(context, target, encodeText(fullText)).getOrThrow()
            } else {
                val tmp = writeLargeToTempFile()
                FileSourceProvider.writeFromTemp(context, target, tmp).getOrThrow()
            }
            isDirty = false
            bump()
        }
    }

    /** 把 LARGE 模式内容逐行写入临时文件，返回临时文件；流式写盘避免 OOM。 */
    private fun writeLargeToTempFile(): File {
        val idx = index ?: error("索引尚未建立")
        val tmp = File(context.cacheDir, "save_${ref.id.hashCode()}.tmp")
        val nl = lineEnding.bytes
        var bomWritten = false
        FileOutputStream(tmp).use { out ->
            for (i in 0 until idx.lineCount) {
                val line = if (lineEdits.containsKey(i)) lineEdits[i]!! else idx.readLine(source!!, i)
                var bytes = line.toByteArray(encoding.charset)
                if (!bomWritten && encoding == TextEncoding.UTF_8) {
                    bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + bytes
                } else if (!bomWritten && encoding == TextEncoding.UTF_16LE) {
                    bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + bytes
                } else if (!bomWritten && encoding == TextEncoding.UTF_16BE) {
                    bytes = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + bytes
                }
                bomWritten = true
                out.write(bytes)
                if (i < idx.lineCount - 1) out.write(nl)
            }
        }
        return tmp
    }

    private fun encodeText(text: String): ByteArray {
        var bytes = text.toByteArray(encoding.charset)
        if (encoding == TextEncoding.UTF_8) bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + bytes
        else if (encoding == TextEncoding.UTF_16LE) bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + bytes
        else if (encoding == TextEncoding.UTF_16BE) bytes = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + bytes
        return bytes
    }

    fun close() {
        runCatching { source?.close() }
        source = null
    }
}
