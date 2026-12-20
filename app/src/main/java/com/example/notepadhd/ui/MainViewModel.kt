package com.example.notepadhd.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.notepadhd.data.AppSettings
import com.example.notepadhd.data.DocumentRef
import com.example.notepadhd.data.FileSearchHit
import com.example.notepadhd.data.MatchOccurrence
import com.example.notepadhd.data.SearchOptions
import com.example.notepadhd.data.SettingsStore
import com.example.notepadhd.data.TextEncoding
import com.example.notepadhd.search.SearchEngine
import com.example.notepadhd.text.DocumentModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/**
 * 应用状态中枢：标签页、搜索、文件浏览、设置、对话框事件。
 * UI 层只观察状态并发送意图，业务逻辑集中于此便于测试。
 */
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SettingsStore(app)
    var settings by mutableStateOf(store.settings)
        private set

    val tabs = mutableStateListOf<DocumentModel>()
    var activeIndex by mutableIntStateOf(-1)
        private set

    enum class Panel { FILES, RECENT, NONE }
    var leftPanel by mutableStateOf(if (store.settings.showLeftPanel) Panel.FILES else Panel.NONE)
        private set
    var showSettings by mutableStateOf(false)
    var showFindBar by mutableStateOf(false)
    var findMode by mutableStateOf(FindMode.FIND)   // FIND / REPLACE / FIND_IN_FILES
    /** 查找范围：仅当前文档 / 所有已打开的文档（Find in Files 为磁盘目录搜索，单独成模式）。 */
    var findScope by mutableStateOf(FindScope.CURRENT_DOC)

    enum class FindMode { FIND, REPLACE, FIND_IN_FILES }
    enum class FindScope { CURRENT_DOC, ALL_OPEN_DOCS }

    // ---- 悬浮查找窗位置（屏幕像素，可拖拽，跨开关保持）----
    var findBarOffsetX by mutableStateOf(0f)
        private set
    var findBarOffsetY by mutableStateOf(0f)
        private set
    var findBarInitialized by mutableStateOf(false)
        private set

    fun setFindBarOffset(x: Float, y: Float) {
        findBarOffsetX = x.coerceAtLeast(0f)
        findBarOffsetY = y.coerceAtLeast(0f)
        findBarInitialized = true
    }

    // ---- 查找结果分栏（横向切分：上正文 / 下结果）----
    enum class ResultScope { NONE, CURRENT_DOC, FIND_IN_FILES, ALL_OPEN_DOCS }
    var resultScope by mutableStateOf(ResultScope.NONE)
        private set
    var showResultsPanel by mutableStateOf(false)
        private set
    /** 结果面板占编辑区域的高度比例，分隔条可拖动调整。 */
    var resultsPanelWeight by mutableStateOf(0.36f)
        private set

    fun updateResultsPanelWeight(weight: Float) {
        resultsPanelWeight = weight.coerceIn(0.15f, 0.72f)
    }

    /** 左侧文件夹栏宽度（dp），竖向分隔条可拖动调整。 */
    var leftPanelWidth by mutableStateOf(300f)
        private set

    fun updateLeftPanelWidth(widthDp: Float) {
        leftPanelWidth = widthDp.coerceIn(180f, 520f)
    }

    // ---- 各窗口独立字号缩放（双指捏合手势，只影响本窗口）----
    var editorFontScale by mutableStateOf(1f)
        private set
    var resultsFontScale by mutableStateOf(1f)
        private set
    var fileTreeFontScale by mutableStateOf(1f)
        private set

    fun updateEditorFontScale(v: Float) { editorFontScale = v.coerceIn(0.6f, 2.5f) }
    fun updateResultsFontScale(v: Float) { resultsFontScale = v.coerceIn(0.6f, 2.5f) }
    fun updateFileTreeFontScale(v: Float) { fileTreeFontScale = v.coerceIn(0.7f, 2.2f) }

    fun closeResultsPanel() {
        showResultsPanel = false
        resultScope = ResultScope.NONE
    }

    /** 切换左侧文件夹栏显示状态并持久化。 */
    fun toggleLeftPanel() {
        val next = if (leftPanel == Panel.NONE) Panel.FILES else Panel.NONE
        leftPanel = next
        updateSettings { it.copy(showLeftPanel = next == Panel.FILES) }
    }

    /** 显示左侧文件夹栏并持久化。 */
    fun showLeftPanel() {
        if (leftPanel == Panel.FILES) return
        leftPanel = Panel.FILES
        updateSettings { it.copy(showLeftPanel = true) }
    }

    // ---- 查找状态 ----
    var query by mutableStateOf("")
    var replacement by mutableStateOf("")
    var matchCase by mutableStateOf(false)
    var wholeWord by mutableStateOf(false)
    var regexMode by mutableStateOf(false)
    var matches by mutableStateOf<List<MatchOccurrence>>(emptyList())
        private set
    var currentMatch by mutableIntStateOf(-1)
        private set
    var searchError by mutableStateOf("")

    // ---- Find in Files ----
    var searchDirLabel by mutableStateOf("未选择文件夹")
    private var searchDirPath: String? = null
    private var searchDirUri: Uri? = null
    var fifResults by mutableStateOf<List<FileSearchHit>>(emptyList())
        private set
    var searching by mutableStateOf(false)
        private set
    var searchProgress by mutableStateOf("")
        private set

    // ---- 对话框与提示 ----
    var pendingCloseIndex by mutableStateOf<Int?>(null)
    var saveAsRequest by mutableStateOf<DocumentModel?>(null)
    /** Ctrl+O / 工具栏「打开」通过 SAF 文件选择器打开文档。 */
    var openFileRequest by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
        private set
    var gotoLineRequest by mutableStateOf(false)
    var pendingGotoLine by mutableIntStateOf(1)

    private val _scrollTo = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val scrollTo = _scrollTo.asSharedFlow()
    private val _focusEditor = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val focusEditor = _focusEditor.asSharedFlow()
    private var autoSaveJob: Job? = null

    val activeTab: DocumentModel? get() = tabs.getOrNull(activeIndex)

    val recent get() = store.recent

    /** 查找历史（最近使用过的查找文本，供下拉选择）。 */
    val searchHistory get() = store.searchHistory

    fun setSearchDir(path: String?, uri: String?) {
        searchDirPath = path
        searchDirUri = if (uri != null) Uri.parse(uri) else null
        searchDirLabel = path?.substringAfterLast('/')?.ifEmpty { path } ?: (uri?.substringAfterLast('/') ?: "未选择文件夹")
        if (path == null && uri != null) searchDirLabel = "SAF：${uri.substringAfterLast('/')}"
    }

    init {
        restartAutoSave()
    }

    fun toast(text: String) {
        message = text
        viewModelScope.launch {
            delay(2400)
            if (message == text) message = null
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        settings = store.update(transform)
        restartAutoSave()
    }

    private fun restartAutoSave() {
        autoSaveJob?.cancel()
        if (!settings.autoSave) return
        autoSaveJob = viewModelScope.launch {
            while (true) {
                delay(settings.autoSaveIntervalSec.coerceAtLeast(5) * 1000L)
                tabs.filter { it.isDirty }.forEach { tab ->
                    runCatching {
                        if (tab.ref !is DocumentRef.NewDocument) tab.save()
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 标签页
    // ------------------------------------------------------------------

    fun openDocument(ref: DocumentRef) {
        val existing = tabs.indexOfFirst { it.ref.id == ref.id }
        if (existing >= 0) {
            activeIndex = existing
            store.addRecent(ref)
            return
        }
        viewModelScope.launch {
            val model = DocumentModel(
                context = getApplication<Application>(),
                ref = ref,
                defaultEncoding = settings.defaultEncoding,
                tabWidth = settings.tabWidth,
                onDirtyChanged = { /* Compose state 已由 model 自身驱动 */ }
            )
            val result = model.load()
            if (result.isFailure) {
                toast("打开失败：${result.exceptionOrNull()?.message ?: "未知错误"}")
                model.close()
                return@launch
            }
            tabs.add(model)
            activeIndex = tabs.lastIndex
            store.addRecent(ref)
            toast("已打开 ${ref.displayName}（${model.encoding.label} / ${model.lineCount} 行）")
        }
    }

    fun newDocument() {
        val model = DocumentModel(
            context = getApplication<Application>(),
            ref = DocumentRef.NewDocument(
                id = "new:${System.nanoTime()}",
                displayName = "新文件 ${tabs.count { it.ref is DocumentRef.NewDocument } + 1}"
            ),
            defaultEncoding = settings.defaultEncoding,
            tabWidth = settings.tabWidth
        )
        model.setFullText("", recordUndo = false)
        tabs.add(model)
        activeIndex = tabs.lastIndex
        showFindBar = false
        viewModelScope.launch { _focusEditor.emit(Unit) }
    }

    fun selectTab(index: Int) {
        activeIndex = index
        matches = emptyList()
        currentMatch = -1
    }

    /** 关闭标签：未保存则先弹确认框。 */
    fun requestClose(index: Int) {
        val tab = tabs.getOrNull(index) ?: return
        if (tab.isDirty) pendingCloseIndex = index
        else closeTabNow(index)
    }

    fun confirmClosePending(save: Boolean) {
        val index = pendingCloseIndex ?: return
        val tab = tabs.getOrNull(index)
        pendingCloseIndex = null
        if (tab == null) return
        if (save) {
            viewModelScope.launch {
                if (tab.ref is DocumentRef.NewDocument) {
                    saveAsRequest = tab
                } else {
                    val r = tab.save()
                    if (r.isSuccess) closeTabNow(index) else toast("保存失败：${r.exceptionOrNull()?.message}")
                }
            }
        } else closeTabNow(index)
    }

    private fun closeTabNow(index: Int) {
        val tab = tabs.getOrNull(index) ?: return
        tab.close()
        tabs.removeAt(index)
        activeIndex = when {
            tabs.isEmpty() -> -1
            index < tabs.size -> index
            else -> tabs.lastIndex
        }
        matches = emptyList()
    }

    fun closeOthers(index: Int) {
        val toClose = tabs.indices.filter { it != index && !tabs[it].isDirty }
        val dirtyOthers = tabs.indices.filter { it != index && tabs[it].isDirty }
        if (dirtyOthers.isNotEmpty()) {
            toast("另有 ${dirtyOthers.size} 个未保存标签，已保留；请先逐个保存")
        }
        toClose.sortedDescending().forEach { closeTabNow(it) }
        activeIndex = tabs.indexOfFirst { it.ref.id == tabs[index].ref.id }.coerceAtLeast(0)
    }

    fun saveActive() {
        val tab = activeTab ?: run { toast("没有打开的文档"); return }
        if (tab.ref is DocumentRef.NewDocument) {
            saveAsRequest = tab
            return
        }
        viewModelScope.launch {
            val r = tab.save()
            toast(if (r.isSuccess) "已保存 ${tab.ref.displayName}" else "保存失败：${r.exceptionOrNull()?.message}")
        }
    }

    fun saveAs(targetRef: DocumentRef, source: DocumentModel? = null) {
        val tab = source ?: activeTab ?: return
        viewModelScope.launch {
            val r = tab.saveAs(targetRef)
            if (r.isSuccess) {
                // 另存为后让标签指向新文档（新建文档场景）
                if (tab.ref is DocumentRef.NewDocument) {
                    val idx = tabs.indexOf(tab)
                    tab.close()
                    tabs.removeAt(idx)
                    openDocument(targetRef)
                }
                toast("已另存为 ${targetRef.displayName}")
            } else toast("另存失败：${r.exceptionOrNull()?.message}")
        }
    }

    fun switchEncoding(encoding: TextEncoding) {
        val tab = activeTab ?: return
        viewModelScope.launch {
            val r = tab.switchEncoding(encoding)
            toast(if (r.isSuccess) "编码已切换为 ${encoding.label}" else "切换失败：${r.exceptionOrNull()?.message}")
        }
    }

    // ------------------------------------------------------------------
    // 查找 / 替换
    // ------------------------------------------------------------------

    fun openFind(mode: FindMode) {
        findMode = mode
        showFindBar = true
        if (mode == FindMode.FIND_IN_FILES && searchDirPath == null && searchDirUri == null) {
            toast("请先在左侧选择要搜索的文件夹")
        }
        matches = emptyList()
        currentMatch = -1
        searchError = ""
    }

    fun currentOptions() = SearchOptions(matchCase, wholeWord, regexMode)

    /** @param openResults 是否打开下方结果分栏（工具栏「查找全部」传 true）。 */
    fun runFind(openResults: Boolean = false) {
        if (query.isEmpty()) { searchError = "请输入查找内容"; return }
        if (findScope == FindScope.ALL_OPEN_DOCS) {
            runFindAllOpen()
            return
        }
        val tab = activeTab
        if (tab == null) { searchError = "没有打开的文档"; return }
        searchError = ""
        store.addSearchHistory(query)
        viewModelScope.launch {
            matches = tab.findAll(query, currentOptions(), settings.searchMaxResults)
            currentMatch = if (matches.isEmpty()) -1 else 0
            if (matches.isNotEmpty()) {
                _scrollTo.emit(matches[0].lineIndex)
                toast("找到 ${matches.size} 处匹配")
            } else toast("未找到匹配项")
            if (openResults) {
                resultScope = ResultScope.CURRENT_DOC
                showResultsPanel = true
            }
        }
    }

    /** 在所有已打开的文档中查找，结果复用 FileSearchHit，点击即切标签并定位。 */
    fun runFindAllOpen() {
        if (query.isEmpty()) { searchError = "请输入查找内容"; return }
        if (tabs.isEmpty()) { searchError = "没有打开的文档"; return }
        searchError = ""
        store.addSearchHistory(query)
        searching = true
        viewModelScope.launch {
            val opts = currentOptions()
            val hits = mutableListOf<FileSearchHit>()
            for (tab in tabs) {
                val found = tab.findAll(query, opts, settings.searchMaxResults - hits.size)
                found.forEach { m ->
                    hits.add(
                        FileSearchHit(
                            ref = tab.ref,
                            filePath = tab.ref.displayName,
                            lineNumber = m.lineIndex + 1,
                            column = m.startColumn,
                            preview = tab.getLine(m.lineIndex),
                            matchedText = m.matchedText
                        )
                    )
                }
                if (hits.size >= settings.searchMaxResults) break
            }
            fifResults = hits
            searching = false
            resultScope = ResultScope.ALL_OPEN_DOCS
            showResultsPanel = true
            toast("在 ${tabs.size} 个文档中找到 ${hits.size} 处匹配")
        }
    }

    fun moveMatch(delta: Int) {
        if (matches.isEmpty()) { runFind(); return }
        currentMatch = (currentMatch + delta + matches.size) % matches.size
        viewModelScope.launch { _scrollTo.emit(matches[currentMatch].lineIndex) }
    }

    fun replaceOne() {
        val tab = activeTab ?: return
        if (currentMatch < 0 || currentMatch >= matches.size) { runFind(); return }
        viewModelScope.launch {
            val m = matches[currentMatch]
            val line = tab.getLine(m.lineIndex)
            val next = line.substring(0, m.startColumn) + replacement + line.substring(m.endColumn)
            // 当前文档替换走 setFullText（小文件）或 setLine（大文件）
            if (tab.mode == DocumentModel.Mode.SMALL) {
                tab.setFullText(
                    tab.getFullText().replaceRange(
                        fullOffsetOf(tab, m.lineIndex, m.startColumn) until fullOffsetOf(tab, m.lineIndex, m.endColumn),
                        replacement
                    )
                )
            } else tab.setLine(m.lineIndex, next)
            runFind()
        }
    }

    private fun fullOffsetOf(tab: DocumentModel, line: Int, col: Int): Int {
        val prefix = (0 until line).sumOf { tab.getLine(it).length + 1 }
        return prefix + col
    }

    fun replaceAll() {
        val tab = activeTab ?: return
        if (query.isEmpty()) { searchError = "请输入查找内容"; return }
        viewModelScope.launch {
            val n = tab.replaceAll(query, replacement, currentOptions())
            toast("已替换 $n 处")
            runFind()
        }
    }

    // ------------------------------------------------------------------
    // Find in Files
    // ------------------------------------------------------------------

    fun setSearchDirectory(path: String?, uri: Uri?, label: String) {
        searchDirPath = path
        searchDirUri = uri
        searchDirLabel = label
    }

    fun runFindInFiles() {
        if (query.isEmpty()) { searchError = "请输入查找内容"; return }
        if (searchDirPath == null && searchDirUri == null) {
            searchError = "请先选择搜索目录"; return
        }
        searchError = ""
        store.addSearchHistory(query)
        searching = true
        fifResults = emptyList()
        viewModelScope.launch {
            val results = SearchEngine.findInFiles(
                context = getApplication(),
                directoryUri = searchDirUri,
                directoryPath = searchDirPath,
                query = query,
                options = currentOptions(),
                maxResults = settings.searchMaxResults,
                onProgress = { _, text -> searchProgress = text }
            )
            fifResults = results
            searching = false
            searchProgress = ""
            resultScope = ResultScope.FIND_IN_FILES
            showResultsPanel = true
            toast("找到 ${results.size} 处匹配")
        }
    }

    fun clearSearchResults() {
        fifResults = emptyList()
        matches = emptyList()
        currentMatch = -1
        closeResultsPanel()
    }

    /** 点击「当前文档」结果条目：滚到对应行（lineIndex 为 0-based）并高亮该匹配。 */
    fun jumpToMatch(match: MatchOccurrence, index: Int) {
        if (matches.isNotEmpty()) currentMatch = index.coerceIn(0, matches.lastIndex)
        viewModelScope.launch { _scrollTo.emit(match.lineIndex.coerceAtLeast(0)) }
    }

    /** 点击结果条目：打开对应文件并直接跳到指定行（不弹对话框，与 Notepad++ 一致）。 */
    fun jumpToHit(hit: FileSearchHit) {
        val existing = tabs.indexOfFirst { it.ref.id == hit.ref.id }
        if (existing >= 0) {
            selectTab(existing)
            viewModelScope.launch { _scrollTo.emit(hit.lineNumber - 1) }
        } else {
            openDocument(hit.ref)
            viewModelScope.launch {
                delay(400) // 等待异步打开完成后再滚动
                _scrollTo.emit(hit.lineNumber - 1)
            }
        }
    }

    /** 请求跳到某行（编辑区消费该请求）。 */
    fun consumeGotoLine(): Int? {
        return if (pendingGotoLine > 0) {
            val l = pendingGotoLine
            pendingGotoLine = -1
            l
        } else null
    }

    fun requestGotoLineDialog() {
        gotoLineRequest = true
    }

    fun gotoLine(line: Int) {
        viewModelScope.launch { _scrollTo.emit(line - 1) }
    }

    // ------------------------------------------------------------------
    // 键盘快捷键入口（由 Activity 转发）
    // ------------------------------------------------------------------

    fun handleShortcut(ctrl: Boolean, shift: Boolean, key: String): Boolean {
        if (!ctrl) return false
        return when (key.lowercase()) {
            "f" -> { openFind(if (shift) FindMode.FIND_IN_FILES else FindMode.FIND); true }
            "h" -> { openFind(FindMode.REPLACE); true }
            "s" -> {
                if (shift) saveAsRequest = activeTab else saveActive()
                true
            }
            "o" -> { requestOpenFile(); true }
            "b" -> { toggleLeftPanel(); true }
            "n" -> { newDocument(); true }
            "w" -> { activeIndex.takeIf { it >= 0 }?.let { requestClose(it) }; true }
            "g" -> { requestGotoLineDialog(); true }
            "z" -> { if (shift) redo() else undo(); true }
            "y" -> { redo(); true }
            else -> false
        }
    }

    fun requestOpenFile() { openFileRequest = true }

    fun undo() { activeTab?.undo() }

    fun redo() { activeTab?.redo() }
}
