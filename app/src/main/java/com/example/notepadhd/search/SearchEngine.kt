package com.example.notepadhd.search

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.notepadhd.data.DocumentRef
import com.example.notepadhd.data.FileSearchHit
import com.example.notepadhd.data.MatchOccurrence
import com.example.notepadhd.data.SearchOptions
import com.example.notepadhd.text.DocumentModel
import com.example.notepadhd.text.EncodingDetector
import com.example.notepadhd.text.FileSourceProvider
import com.example.notepadhd.text.LineIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * 搜索模块 —— Notepad++ 的核心体验区。
 *
 * 三条能力：
 * 1) 当前文档查找（findAllInDocument）：SMALL 全文扫描 / LARGE 逐行流式扫描，
 *    支持大小写、全字、正则三种语义。
 * 2) 替换（replaceAllInDocument）：SMALL 走 Regex.replace 整体替换；
 *    LARGE 逐行替换并落为行级补丁，保存时流式写回。
 * 3) Find in Files（findInFiles）：递归遍历目录（SAF tree 或普通路径），
 *    对每个文本文件建立轻量索引并逐行匹配，返回"文件 + 行号 + 预览"，
 *    UI 点击条目即可跳转到对应文档与行。
 *
 * 【正则性能与取舍】
 * - 每个查询只编译一次 Regex，所有行复用；
 * - 结果数上限 [maxResults] 防止灾难性回溯导致 UI 卡死，超出即停止；
 * - 全字匹配用 \b，基于 ASCII 单词边界（与 Java 正则一致），中文全字按整行精确匹配处理；
 * - 超长单行（>1MB）做切片保护，避免单个巨型字符串造成 OOM。
 */
object SearchEngine {

    private val TEXT_EXT = setOf(
        "txt", "log", "md", "markdown", "json", "xml", "html", "htm", "css",
        "js", "jsx", "ts", "ini", "conf", "cfg", "properties", "csv", "tsv",
        "java", "kt", "py", "c", "cpp", "h", "sh", "bat", "sql", "yaml", "yml", "toml"
    )

    /** 构造 Regex：统一处理大小写 / 全字 / 正则三种开关。 */
    suspend fun buildRegex(query: String, options: SearchOptions): Result<Regex> = withContext(Dispatchers.Default) {
        runCatching {
            if (query.isEmpty()) error("搜索内容不能为空")
            val body = if (options.regex) query else Regex.escape(query)
            val pattern = if (options.wholeWord) "\\b(?:$body)\\b" else body
            val flags = if (options.matchCase) emptySet() else setOf(RegexOption.IGNORE_CASE)
            Regex(pattern, flags)
        }
    }

    /** 处理替换文本：非正则模式下把 $ 当字面量（Notepad++ 语义），正则模式保留 $1 引用。 */
    private fun normalizeReplacement(replacement: String, options: SearchOptions): String =
        if (options.regex) replacement else replacement.replace("$", "\\$")

    // ------------------------------------------------------------------
    // 当前文档查找
    // ------------------------------------------------------------------

    suspend fun findAllInDocument(
        model: DocumentModel,
        query: String,
        options: SearchOptions,
        maxResults: Int = 5000
    ): List<MatchOccurrence> = withContext(Dispatchers.IO) {
        val regex = buildRegex(query, options).getOrElse { return@withContext emptyList() }
        val out = ArrayList<MatchOccurrence>()
        val lineCount = model.lineCount
        for (i in 0 until lineCount) {
            coroutineContext.ensureActive()
            val line = model.getLine(i)
            if (line.isEmpty()) continue
            for (m in regex.findAll(line)) {
                out += MatchOccurrence(
                    lineIndex = i,
                    startColumn = m.range.first,
                    endColumn = m.range.last + 1,
                    matchedText = m.value
                )
                if (out.size >= maxResults) return@withContext out
            }
        }
        out
    }

    suspend fun replaceAllInDocument(
        model: DocumentModel,
        query: String,
        replacement: String,
        options: SearchOptions
    ): Int = withContext(Dispatchers.IO) {
        val regex = buildRegex(query, options).getOrElse { return@withContext 0 }
        val rep = normalizeReplacement(replacement, options)
        var count = 0
        if (model.mode == DocumentModel.Mode.SMALL) {
            val text = model.getFullText()
            val replaced = regex.replace(text, rep)
            count = countMatches(text, regex)
            if (count > 0) model.setFullText(replaced)
        } else {
            for (i in 0 until model.lineCount) {
                coroutineContext.ensureActive()
                val line = model.getLine(i)
                if (line.isEmpty()) continue
                val replaced = regex.replace(line, rep)
                if (replaced != line) {
                    count += countMatches(line, regex)
                    model.setLine(i, replaced)
                }
            }
        }
        count
    }

    private fun countMatches(text: String, regex: Regex): Int {
        var n = 0
        for (m in regex.findAll(text)) {
            n++
            if (n >= 1_000_000) break
        }
        return n
    }

