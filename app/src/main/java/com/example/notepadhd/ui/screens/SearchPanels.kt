package com.example.notepadhd.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.notepadhd.ui.MainViewModel
import com.example.notepadhd.ui.components.ScrollbarIndicator
import com.example.notepadhd.ui.components.pinchZoom
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * 悬浮查找窗（Notepad++「查找」对话框风格）：
 * - 标题栏可拖动（不再是单独的手柄），右上角关闭；
 * - 三个标签：查找 / 替换 / 在文件中查找，选中标签高亮并带下划线；
 * - 主体左列：查找内容（带历史下拉）、搜索模式、选项；右侧「查找全部」按钮组；
 * - 底部动作栏：查找全部 / 上一个 / 下一个 / 匹配计数 / 关闭。
 * 位置由 [MainViewModel.findBarOffsetX]/[findBarOffsetY] 保存（屏幕像素），跨开关保持。
 */
@Composable
fun FindBar(vm: MainViewModel, modifier: Modifier = Modifier) {
    var historyExpanded by remember { mutableStateOf(false) }
    val queryFocus = remember { FocusRequester() }
    val dialogShape = RoundedCornerShape(8.dp)

    // Ctrl+F 打开后直接聚焦输入框，外接键盘可以马上输入
    LaunchedEffect(vm.showFindBar) {
        if (vm.showFindBar) runCatching { queryFocus.requestFocus() }
    }

    Column(
        modifier = modifier
            .offset { IntOffset(vm.findBarOffsetX.roundToInt(), vm.findBarOffsetY.roundToInt()) }
            .widthIn(min = 560.dp, max = 980.dp)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f), dialogShape)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f), dialogShape)
    ) {
        // ---- 标题栏（拖拽区 + 关闭）----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        vm.setFindBarOffset(
                            vm.findBarOffsetX + dragAmount.x,
                            (vm.findBarOffsetY + dragAmount.y).coerceAtLeast(0f)
                        )
                    }
                }
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("⠿", style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("查找", style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp))
            Text("— Notepad++ 风格", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp))
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { vm.showFindBar = false }) {
                Icon(Icons.Default.Close, contentDescription = "关闭查找窗")
            }
        }

        // ---- NPP 风格标签 ----
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NppTab("查找", 80.dp, vm.findMode == MainViewModel.FindMode.FIND) {
                vm.findMode = MainViewModel.FindMode.FIND
            }
            NppTab("替换", 80.dp, vm.findMode == MainViewModel.FindMode.REPLACE) {
                vm.findMode = MainViewModel.FindMode.REPLACE
            }
            NppTab("在文件中查找", 160.dp, vm.findMode == MainViewModel.FindMode.FIND_IN_FILES) {
                vm.findMode = MainViewModel.FindMode.FIND_IN_FILES
            }
        }
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

        // ---- 主体：左侧输入/选项，右侧「查找全部」按钮组 ----
        Row(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Column(modifier = Modifier.weight(1.5f)) {
                Text("查找内容", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = vm.query,
                        onValueChange = { vm.query = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth().focusRequester(queryFocus),
                        trailingIcon = {
                            IconButton(onClick = { historyExpanded = true }) {
                                Icon(Icons.Default.ArrowDropDown, contentDescription = "查找历史")
                            }
                        }
                    )
                    DropdownMenu(
                        expanded = historyExpanded,
                        onDismissRequest = { historyExpanded = false },
                        modifier = Modifier.widthIn(min = 220.dp, max = 460.dp)
                    ) {
                        if (vm.searchHistory.isEmpty()) {
                            DropdownMenuItem(
                                text = { Text("暂无历史记录") },
                                onClick = { historyExpanded = false }
                            )
                        } else {
                            vm.searchHistory.forEach { h ->
                                DropdownMenuItem(
                                    text = { Text(h, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = { vm.query = h; historyExpanded = false }
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("搜索模式", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 8.dp))
                    NppRadio("普通", !vm.regexMode) { vm.regexMode = false }
                    NppRadio("正则表达式", vm.regexMode) { vm.regexMode = true }
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OptionCheck("区分大小写", vm.matchCase) { vm.matchCase = it }
                    OptionCheck("全字匹配", vm.wholeWord) { vm.wholeWord = it }
                }

                // 替换模式：替换输入框与按钮
                if (vm.findMode == MainViewModel.FindMode.REPLACE) {
                    Spacer(Modifier.height(8.dp))
                    Text("替换为", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = vm.replacement,
                        onValueChange = { vm.replacement = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(modifier = Modifier.padding(top = 6.dp)) {
                        NppSmallButton("替换") { vm.replaceOne() }
                        NppSmallButton("全部替换", Modifier.padding(start = 8.dp)) { vm.replaceAll() }
                    }
                }

                // 在文件中查找：目录选择提示
                if (vm.findMode == MainViewModel.FindMode.FIND_IN_FILES) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "目录：${vm.searchDirLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable {
                            vm.toast("请在左侧文件面板点击文件夹的「搜索」按钮选择目录")
                        }
                    )
                }
            }

            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                    .padding(8.dp)
            ) {
                Text("查找全部", style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
                NppAction("在当前文档中查找全部") {
                    vm.findScope = MainViewModel.FindScope.CURRENT_DOC
                    vm.runFind(openResults = true)
                }
                NppAction("在所有打开的文档中查找全部") {
                    vm.findScope = MainViewModel.FindScope.ALL_OPEN_DOCS
                    vm.runFind(openResults = true)
                }
                NppAction("在文件中查找") {
                    vm.findMode = MainViewModel.FindMode.FIND_IN_FILES
                    vm.runFindInFiles()
                }
                Spacer(Modifier.height(4.dp))
                NppAction("清空查找结果") { vm.clearSearchResults() }
            }
        }

        if (vm.searchError.isNotEmpty()) {
            Text(vm.searchError, color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 12.dp))
        }
        if (vm.searching) {
            Text(vm.searchProgress, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 12.dp))
        }

        // ---- 底部动作栏 ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NppSmallButton("查找全部(F)") { vm.runFind(openResults = true) }
            NppSmallButton("上一个", Modifier.padding(start = 8.dp)) { vm.moveMatch(-1) }
            NppSmallButton("下一个", Modifier.padding(start = 8.dp)) { vm.moveMatch(1) }
            Text(
                if (vm.findScope == MainViewModel.FindScope.ALL_OPEN_DOCS)
                    "${vm.fifResults.size} 处"
                else if (vm.matches.isEmpty()) "无匹配" else "${vm.currentMatch + 1}/${vm.matches.size}",
                modifier = Modifier.padding(start = 12.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { vm.showFindBar = false }) { Text("关闭") }
        }
    }
}

