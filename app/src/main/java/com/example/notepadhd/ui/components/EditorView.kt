package com.example.notepadhd.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import kotlinx.coroutines.flow.Flow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.notepadhd.data.AppSettings
import com.example.notepadhd.data.MatchOccurrence
import com.example.notepadhd.data.SyntaxType
import com.example.notepadhd.highlight.SyntaxHighlighter
import com.example.notepadhd.text.DocumentModel

/**
 * 编辑器视图 —— 双模式渲染。
 *
 * SMALL：单个 BasicTextField 承载全文，通过 VisualTransformation 叠加语法高亮与匹配高亮，
 *        保留原生光标 / 选区 / 输入法 / 复制粘贴体验。
 * LARGE：LazyColumn 只组合可见行，行号与正文共享同一列表项，滚动成本与文件大小无关。
 *        点击某行进入单行编辑（行级补丁），不把全文拉进内存。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EditorView(
    tab: DocumentModel,
    syntax: SyntaxType,
    settings: AppSettings,
    matches: List<MatchOccurrence>,
    currentMatch: Int,
    listState: LazyListState,
    scrollToFlow: Flow<Int>,
    onFontSizeChange: (Float) -> Unit,
    /** 正文短暂停留（长按）某行时回调，行号 0-based，供宿主弹出「选择/提取/复制」菜单。 */
    onLongPressLine: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val dark = settings.themeDark
    val bg = Color(if (dark) SyntaxHighlighter.DarkColors.EditorBackground else SyntaxHighlighter.LightColors.EditorBackground)
    val gutterBg = Color(if (dark) SyntaxHighlighter.DarkColors.Gutter else SyntaxHighlighter.LightColors.Gutter)
    val textColor = Color(if (dark) SyntaxHighlighter.DarkColors.Text else SyntaxHighlighter.LightColors.Text)
    val gutterText = Color(if (dark) SyntaxHighlighter.DarkColors.LineNumber else SyntaxHighlighter.LightColors.LineNumber)
    val matchBg = Color(if (dark) SyntaxHighlighter.DarkColors.Match else SyntaxHighlighter.LightColors.Match).copy(alpha = 0.75f)
    val curMatchBg = Color(if (dark) SyntaxHighlighter.DarkColors.CurrentMatch else SyntaxHighlighter.LightColors.CurrentMatch)

    val fontSize = settings.fontSize.sp
    val lineHeight = (settings.fontSize * 1.5f).sp
    val codeStyle = TextStyle(
        color = textColor,
        fontSize = fontSize,
        lineHeight = lineHeight,
        fontFamily = FontFamily.Monospace,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    )

    // 双指缩放字体
    val transformState = rememberTransformableState { zoomChange, _, _ ->
        val next = (settings.fontSize * zoomChange).coerceIn(9f, 30f)
        if (kotlin.math.abs(next - settings.fontSize) > 0.15f) onFontSizeChange(next)
    }

    // 订阅文档版本号，任何编辑都会重组本组件
    val revision = tab.revision

    // SMALL 模式的 ScrollState 提升到本层，供右侧位置指示条读取与跳转。
    val smallScroll = rememberScrollState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val scope = rememberCoroutineScope()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
            .transformable(transformState)
    ) {
        val viewportPx = constraints.maxHeight.coerceAtLeast(1)
        val linePx = with(density) { (settings.fontSize * 1.6f).dp.toPx() }
        val visibleLines = (viewportPx / linePx).coerceAtLeast(1f)
        val totalLines = tab.lineCount.coerceAtLeast(1)

        // 小文件：直接用 ScrollState 的像素偏移；大文件：按首可见行折算。
        val smallFraction = if (smallScroll.maxValue > 0)
            smallScroll.value.toFloat() / smallScroll.maxValue else 0f
        val smallThumb = if (smallScroll.maxValue > 0)
            (viewportPx.toFloat() / (viewportPx + smallScroll.maxValue)).coerceIn(0.03f, 1f) else 1f
        val largeDenom = (totalLines - visibleLines).coerceAtLeast(1f)
        val largeFraction = (
            listState.firstVisibleItemIndex + listState.firstVisibleItemScrollOffset / linePx
        ).toFloat().div(largeDenom).coerceIn(0f, 1f)
        val largeThumb = (visibleLines / totalLines).coerceIn(0.03f, 1f)

        Row(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                when (tab.mode) {
                    DocumentModel.Mode.SMALL -> SmallEditor(
                        tab = tab,
                        codeStyle = codeStyle,
                        syntax = syntax,
                        settings = settings,
                        matches = matches,
                        currentMatch = currentMatch,
                        matchBg = matchBg,
                        curMatchBg = curMatchBg,
                        gutterBg = gutterBg,
                        gutterText = gutterText,
                        lineHeight = lineHeight,
                        revision = revision,
                        scroll = smallScroll,
                        scrollToFlow = scrollToFlow,
                        viewportPx = viewportPx,
                        onLongPressLine = onLongPressLine
                    )
                    DocumentModel.Mode.LARGE -> LargeEditor(
                        tab = tab,
                        codeStyle = codeStyle,
                        syntax = syntax,
                        settings = settings,
                        matches = matches,
                        currentMatch = currentMatch,
                        matchBg = matchBg,
                        curMatchBg = curMatchBg,
                        gutterBg = gutterBg,
                        gutterText = gutterText,
                        listState = listState,
                        revision = revision,
                        onLongPressLine = onLongPressLine
                    )
                }
            }
            ScrollbarIndicator(
                fraction = if (tab.mode == DocumentModel.Mode.SMALL) smallFraction else largeFraction,
                thumbRatio = if (tab.mode == DocumentModel.Mode.SMALL) smallThumb else largeThumb,
                onSeek = { f ->
                    scope.launch {
                        if (tab.mode == DocumentModel.Mode.SMALL) {
                            smallScroll.scrollTo((f * smallScroll.maxValue).roundToInt())
                        } else {
                            listState.scrollToItem((f * largeDenom).roundToInt().coerceIn(0, totalLines - 1))
                        }
                    }
                },
                trackColor = gutterBg.copy(alpha = 0.45f),
                thumbColor = if (dark) Color(0xCC9AA7B4) else Color(0xCC7A8794)
            )
        }
    }
}