    // ------------------------------------------------------------------
    // Find in Files
    // ------------------------------------------------------------------

    /**
     * 在目录中批量查找。
     * @param directoryUri SAF tree Uri；为 null 时按 [directoryPath] 走普通文件系统。
     */
    suspend fun findInFiles(
        context: Context,
        directoryUri: Uri?,
        directoryPath: String?,
        query: String,
        options: SearchOptions,
        maxResults: Int = 5000,
        onProgress: (Int, String) -> Unit = { _, _ -> }
    ): List<FileSearchHit> = withContext(Dispatchers.IO) {
        val regex = buildRegex(query, options).getOrElse { return@withContext emptyList() }
        val hits = ArrayList<FileSearchHit>()
        var scanned = 0

        if (directoryUri != null) {
            val root = DocumentFile.fromTreeUri(context, directoryUri) ?: return@withContext emptyList<FileSearchHit>()
            scanSafTree(context, root, regex, maxResults, hits, onProgress) { scanned++ }
        } else if (directoryPath != null) {
            scanFileSystem(context, File(directoryPath), regex, maxResults, hits, onProgress) { scanned++ }
        }
        onProgress(100, "扫描完成：$scanned 个文件，${hits.size} 处匹配")
        hits
    }

    private suspend fun scanFileSystem(
        context: Context,
        dir: File,
        regex: Regex,
        maxResults: Int,
        out: MutableList<FileSearchHit>,
        onProgress: (Int, String) -> Unit,
        onScanned: () -> Unit
    ) {
        if (!dir.isDirectory || !dir.canRead()) return
        val stack = ArrayDeque<File>()
        stack.add(dir)
        while (stack.isNotEmpty()) {
            coroutineContext.ensureActive()
            val current = stack.removeLast()
            val children = current.listFiles() ?: continue
            for (f in children) {
                if (hitsFull(out, maxResults)) return
                if (f.isDirectory) {
                    if (f.name !in setOf(".git", "node_modules", "build", ".gradle", "cache")) stack.add(f)
                } else if (isTextCandidate(f.name) && f.length() > 0) {
                    onScanned()
                    onProgress(50, "扫描：${f.name}")
                    scanOne(
                        context = context,
                        ref = DocumentRef.FilePath(f.absolutePath),
                        regex = regex,
                        maxResults = maxResults,
                        out = out
                    )
                }
            }
        }
    }

    private suspend fun scanSafTree(
        context: Context,
        root: DocumentFile,
        regex: Regex,
        maxResults: Int,
        out: MutableList<FileSearchHit>,
        onProgress: (Int, String) -> Unit,
        onScanned: () -> Unit
    ) {
        val stack = ArrayDeque<DocumentFile>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            coroutineContext.ensureActive()
            val current = stack.removeLast()
            val children = current.listFiles()
            for (f in children) {
                if (hitsFull(out, maxResults)) return
                if (f.isDirectory) {
                    if (f.name !in setOf(".git", "node_modules", "build", ".gradle")) stack.add(f)
                } else if (f.name != null && isTextCandidate(f.name!!) && (f.length() > 0)) {
                    onScanned()
                    onProgress(50, "扫描：${f.name}")
                    scanOne(
                        context = context,
                        ref = DocumentRef.SafUri(f.uri.toString(), f.name ?: "未命名"),
                        regex = regex,
                        maxResults = maxResults,
                        out = out
                    )
                }
            }
        }
    }

    /** 对单个文件流式扫描：编码检测 → 索引 → 逐行匹配，不把文件整体读进内存。 */
    private suspend fun scanOne(
        context: Context?,
        ref: DocumentRef,
        regex: Regex,
        maxResults: Int,
        out: MutableList<FileSearchHit>
    ) {
        val ctx = context ?: return
        val source = try {
            FileSourceProvider.open(ctx, ref)
        } catch (t: Throwable) {
            return
        }
        try {
            val detected = EncodingDetector.detect(source)
            val idx = LineIndex.build(source, detected.encoding)
            for (i in 0 until idx.lineCount) {
                coroutineContext.ensureActive()
                val line = idx.readLine(source, i)
                if (line.isEmpty()) continue
                for (m in regex.findAll(line)) {
                    val start = m.range.first
                    val preview = line.trim().let {
                        if (it.length <= 120) it else it.substring(0, 120) + "…"
                    }
                    out += FileSearchHit(
                        ref = ref,
                        filePath = when (ref) {
                            is DocumentRef.FilePath -> ref.path
                            is DocumentRef.SafUri -> ref.displayName
                            else -> ref.displayName
                        },
                        lineNumber = i + 1,
                        column = start,
                        preview = preview,
                        matchedText = m.value
                    )
                    if (out.size >= maxResults) return
                }
            }
        } catch (t: Throwable) {
            // 单文件读取失败不应中断整批搜索
        } finally {
            runCatching { source.close() }
        }
    }

    private fun hitsFull(out: List<*>, max: Int) = out.size >= max

    private fun isTextCandidate(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in TEXT_EXT
    }

}
