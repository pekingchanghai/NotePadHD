package com.example.notepadhd.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.notepadhd.ui.MainViewModel
import com.example.notepadhd.ui.components.ScrollbarIndicator
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * 顶部查找栏：模式切换（查找 / 替换 / 在文件中查找）+ 三个搜索选项 + 操作按钮。
 * SearchOptions 语义与 Notepad++ 完全一致（大小写 / 全字 / 正则）。
 */
@Composable
fun FindBar(vm: MainViewModel, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ModeTab("查找", vm.findMode == MainViewModel.FindMode.FIND) {
                vm.findMode = MainViewModel.FindMode.FIND
            }
            ModeTab("替换", vm.findMode == MainViewModel.FindMode.REPLACE) {
                vm.findMode = MainViewModel.FindMode.REPLACE
            }
            ModeTab("在文件中查找", vm.findMode == MainViewModel.FindMode.FIND_IN_FILES) {
                vm.findMode = MainViewModel.FindMode.FIND_IN_FILES
            }
            Row(modifier = Modifier.weight(1f)) {}
            IconButton(onClick = { vm.showFindBar = false }) {
                Icon(Icons.Default.Close, contentDescription = "关闭查找栏")
            }
        }

        if (vm.findMode == MainViewModel.FindMode.FIND_IN_FILES) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "目录：${vm.searchDirLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            // 目录选择由左侧文件面板完成；这里给出提示
                            vm.toast("请在左侧文件面板点击文件夹的「搜索」按钮选择目录")
                        }
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = vm.query,
                onValueChange = { vm.query = it },
                label = { Text(if (vm.findMode == MainViewModel.FindMode.FIND_IN_FILES) "查找内容（正则可用）" else "查找") },
                singleLine = true,
                modifier = Modifier.weight(2f),
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }
            )
            OptionCheck("区分大小写", vm.matchCase) { vm.matchCase = it }
            OptionCheck("全字匹配", vm.wholeWord) { vm.wholeWord = it }
            OptionCheck("正则表达式", vm.regexMode) { vm.regexMode = it }
        }

        if (vm.findMode == MainViewModel.FindMode.REPLACE) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = vm.replacement,
                    onValueChange = { vm.replacement = it },
                    label = { Text("替换为（正则模式支持 $1 引用）") },
                    singleLine = true,
                    modifier = Modifier.weight(2f)
                )
                Button(onClick = { vm.replaceOne() }, modifier = Modifier.padding(start = 8.dp)) { Text("替换") }
                Button(onClick = { vm.replaceAll() }, modifier = Modifier.padding(start = 8.dp)) { Text("全部替换") }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            when (vm.findMode) {
                MainViewModel.FindMode.FIND_IN_FILES -> {
                    Button(onClick = { vm.runFindInFiles() }) { Text("查找全部") }
                    Button(onClick = { vm.clearSearchResults() }, modifier = Modifier.padding(start = 8.dp)) {
                        Text("清空结果")
                    }
                }
                else -> {
                    Button(onClick = { vm.runFind(openResults = true) }) { Text("查找全部") }
                    Button(onClick = { vm.moveMatch(-1) }, modifier = Modifier.padding(start = 8.dp)) { Text("上一个") }
                    Button(onClick = { vm.moveMatch(1) }, modifier = Modifier.padding(start = 8.dp)) { Text("下一个") }
                    Text(
                        if (vm.matches.isEmpty()) "无匹配" else "${vm.currentMatch + 1}/${vm.matches.size}",
                        modifier = Modifier.padding(start = 12.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            if (vm.searchError.isNotEmpty()) {
                Text(vm.searchError, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 12.dp))
            }
            if (vm.searching) {
                Text(vm.searchProgress, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}

@Composable
private fun ModeTab(label: String, active: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        style = if (active) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

@Composable
private fun OptionCheck(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 4.dp)
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange, modifier = Modifier.width(28.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

/**
 * 横向切分出的底部结果面板：高度随分隔条拖动变化。
 *
 * - 当前文档「查找全部」：列出行号 / 列 / 行预览，点击滚到正文对应行；
 * - 在文件中查找：列出路径 / 行号 / 预览，点击打开文件并定位；
 * - 右侧自带细长位置指示条，结果成千上万条时也能快速大致定位。
 */
@Composable
fun SearchResultsPanel(vm: MainViewModel, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val resultScope = vm.resultScope
    val itemCount = when (resultScope) {
        MainViewModel.ResultScope.CURRENT_DOC -> vm.matches.size
        MainViewModel.ResultScope.FIND_IN_FILES -> vm.fifResults.size
        MainViewModel.ResultScope.NONE -> 0
    }
    val title = when (resultScope) {
        MainViewModel.ResultScope.CURRENT_DOC -> "当前文档查找结果（$itemCount）"
        MainViewModel.ResultScope.FIND_IN_FILES -> "在文件中查找结果（$itemCount）"
        MainViewModel.ResultScope.NONE -> "查找结果"
    }

    Column(modifier = modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Row(modifier = Modifier.weight(1f)) {}
            Text("清空", color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { vm.clearSearchResults() })
            IconButton(onClick = { vm.closeResultsPanel() }) {
                Icon(Icons.Default.Close, contentDescription = "关闭结果面板")
            }
        }
        HorizontalDivider()
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                if (itemCount == 0) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("没有匹配结果", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        when (resultScope) {
                            MainViewModel.ResultScope.CURRENT_DOC ->
                                itemsIndexed(vm.matches) { index, m ->
                                    val preview = vm.activeTab?.getLine(m.lineIndex).orEmpty()
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { vm.jumpToMatch(m, index) }
                                            .padding(horizontal = 12.dp, vertical = 7.dp)
                                    ) {
                                        Row {
                                            Text(
                                                "第 ${m.lineIndex + 1} 行  列 ${m.startColumn + 1}",
                                                color = if (index == vm.currentMatch)
                                                    MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            if (index == vm.currentMatch) {
                                                Text(
                                                    "  ● 当前",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        Text(
                                            preview,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            MainViewModel.ResultScope.FIND_IN_FILES ->
                                itemsIndexed(vm.fifResults) { _, hit ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { vm.jumpToHit(hit) }
                                            .padding(horizontal = 12.dp, vertical = 7.dp)
                                    ) {
                                        Row {
                                            Text(
                                                "${hit.filePath}:${hit.lineNumber}",
                                                color = MaterialTheme.colorScheme.primary,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            Text(
                                                "  列 ${hit.column + 1}",
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                        Text(
                                            hit.preview,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            MainViewModel.ResultScope.NONE -> {}
                        }
                    }
                }
            }
            // 结果面板同样带位置指示条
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