/** Notepad++ 风格高亮 VisibilityTransformation：语法规则 + 搜索命中叠加。 */
private class NppVisualTransformation(
    private val syntax: SyntaxType,
    private val highlight: Boolean,
    private val matchRanges: List<IntRange>,
    private val currentRange: IntRange?,
    private val matchBg: Color,
    private val curBg: Color
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val annotated = SyntaxHighlighter.highlight(text.text, syntax, highlight)
        val builder = AnnotatedString.Builder(annotated)
        matchRanges.forEach { r ->
            if (r.first < r.last && r.last <= text.text.length) {
                builder.addStyle(SpanStyle(background = matchBg), r.first, r.last)
            }
        }
        if (currentRange != null && currentRange.first < currentRange.last && currentRange.last <= text.text.length) {
            builder.addStyle(SpanStyle(background = curBg), currentRange.first, currentRange.last)
        }
        return TransformedText(builder.toAnnotatedString(), androidx.compose.ui.text.input.OffsetMapping.Identity)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SmallEditor(
    tab: DocumentModel,
    codeStyle: TextStyle,
    syntax: SyntaxType,
    settings: AppSettings,
    matches: List<MatchOccurrence>,
    currentMatch: Int,
    matchBg: Color,
    curMatchBg: Color,
    gutterBg: Color,
    gutterText: Color,
    lineHeight: TextUnit,
    revision: Int,
    scroll: ScrollState,
    scrollToFlow: Flow<Int>,
    viewportPx: Int,
    onLongPressLine: (Int) -> Unit
) {
    val text = tab.getFullText()
    val lineCount = tab.lineCount.coerceAtLeast(1)

    // 把行的列匹配换算为全文字符偏移，供 VisualTransformation 上色
    // 使用 O(1) 的行起始偏移，避免逐条匹配累加扫描（上千条匹配时会卡死主线程）。
    val ranges = remember(text, matches, revision) {
        matches.map { m ->
            val offset = tab.lineStartOffset(m.lineIndex)
            (offset + m.startColumn) until (offset + m.endColumn)
        }
    }
    val currentRange = matches.getOrNull(currentMatch)?.let { m ->
        val offset = tab.lineStartOffset(m.lineIndex)
        (offset + m.startColumn) until (offset + m.endColumn)
    }

    val transformation = remember(text, syntax, settings.syntaxHighlight, ranges, currentRange) {
        NppVisualTransformation(syntax, settings.syntaxHighlight, ranges, currentRange, matchBg, curMatchBg)
    }

    val density = androidx.compose.ui.platform.LocalDensity.current
    // 行高的真实像素（含 fontScale）；内容高度与跳转偏移必须用它，不能用 dp 近似，
    // 否则 fontScale ≠ 1 时上千行的累积误差会让跳转位置明显偏移。
    val lineHeightPx = with(density) { lineHeight.toPx() }
    LaunchedEffect(Unit) {
        scrollToFlow.collect { line ->
            // 等一帧，确保布局完成（maxValue 已按真实内容计算，尤其切标签后首次跳转）。
            androidx.compose.runtime.withFrameNanos { }
            val target = (line.coerceAtLeast(0) * lineHeightPx).toInt()
            runCatching { scroll.animateScrollTo(target) }
        }
    }
    val height = with(density) { (lineHeightPx * lineCount).toInt().toDp() } + 32.dp

    Row(modifier = Modifier.fillMaxSize().verticalScroll(scroll).horizontalScroll(rememberScrollState())) {
        if (settings.showLineNumbers) {
            // 整列行号用一个 Text 渲染（避免逐行组合 3000+ 个节点造成首帧卡顿/ANR）。
            val numbers = remember(lineCount) { (1..lineCount).joinToString("\n") }
            Text(
                text = numbers,
                color = gutterText,
                style = codeStyle.copy(
                    fontSize = codeStyle.fontSize * 0.92f,
                    lineHeight = lineHeight,
                    textAlign = TextAlign.End
                ),
                modifier = Modifier
                    .width(52.dp)
                    .height(height)
                    .background(gutterBg)
                    .pointerInput(lineCount, settings.fontSize) {
                        // 行号栏长按：按 y 坐标换算行号（含顶部 16dp 内边距），使用真实行高像素
                        val linePx = lineHeightPx
                        val topPad = 16.dp.toPx()
                        detectTapGestures(onLongPress = { pos ->
                            val line = ((pos.y - topPad) / linePx).toInt().coerceIn(0, lineCount - 1)
                            onLongPressLine(line)
                        })
                    }
                    .padding(end = 8.dp, top = 16.dp)
            )
        }
        BasicTextField(
            value = text,
            onValueChange = { tab.setFullText(it) },
            modifier = Modifier
                .weight(1f)
                .height(height)
                .padding(start = 10.dp, top = 16.dp, end = 12.dp),
            textStyle = codeStyle,
            visualTransformation = transformation,
            singleLine = false,
            cursorBrush = androidx.compose.ui.graphics.SolidColor(
                Color(if (settings.themeDark) 0xFFAEAFAD else 0xFF000000)
            )
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LargeEditor(
    tab: DocumentModel,
    codeStyle: TextStyle,
    syntax: SyntaxType,
    settings: AppSettings,
    matches: List<MatchOccurrence>,
    currentMatch: Int,
    matchBg: Color,
    curMatchBg: Color,
    gutterBg: Color,
    gutterText: Color,
    listState: LazyListState,
    revision: Int,
    onLongPressLine: (Int) -> Unit
) {
    val matchesByLine = remember(matches) { matches.groupBy { it.lineIndex } }
    val lineCount = tab.lineCount

    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        itemsIndexed(List(lineCount) { it }, key = { i, _ -> i }) { index, _ ->
            val lineMatches = matchesByLine[index].orEmpty()
            val annotated = remember(index, revision, syntax, settings.syntaxHighlight, lineMatches) {
                val builder = AnnotatedString.Builder(
                    SyntaxHighlighter.highlight(tab.getLine(index), syntax, settings.syntaxHighlight)
                )
                lineMatches.forEach { m ->
                    val isCur = m === matches.getOrNull(currentMatch)
                    if (m.startColumn < m.endColumn) {
                        builder.addStyle(
                            SpanStyle(background = if (isCur) curMatchBg else matchBg),
                            m.startColumn,
                            m.endColumn
                        )
                    }
                }
                builder.toAnnotatedString()
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height((settings.fontSize * 1.6f).dp)
                    .combinedClickable(onClick = {}, onLongClick = { onLongPressLine(index) })
            ) {
                if (settings.showLineNumbers) {
                    Text(
                        text = (index + 1).toString(),
                        color = gutterText,
                        style = codeStyle.copy(fontSize = codeStyle.fontSize * 0.9f, lineHeight = TextUnit.Unspecified),
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        maxLines = 1,
                        modifier = Modifier
                            .width(56.dp)
                            .background(gutterBg)
                            .padding(end = 8.dp)
                            .height((settings.fontSize * 1.6f).dp)
                    )
                }
                Text(
                    text = annotated,
                    style = codeStyle.copy(lineHeight = TextUnit.Unspecified),
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                            modifier = Modifier
                        .padding(start = 8.dp)
                        .horizontalScroll(rememberScrollState())
                )
            }
        }
    }
}

