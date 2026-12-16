package com.example.notepadhd.highlight

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.example.notepadhd.data.SyntaxType

/**
 * 轻量语法高亮（零第三方依赖，可离线使用）。
 *
 * 【设计】每种语言定义一组 (正则, 样式) 规则，逐行 tokenize 后合成 AnnotatedString。
 * 只处理"单行内"语法——这对 JSON/XML/HTML/JS/INI/Markdown 的绝大多数场景足够，
 * 且不会把整个文档拉进内存，因而大文件也能逐行高亮而不卡。
 *
 * 【预留扩展入口】自定义高亮配置只需在 [rulesFor] 中增加分支，
 * 或在设置面板读入用户规则 JSON 后构造新的 Rule 列表即可（见 README「扩展说明」）。
 *
 * 配色沿用 Notepad++ 经典深色方案的关键色相：
 * 关键字蓝、字符串橙/红、注释绿、数字紫、标签名浅蓝。
 */
object SyntaxHighlighter {

    data class Rule(val regex: Regex, val style: SpanStyle)

    private val KEYWORD = SpanStyle(color = Color(0xFF569CD6), fontWeight = FontWeight.Bold)   // 蓝
    private val STRING = SpanStyle(color = Color(0xFFCE9178))                                   // 橙
    private val COMMENT = SpanStyle(color = Color(0xFF6A9955), fontStyle = FontStyle.Italic)    // 绿
    private val NUMBER = SpanStyle(color = Color(0xFFB5CEA8))                                   // 紫
    private val TAG = SpanStyle(color = Color(0xFF569CD6))
    private val ATTR = SpanStyle(color = Color(0xFF9CDCFE))
    private val KEY = SpanStyle(color = Color(0xFF9CDCFE))
    private val PUNCT = SpanStyle(color = Color(0xFFD4D4D4))
    private val HEADING = SpanStyle(color = Color(0xFF4EC9B0), fontWeight = FontWeight.Bold)
    private val LINK = SpanStyle(color = Color(0xFF4FC1FF), textDecoration = TextDecoration.Underline)

    private val jsonRules = listOf(
        Rule(Regex("\"(?:\\\\.|[^\"\\\\])*\"\\s*(?=:)"), KEY),                 // key
        Rule(Regex("\"(?:\\\\.|[^\"\\\\])*\""), STRING),                        // string
        Rule(Regex("\\b(?:true|false|null)\\b"), KEYWORD),
        Rule(Regex("-?\\b\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?"), NUMBER),
        Rule(Regex("[{}\\[\\]:,]"), PUNCT)
    )

    private val xmlRules = listOf(
        Rule(Regex("(?s)<!--.*?-->"), COMMENT),
        Rule(Regex("</?[A-Za-z_][\\w:.-]*"), TAG),
        Rule(Regex("[A-Za-z_:-][\\w:.-]*(?==)"), ATTR),
        Rule(Regex("\"[^\"]*\"|'[^']*'"), STRING)
    )

    private val jsRules = listOf(
        Rule(Regex("//.*$"), COMMENT),
        Rule(Regex("/\\*.*?\\*/"), COMMENT),
        Rule(Regex("`(?:\\\\.|[^`\\\\])*`|\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'"), STRING),
        Rule(Regex("\\b(?:function|const|let|var|return|if|else|for|while|class|new|import|export|from|async|await|try|catch|throw|typeof|null|undefined|true|false)\\b"), KEYWORD),
        Rule(Regex("\\b\\d+(?:\\.\\d+)?\\b"), NUMBER)
    )

    private val iniRules = listOf(
        Rule(Regex("^[;#].*$"), COMMENT),
        Rule(Regex("^\\[.*\\]$"), KEYWORD),
        Rule(Regex("^[A-Za-z_][\\w.-]*(?==)"), KEY),
        Rule(Regex("=\\s*.*$"), STRING)
    )

