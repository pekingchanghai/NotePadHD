package com.example.notepadhd.data

import android.net.Uri
import java.io.File

/**
 * 全局数据模型定义。
 *
 * 设计取舍说明（对应需求「大文件支持」）：
 * - 文档被抽象为 [DocumentRef]，它只描述"如何定位一个文件"，不持有文本内容。
 * - 文本内容由 text 包的 TextDocument / DocumentModel 负责按需加载，
 *   因此 50MB+ 的日志不会被一次性读进堆内存。
 */

/** 文本编码：覆盖需求中列出的 UTF-8 / GBK / GB2312 / ANSI / UTF-16。 */
enum class TextEncoding(val label: String, val charsetName: String) {
    UTF_8("UTF-8", "UTF-8"),
    GBK("GBK", "GBK"),
    GB2312("GB2312", "GB2312"),
    ANSI("ANSI (Windows-1252)", "windows-1252"),
    UTF_16LE("UTF-16 LE", "UTF-16LE"),
    UTF_16BE("UTF-16 BE", "UTF-16BE");

    val charset: java.nio.charset.Charset
        get() = try {
            java.nio.charset.Charset.forName(charsetName)
        } catch (t: Throwable) {
            Charsets.UTF_8
        }

    companion object {
        val all = entries.toTypedArray()
        fun fromLabel(label: String): TextEncoding = all.firstOrNull { it.label == label } ?: UTF_8
    }
}

/** 换行符类型。自动识别后可一键转换。 */
enum class LineEnding(val label: String, val bytes: ByteArray) {
    LF("LF (Unix)", byteArrayOf(0x0A)),
    CR("CR (Mac)", byteArrayOf(0x0D)),
    CRLF("CRLF (Windows)", byteArrayOf(0x0D, 0x0A));

    companion object {
        fun fromLabel(label: String): LineEnding = entries.firstOrNull { it.label == label } ?: CRLF
    }
}

/**
 * 文档定位符。[id] 全局唯一，用于标签页身份与 ViewModel 状态键。
 * SAF 文档与内部存储文件被统一抽象，便于搜索结果跳转。
 */
sealed class DocumentRef {
    abstract val id: String
    abstract val displayName: String

    /** 普通文件系统路径（内部存储 / 应用私有目录）。 */
    data class FilePath(val path: String) : DocumentRef() {
        override val id: String = "file:$path"
        override val displayName: String get() = File(path).name
    }

    /** SAF 文档（外部存储、下载目录、第三方文档提供者）。 */
    data class SafUri(val uriString: String, override val displayName: String) : DocumentRef() {
        override val id: String = "saf:$uriString"
        val uri: Uri get() = Uri.parse(uriString)
    }

    /** 未保存的新建文档。 */
    data class NewDocument(override val id: String, override val displayName: String) : DocumentRef()
}

/** 搜索选项：当前文档查找、替换、Find in Files 共用同一套语义。 */
data class SearchOptions(
    val matchCase: Boolean = false,
    val wholeWord: Boolean = false,
    val regex: Boolean = false
)

/** 当前文档内的一处匹配。 */
data class MatchOccurrence(
    val lineIndex: Int,
    val startColumn: Int,
    val endColumn: Int,
    val matchedText: String
)

/** Find in Files 结果条目：文件名 + 行号 + 匹配预览，点击可跳转。 */
data class FileSearchHit(
    val ref: DocumentRef,
    val filePath: String,
    val lineNumber: Int,   // 1-based，与 Notepad++ 一致
    val column: Int,       // 0-based
    val preview: String,
    val matchedText: String
)

/** 文件浏览器节点。 */
data class FileNode(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val lastModified: Long,
    val size: Long,
    val canRead: Boolean = true,
    val canWrite: Boolean = true
)

/** SAF 文档节点（用于"文档访问"入口列出的文件）。 */
data class SafNode(
    val displayName: String,
    val uriString: String,
    val lastModified: Long,
    val size: Long,
    val isDirectory: Boolean
)

/** 最近打开记录。 */
data class RecentFile(val ref: DocumentRef, val openedAt: Long)

/** 标签页概要信息（视图层只需要这些元数据）。 */
data class TabInfo(
    val ref: DocumentRef,
    val title: String,
    val isDirty: Boolean,
    val encoding: TextEncoding,
    val lineEnding: LineEnding,
    val lineCount: Int,
    val sizeBytes: Long,
    val isLargeFile: Boolean
)

/** 语法类型，由扩展名推断。 */
enum class SyntaxType(val label: String) {
    PLAIN("纯文本"), JSON("JSON"), XML("XML"), HTML("HTML"),
    JAVASCRIPT("JavaScript"), MARKDOWN("Markdown"), INI("INI"),
    CSV("CSV"), CSS("CSS"), LOG("日志");

    companion object {
        fun fromFileName(name: String): SyntaxType {
            val ext = name.substringAfterLast('.', "").lowercase()
            return when (ext) {
                "json" -> JSON
                "xml", "xsd", "svg" -> XML
                "html", "htm" -> HTML
                "js", "jsx", "ts" -> JAVASCRIPT
                "md", "markdown" -> MARKDOWN
                "ini", "conf", "properties", "cfg" -> INI
                "csv", "tsv" -> CSV
                "css" -> CSS
                "log" -> LOG
                else -> PLAIN
            }
        }
    }
}