@Composable
private fun NppTab(label: String, width: androidx.compose.ui.unit.Dp, active: Boolean, onClick: () -> Unit) {
    // Row 中非 weight 子项拿到的是无界宽度，underline 的 fillMaxWidth 会把整行吃掉；
    // 因此给每个标签固定宽度，再在 Column 内画下划线。
    Column(
        modifier = Modifier
            .width(width)
            .clickable(onClick = onClick)
            .background(
                if (active) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant,
                RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            label,
            style = if (active) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(if (active) MaterialTheme.colorScheme.primary else Color.Transparent)
        )
    }
}

@Composable
private fun NppRadio(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clickable(onClick = onClick).padding(end = 12.dp)
    ) {
        Box(
            Modifier
                .width(14.dp)
                .height(14.dp)
                .border(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    RoundedCornerShape(50))
                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    RoundedCornerShape(50))
        )
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun OptionCheck(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clickable { onChange(!checked) }.padding(end = 10.dp)
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange, modifier = Modifier.width(26.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun NppAction(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(32.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun NppSmallButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(34.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

/** 结果列表的一行：文件分组头（file != null）或命中行（file == null）。 */
private class DisplayRow(
    val file: String?,
    val count: Int = 0,
    val preview: String = "",
    val selected: Boolean = false,
    val striped: Boolean = false,
    val onClick: () -> Unit = {}
)

/**
 * 横向切分出的底部结果面板（Notepad++「查找结果」风格）。
 *
 * - 顶部标签 + 摘要：“找到 N 处 · M 个文件”，当前匹配位置；
 * - 结果**按文件分组**：同一文件只显示一个文件名分组头，下面只列命中行的行内容；
 * - 行内容不显示行/列值（按之前约定，点击即在正文定位并显示行号）；
 * - 双指捏合仅调整本结果窗口文字大小，不影响编辑区 / 文件树；
 * - 右侧细长位置指示条，成千上万条结果时也能快速定位。
 */
@Composable
fun SearchResultsPanel(
    vm: MainViewModel,
    fontScale: Float,
    onFontScaleChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val resultScope = vm.resultScope
    val hitCount = when (resultScope) {
        MainViewModel.ResultScope.CURRENT_DOC -> vm.matches.size
        MainViewModel.ResultScope.FIND_IN_FILES, MainViewModel.ResultScope.ALL_OPEN_DOCS -> vm.fifResults.size
        MainViewModel.ResultScope.NONE -> 0
    }
    val fileCount = when (resultScope) {
        MainViewModel.ResultScope.CURRENT_DOC -> if (hitCount > 0) 1 else 0
        MainViewModel.ResultScope.FIND_IN_FILES, MainViewModel.ResultScope.ALL_OPEN_DOCS ->
            vm.fifResults.map { it.filePath }.toSet().size
        MainViewModel.ResultScope.NONE -> 0
    }
    val mono = FontFamily.Monospace

    // 依据结果范围构造「文件头 + 命中行」的扁平显示序列：同一文件只出一个文件名。
    val rows = remember(resultScope, vm.matches, vm.fifResults, vm.currentMatch, vm.activeTab?.ref?.displayName) {
        buildList<DisplayRow> {
            when (resultScope) {
                MainViewModel.ResultScope.CURRENT_DOC -> {
                    add(DisplayRow(file = vm.activeTab?.ref?.displayName ?: "当前文档", count = vm.matches.size))
                    vm.matches.forEachIndexed { index, m ->
                        add(DisplayRow(
                            file = null,
                            preview = vm.activeTab?.getLine(m.lineIndex).orEmpty(),
                            selected = index == vm.currentMatch,
                            striped = index % 2 == 1,
                            onClick = { vm.jumpToMatch(m, index) }
                        ))
                    }
                }
                MainViewModel.ResultScope.FIND_IN_FILES, MainViewModel.ResultScope.ALL_OPEN_DOCS -> {
                    var lastFile: String? = null
                    vm.fifResults.forEachIndexed { index, hit ->
                        if (hit.filePath != lastFile) {
                            add(DisplayRow(
                                file = hit.filePath,
                                count = vm.fifResults.count { it.filePath == hit.filePath }
                            ))
                            lastFile = hit.filePath
                        }
                        add(DisplayRow(
                            file = null,
                            preview = hit.preview,
                            striped = index % 2 == 1,
                            onClick = { vm.jumpToHit(hit) }
                        ))
                    }
                }
                MainViewModel.ResultScope.NONE -> {}
            }
        }
    }
    val itemCount = rows.size

    Column(modifier = modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        // ---- 结果标签 + 摘要 ----
        Row(
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.background(
                    MaterialTheme.colorScheme.primaryContainer,
                    RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
                ).padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Text("查找结果", style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(12.dp))
            Text("找到 $hitCount 处 · $fileCount 个文件",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (resultScope == MainViewModel.ResultScope.CURRENT_DOC && vm.matches.isNotEmpty()) {
                Text("  当前 ${vm.currentMatch + 1}/$hitCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { vm.clearSearchResults() }) { Text("清空") }
            IconButton(onClick = { vm.closeResultsPanel() }) {
                Icon(Icons.Default.Close, contentDescription = "关闭结果面板")
            }
        }
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

        // ---- 结果列表 + 位置指示条（双指捏合只缩放本窗口文字）----
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pinchZoom { zoom -> onFontScaleChange(fontScale * zoom) }
            ) {
                if (itemCount == 0) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("暂无匹配结果", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize(), state = listState) {
                        itemsIndexed(rows) { index, row ->
                            if (row.file != null) {
                                FileGroupHeader(file = row.file, count = row.count, fontScale = fontScale, mono = mono)
                            } else {
                                ResultRow(
                                    preview = row.preview,
                                    selected = row.selected,
                                    striped = row.striped,
                                    fontScale = fontScale,
                                    mono = mono,
                                    onClick = row.onClick
                                )
                            }
                        }
                    }
                }
            }
            val visible = listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
            val denom = (itemCount - visible).coerceAtLeast(1)
            ScrollbarIndicator(
                fraction = (listState.firstVisibleItemIndex.toFloat() / denom).coerceIn(0f, 1f),
                thumbRatio = (visible.toFloat() / itemCount.coerceAtLeast(1)).coerceIn(0.03f, 1f),
                onSeek = { f ->
                    scope.launch {
                        listState.scrollToItem(
                            (f * denom).roundToInt().coerceIn(0, (itemCount - 1).coerceAtLeast(0))
                        )
                    }
                },
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                thumbColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            )
        }
    }
}

/** 文件分组头：同一文件只显示一次文件名。 */
@Composable
private fun FileGroupHeader(file: String, count: Int, fontScale: Float, mono: FontFamily) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("📄", style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.width(6.dp))
        Text(
            file,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = mono,
                fontSize = MaterialTheme.typography.labelMedium.fontSize * fontScale
            ),
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text("($count 处)", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ResultRow(
    preview: String,
    selected: Boolean,
    striped: Boolean,
    fontScale: Float,
    mono: FontFamily,
    onClick: () -> Unit
) {
    val bg = when {
        selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
        striped -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier.fillMaxWidth()
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(preview.ifEmpty { "（空行）" },
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = mono,
                fontSize = MaterialTheme.typography.bodySmall.fontSize * fontScale
            ),
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f))
    }
}