    private val mdRules = listOf(
        Rule(Regex("^#{1,6} .*$"), HEADING),
        Rule(Regex("`[^`]+`"), STRING),
        Rule(Regex("\\[[^]]+\\]\\([^)]+\\)"), LINK),
        Rule(Regex("\\*\\*[^*]+\\*\\*"), SpanStyle(color = Color(0xFFDCDCAA), fontWeight = FontWeight.Bold))
    )

    private val cssRules = listOf(
        Rule(Regex("/\\*.*?\\*/"), COMMENT),
        Rule(Regex("[.#][A-Za-z_][\\w-]*"), KEYWORD),
        Rule(Regex("[A-Za-z-]+(?=\\s*:)"), ATTR),
        Rule(Regex("#[0-9A-Fa-f]{3,8}\\b"), NUMBER),
        Rule(Regex("\\b\\d+(?:px|em|rem|%)?\\b"), NUMBER)
    )

    private fun rulesFor(syntax: SyntaxType): List<Rule> = when (syntax) {
        SyntaxType.JSON -> jsonRules
        SyntaxType.XML, SyntaxType.HTML -> xmlRules
        SyntaxType.JAVASCRIPT -> jsRules
        SyntaxType.INI -> iniRules
        SyntaxType.MARKDOWN -> mdRules
        SyntaxType.CSS -> cssRules
        else -> emptyList()
    }

    /** 高亮单行文本。enabled=false 或非文本语法时返回原始 AnnotatedString。 */
    fun highlight(line: String, syntax: SyntaxType, enabled: Boolean): AnnotatedString {
        val builder = AnnotatedString.Builder(line)
        if (!enabled || line.isEmpty()) return builder.toAnnotatedString()

        data class Span(val start: Int, val end: Int, val style: SpanStyle, val order: Int)
        val spans = ArrayList<Span>()
        rulesFor(syntax).forEachIndexed { ruleIndex, rule ->
            rule.regex.findAll(line).forEach { m ->
                if (m.range.first < m.range.last) {
                    spans.add(Span(m.range.first, m.range.last + 1, rule.style, ruleIndex))
                }
            }
        }
        // 后面的规则不覆盖前面已着色的区间（如 JSON 的 key 优先于通用 string）
        val occupied = BooleanArray(line.length)
        spans.sortBy { it.start }
        for (s in spans) {
            var free = true
            for (i in s.start until s.end) if (occupied[i]) { free = false; break }
            if (!free) continue
            for (i in s.start until s.end) occupied[i] = true
            builder.addStyle(s.style, s.start, s.end)
        }
        return builder.toAnnotatedString()
    }

    /** 深色主题配色（设置面板偏好"默认深色"）。 */
    object DarkColors {
        val Background = 0xFF1E1E1E.toInt()
        val Surface = 0xFF252526.toInt()
        val EditorBackground = 0xFF1E1E1E.toInt()
        val Gutter = 0xFF2D2D30.toInt()
        val Text = 0xFFD4D4D4.toInt()
        val LineNumber = 0xFF858585.toInt()
        val Accent = 0xFF007ACC.toInt()
        val TabActive = 0xFF1E1E1E.toInt()
        val TabInactive = 0xFF2D2D30.toInt()
        val Match = 0xFF264F78.toInt()
        val CurrentMatch = 0xFF5A3D00.toInt()
    }

    object LightColors {
        val Background = 0xFFF5F5F5.toInt()
        val Surface = 0xFFFFFFFF.toInt()
        val EditorBackground = 0xFFFFFFFF.toInt()
        val Gutter = 0xFFF0F0F0.toInt()
        val Text = 0xFF1E1E1E.toInt()
        val LineNumber = 0xFF999999.toInt()
        val Accent = 0xFF0078D4.toInt()
        val TabActive = 0xFFFFFFFF.toInt()
        val TabInactive = 0xFFE8E8E8.toInt()
        val Match = 0xFFFFE300.toInt()
        val CurrentMatch = 0xFFFF8C00.toInt()
    }
}
