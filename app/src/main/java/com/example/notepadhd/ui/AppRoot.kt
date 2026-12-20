package com.example.notepadhd.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.example.notepadhd.R
import com.example.notepadhd.data.DocumentRef
import com.example.notepadhd.data.SyntaxType
import com.example.notepadhd.ui.components.EditorView
import com.example.notepadhd.ui.components.pinchZoom
import com.example.notepadhd.ui.screens.FileBrowserPanel
import com.example.notepadhd.ui.screens.FindBar
import com.example.notepadhd.ui.screens.SearchResultsPanel
import com.example.notepadhd.ui.screens.SettingsPanel
import kotlinx.coroutines.launch

/**
 * 应用主布局：横屏平板 = 左侧文件树 + 右侧编辑区（标签栏 / 查找栏 / 编辑器 / 底部结果面板）。
 * 竖屏时左侧面板可折叠，功能不缺失。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppRoot(
    vm: MainViewModel,
    onPickSafFile: () -> Unit,
    onPickSafTree: () -> Unit,
    onPickSaveAs: (com.example.notepadhd.text.DocumentModel) -> Unit,
    hasFileAccess: Boolean = true,
    onRequestFileAccess: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var showGoto by remember { mutableStateOf(false) }
    var gotoInput by remember { mutableStateOf("1") }
    var menuTab by remember { mutableStateOf<Int?>(null) }
    // 正文长按选中的行（0-based），用于弹出「选择/提取/复制」菜单
    var longPressLine by remember { mutableStateOf<Int?>(null) }
    // 「选择/提取」动作展示的文本（弹出只读对话框）
    var extractText by remember { mutableStateOf<String?>(null) }
    // 「选择」动作：进入可选取片段的对话框（长按起点/拖动结束柄）
    var selectLine by remember { mutableStateOf<Int?>(null) }
    var currentClipboard = LocalClipboardManager.current
    val density = LocalDensity.current

    LaunchedEffect(Unit) {
        vm.scrollTo.collect { line ->
            try { listState.animateScrollToItem(line.coerceAtLeast(0)) } catch (_: Exception) {}
        }
    }
    LaunchedEffect(vm.gotoLineRequest) {
        if (vm.gotoLineRequest) {
            showGoto = true
            vm.gotoLineRequest = false
        }
    }
    LaunchedEffect(vm.saveAsRequest) {
        vm.saveAsRequest?.let { model ->
            onPickSaveAs(model)
            vm.saveAsRequest = null
        }
    }
    LaunchedEffect(vm.openFileRequest) {
        if (vm.openFileRequest) {
            vm.openFileRequest = false
            onPickSafFile()
        }
    }

    // 首次打开时把浮窗放到右上方默认位置（像素），避免盖住工具栏
    val initialOffsetPx = with(LocalDensity.current) { 120.dp.toPx() to 96.dp.toPx() }
    LaunchedEffect(vm.showFindBar) {
        if (vm.showFindBar && !vm.findBarInitialized) {
            vm.setFindBarOffset(initialOffsetPx.first, initialOffsetPx.second)
        }
    }

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    Row(modifier = Modifier.fillMaxSize()) {
        if (vm.leftPanel != MainViewModel.Panel.NONE) {
            FileBrowserPanel(
                recent = vm.recent,
                onOpen = { vm.openDocument(it) },
                onPickSafTree = onPickSafTree,
                onPickSafFile = onPickSafFile,
                onSelectSearchDir = { path, uri ->
                    vm.setSearchDir(path, uri)
                    vm.toast("已选择搜索目录：${path ?: "SAF 文件夹"}")
                },
                hasFileAccess = hasFileAccess,
                onRequestFileAccess = onRequestFileAccess,
                fontScale = vm.fileTreeFontScale,
                onFontScaleChange = { vm.updateFileTreeFontScale(it) },
                modifier = Modifier
                    .width(vm.leftPanelWidth.dp)
                    .pinchZoom { zoom -> vm.updateFileTreeFontScale(vm.fileTreeFontScale * zoom) }
            )
            // 竖向分隔条：左右拖动改变左侧文件树宽度（双指放大缩小已在面板内部处理）
            Box(
                Modifier
                    .width(6.dp)
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.outline)
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures { change, dx ->
                            change.consume()
                            vm.updateLeftPanelWidth(
                                vm.leftPanelWidth + with(density) { dx.toDp().value }
                            )
                        }
                    }
            )
        }

        Column(modifier = Modifier.weight(1f).fillMaxSize()) {
            // ---- 工具栏 ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(onClick = { vm.toggleLeftPanel() }) {
                    Icon(
                        Icons.Default.Menu,
                        contentDescription = if (vm.leftPanel == MainViewModel.Panel.NONE)
                            "显示左侧文件夹栏" else "隐藏左侧文件夹栏"
                    )
                }
                IconButton(onClick = { vm.newDocument() }) {
                    Icon(Icons.Default.Add, contentDescription = "新建")
                }
                IconButton(onClick = { vm.requestOpenFile() }) {
                    Icon(painterResource(R.drawable.ic_folder_open), contentDescription = "打开文件（Ctrl+O）")
                }
                IconButton(onClick = { vm.saveActive() }) {
                    Icon(painterResource(R.drawable.ic_save), contentDescription = "保存")
                }
                TextButton(onClick = { vm.openFind(MainViewModel.FindMode.FIND) }) { Text("查找") }
                TextButton(onClick = { vm.openFind(MainViewModel.FindMode.REPLACE) }) { Text("替换") }
                TextButton(onClick = { vm.openFind(MainViewModel.FindMode.FIND_IN_FILES) }) { Text("Find in Files") }
                TextButton(onClick = { vm.gotoLineRequest = true }) { Text("跳转行") }
                Row(Modifier.weight(1f)) {}
                IconButton(onClick = { vm.showSettings = true }) {
                    Icon(Icons.Default.Settings, contentDescription = "设置")
                }
            }

            // ---- 标签栏 ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .background(MaterialTheme.colorScheme.surface)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                vm.tabs.forEachIndexed { index, tab ->
                    val active = index == vm.activeIndex
                    Box {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .height(36.dp)
                                .background(
                                    if (active) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .combinedClickable(
                                    onClick = { vm.selectTab(index) },
                                    onLongClick = { menuTab = index }
                                )
                                .padding(horizontal = 10.dp)
                        ) {
                            Text(
                                text = "${if (tab.isDirty) "*" else ""}${tab.ref.displayName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 160.dp)
                            )
                            TextButton(onClick = { vm.requestClose(index) }) { Text("×") }
                        }
                        DropdownMenu(
                            expanded = menuTab == index,
                            onDismissRequest = { menuTab = null }
                        ) {
                            DropdownMenuItem(text = { Text("关闭") }, onClick = {
                                menuTab = null; vm.requestClose(index)
                            })
                            DropdownMenuItem(text = { Text("关闭其他") }, onClick = {
                                menuTab = null; vm.closeOthers(index)
                            })
                            DropdownMenuItem(text = { Text("保存") }, onClick = {
                                menuTab = null; vm.selectTab(index); vm.saveActive()
                            })
                            DropdownMenuItem(
                                text = { Text("另存为") },
                                onClick = { vm.saveAsRequest = tab; menuTab = null }
                            )
                        }
                    }
                }
                IconButton(onClick = { vm.newDocument() }) {
                    Icon(Icons.Default.Add, contentDescription = "新建标签")
                }
            }

            // ---- 编辑区 + 可拖动横向分栏的结果面板 ----
            BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                val density = LocalDensity.current
                val areaHeightPx = constraints.maxHeight.coerceAtLeast(1)
                if (vm.showResultsPanel) {
                    val resultPx = (areaHeightPx * vm.resultsPanelWeight).roundToInt()
                        .coerceIn(72, (areaHeightPx - 120).coerceAtLeast(72))
                    val editorPx = (areaHeightPx - resultPx).coerceAtLeast(1)
                    Column(modifier = Modifier.fillMaxSize()) {
                        EditorArea(
                            vm = vm,
                            listState = listState,
                            onLongPressLine = { longPressLine = it },
                            modifier = Modifier.fillMaxWidth().height(with(density) { editorPx.toDp() })
                        )
                        // 分隔条：向上拖 = 结果面板更高，向下拖 = 正文更高
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(12.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .pointerInput(areaHeightPx) {
                                    detectVerticalDragGestures { change, dy ->
                                        change.consume()
                                        vm.updateResultsPanelWeight(vm.resultsPanelWeight - dy / areaHeightPx)
                                    }
                                }
                        ) {
                            // 中部抓手（只调高度）
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .width(56.dp)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(MaterialTheme.colorScheme.outline)
                            )
                            // 三窗交点抓手：位于分隔条最左端（左侧文件树 / 正文 / 结果 三窗交汇处）。
                            // 左右拖动同时改变左侧树宽度，上下拖动同时改变结果面板高度。
                            if (vm.leftPanel != MainViewModel.Panel.NONE) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .offset(x = (-4).dp)
                                        .size(width = 20.dp, height = 12.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.75f))
                                        .pointerInput(Unit) {
                                            detectDragGestures { change, dragAmount ->
                                                change.consume()
                                                vm.updateLeftPanelWidth(
                                                    vm.leftPanelWidth + with(density) { dragAmount.x.toDp().value }
                                                )
                                                vm.updateResultsPanelWeight(
                                                    vm.resultsPanelWeight - dragAmount.y / areaHeightPx
                                                )
                                            }
                                        }
                                )
                            }
                        }
                        SearchResultsPanel(
                            vm = vm,
                            fontScale = vm.resultsFontScale,
                            onFontScaleChange = { vm.updateResultsFontScale(it) },
                            modifier = Modifier.height(with(density) { resultPx.toDp() })
                        )
                    }
                } else {
                    EditorArea(vm = vm, listState = listState,
                        onLongPressLine = { longPressLine = it }, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }

    // ---- 悬浮查找窗（覆盖在最上层，可拖拽到任意位置）----
    if (vm.showFindBar) {
        FindBar(vm)
    }
    }

    // ---- 未保存确认 ----
    vm.pendingCloseIndex?.let { idx ->
        val name = vm.tabs.getOrNull(idx)?.ref?.displayName ?: ""
        AlertDialog(
            onDismissRequest = { vm.pendingCloseIndex = null },
            title = { Text("文件未保存") },
            text = { Text("「$name」有未保存的修改，是否保存？") },
            confirmButton = { TextButton(onClick = { vm.confirmClosePending(true) }) { Text("保存") } },
            dismissButton = {
                TextButton(onClick = { vm.confirmClosePending(false) }) { Text("不保存") }
            },
        )
    }

    // ---- 跳转行 ----
    if (showGoto) {
        AlertDialog(
            onDismissRequest = { showGoto = false },
            title = { Text("跳转到行") },
            text = {
                OutlinedTextField(
                    value = gotoInput,
                    onValueChange = { gotoInput = it },
                    label = { Text("行号（1 - ${vm.activeTab?.lineCount ?: 1}）") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    gotoInput.toIntOrNull()?.let { vm.gotoLine(it) }
                    showGoto = false
                }) { Text("跳转") }
            },
            dismissButton = { TextButton(onClick = { showGoto = false }) { Text("取消") } }
        )
    }

    // ---- 设置 ----
    if (vm.showSettings) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x88000000))
                .clickable { vm.showSettings = false }
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxSize()
                    .width(430.dp)
                    .background(MaterialTheme.colorScheme.surface)
                    .clickable(enabled = false) {}
            ) {
                SettingsPanel(
                    settings = vm.settings,
                    onChange = { transform -> vm.updateSettings(transform) },
                    onClose = { vm.showSettings = false }
                )
            }
        }
    }

    // ---- 提示 ----
    vm.message?.let { msg ->
        Box(
            modifier = Modifier.fillMaxSize().padding(bottom = 48.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Text(
                msg,
                color = Color.White,
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.92f))
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            )
        }
    }

    // ---- 正文长按菜单：选择 / 提取 / 复制 ----
    longPressLine?.let { line ->
        val lineText = vm.activeTab?.getLine(line).orEmpty()
        AlertDialog(
            onDismissRequest = { longPressLine = null },
            title = { Text("第 ${line + 1} 行") },
            text = {
                Column {
                    Text(
                        lineText.ifEmpty { "（空行）" },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(10.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("短暂停留此行：可复制整行，或提取/选择后进一步处理。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    currentClipboard.setText(AnnotatedString(lineText))
                    vm.toast("已复制第 ${line + 1} 行")
                    longPressLine = null
                }) { Text("复制整行") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        extractText = lineText
                        longPressLine = null
                    }) { Text("提取") }
                    TextButton(onClick = {
                        selectLine = line
                        longPressLine = null
                    }) { Text("选择") }
                }
            }
        )
    }

    // ---- 提取/选择：显示该行完整内容，可长按系统选择后复制 ----
    extractText?.let { text ->
        AlertDialog(
            onDismissRequest = { extractText = null },
            title = { Text("提取的行内容") },
            text = {
                // 长按 / 拖动系统选择柄即可精确选取片段（蓝色高亮 + 水滴手柄，Android 原生样式）
                SelectionContainer {
                    Text(
                        text.ifEmpty { "（空行）" },
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(12.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    currentClipboard.setText(AnnotatedString(text))
                    extractText = null
                    vm.toast("已复制提取内容")
                }) { Text("复制") }
            },
            dismissButton = { TextButton(onClick = { extractText = null }) { Text("关闭") } }
        )
    }

    // ---- 选择：进入可触摸选取片段的对话框 ----
    // 用 TextFieldState 承载文本，readOnly 下仍可长按并拖动蓝色选择柄；
    // 读取 selection 得到用户选取的起止位置，只复制这一段而不是整行。
    selectLine?.let { line ->
        val raw = vm.activeTab?.getLine(line).orEmpty()
        val tfState = rememberTextFieldState(raw)
        val selection = tfState.selection
        val picked = if (!selection.collapsed && raw.isNotEmpty()) {
            raw.subSequence(
                selection.min.coerceAtMost(raw.length),
                selection.max.coerceAtMost(raw.length)
            ).toString()
        } else ""
        AlertDialog(
            onDismissRequest = { selectLine = null },
            title = { Text("选择文字 · 第 ${line + 1} 行") },
            text = {
                Column {
                    Text(
                        "长按文字并拖动两端的蓝色选择柄，确定要选取文字的起点和终点。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(8.dp)
                    ) {
                        BasicTextField(
                            state = tfState,
                            readOnly = true,
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            lineLimits = TextFieldLineLimits.MultiLine()
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "已选：${picked.ifEmpty { "（未选择）" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (picked.isNotEmpty()) {
                        currentClipboard.setText(AnnotatedString(picked))
                        vm.toast("已复制所选文字")
                    } else {
                        vm.toast("请先长按选择一段文字")
                    }
                    selectLine = null
                }, enabled = picked.isNotEmpty()) { Text("复制所选") }
            },
            dismissButton = { TextButton(onClick = { selectLine = null }) { Text("关闭") } }
        )
    }
}

/** 编辑区（有标签渲染编辑器，无标签显示空状态），供分栏/非分栏两种布局复用。 */
@Composable
private fun EditorArea(
    vm: MainViewModel,
    listState: LazyListState,
    onLongPressLine: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        val tab = vm.activeTab
        if (tab != null) {
            val syntax = remember(tab.ref.displayName) { SyntaxType.fromFileName(tab.ref.displayName) }
            EditorView(
                tab = tab,
                syntax = syntax,
                settings = vm.settings,
                matches = vm.matches,
                currentMatch = vm.currentMatch,
                listState = listState,
                scrollToFlow = vm.scrollTo,
                fontScale = vm.editorFontScale,
                onFontScaleChange = { vm.updateEditorFontScale(it) },
                onLongPressLine = onLongPressLine,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            EmptyEditor(vm)
        }
    }
}

@Composable
private fun EmptyEditor(vm: MainViewModel) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Search, contentDescription = null,
            modifier = Modifier.height(64.dp).width(64.dp), tint = MaterialTheme.colorScheme.primary)
        Text("NotePad HD", style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.primary)
        Text("安卓平板本地文本编辑器 · Notepad++ 风格", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(24.dp))
        Button(onClick = { vm.newDocument() }) { Text("新建文档") }
        TextButton(onClick = { vm.showLeftPanel() }) { Text("打开左侧文件树") }
        Text("快捷键：Ctrl+N 新建 · Ctrl+O 打开 · Ctrl+S 保存 · Ctrl+F 查找 · Ctrl+Shift+F 在文件中查找 · Ctrl+H 替换 · Ctrl+G 跳行 · Ctrl+Z/Y 撤销重做 · Ctrl+B 侧栏",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
