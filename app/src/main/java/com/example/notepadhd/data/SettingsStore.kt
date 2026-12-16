package com.example.notepadhd.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** 设置持久化：对应设置面板全部条目，改动即时生效并落盘。 */
class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("notepadhd_settings", Context.MODE_PRIVATE)

    var settings: AppSettings = load()
        private set

    fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        val next = transform(settings)
        settings = next
        save(next)
        return next
    }

    private fun load(): AppSettings = AppSettings(
        defaultEncoding = TextEncoding.fromLabel(prefs.getString(KEY_ENCODING, TextEncoding.UTF_8.label) ?: ""),
        tabWidth = prefs.getInt(KEY_TAB_WIDTH, 4),
        tabToSpaces = prefs.getBoolean(KEY_TAB_TO_SPACES, false),
        showLineNumbers = prefs.getBoolean(KEY_LINE_NUMBERS, true),
        themeDark = prefs.getBoolean(KEY_THEME_DARK, true),
        syntaxHighlight = prefs.getBoolean(KEY_HIGHLIGHT, true),
        autoSave = prefs.getBoolean(KEY_AUTO_SAVE, false),
        autoSaveIntervalSec = prefs.getInt(KEY_AUTO_SAVE_INTERVAL, 30),
        searchCase = prefs.getBoolean(KEY_SEARCH_CASE, false),
        searchWholeWord = prefs.getBoolean(KEY_SEARCH_WHOLE, false),
        searchRegex = prefs.getBoolean(KEY_SEARCH_REGEX, false),
        searchMaxResults = prefs.getInt(KEY_MAX_RESULTS, 5000),
        fontSize = prefs.getFloat(KEY_FONT_SIZE, 15f),
        showLeftPanel = prefs.getBoolean(KEY_SHOW_LEFT_PANEL, true)
    )

    private fun save(s: AppSettings) = prefs.edit {
        putString(KEY_ENCODING, s.defaultEncoding.label)
        putInt(KEY_TAB_WIDTH, s.tabWidth)
        putBoolean(KEY_TAB_TO_SPACES, s.tabToSpaces)
        putBoolean(KEY_LINE_NUMBERS, s.showLineNumbers)
        putBoolean(KEY_THEME_DARK, s.themeDark)
        putBoolean(KEY_HIGHLIGHT, s.syntaxHighlight)
        putBoolean(KEY_AUTO_SAVE, s.autoSave)
        putInt(KEY_AUTO_SAVE_INTERVAL, s.autoSaveIntervalSec)
        putBoolean(KEY_SEARCH_CASE, s.searchCase)
        putBoolean(KEY_SEARCH_WHOLE, s.searchWholeWord)
        putBoolean(KEY_SEARCH_REGEX, s.searchRegex)
        putInt(KEY_MAX_RESULTS, s.searchMaxResults)
        putFloat(KEY_FONT_SIZE, s.fontSize)
        putBoolean(KEY_SHOW_LEFT_PANEL, s.showLeftPanel)
    }

    fun addRecent(ref: DocumentRef) {
        val list = recent.toMutableList()
        list.removeAll { it.ref.id == ref.id }
        list.add(0, RecentFile(ref, System.currentTimeMillis()))
        prefs.edit {
            putStringSet(KEY_RECENT, list.take(20).map { "${it.ref.id}\u0000${it.ref.displayName}" }.toSet())
        }
        recent = list.take(20)
    }

    var recent: List<RecentFile> = loadRecent()
        private set

    // ---- 查找历史（最近使用过的查找文本，最多 20 条）----
    var searchHistory: List<String> = loadSearchHistory()
        private set

    fun addSearchHistory(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val next = (listOf(q) + searchHistory.filter { it != q }).take(20)
        searchHistory = next
        prefs.edit { putString(KEY_SEARCH_HISTORY, next.joinToString("\u0001")) }
    }

    private fun loadSearchHistory(): List<String> =
        (prefs.getString(KEY_SEARCH_HISTORY, "") ?: "")
            .split('\u0001')
            .filter { it.isNotEmpty() }
            .take(20)

    private fun loadRecent(): List<RecentFile> =
        (prefs.getStringSet(KEY_RECENT, emptySet()) ?: emptySet()).mapNotNull { raw ->
            val parts = raw.split('\u0000', limit = 2)
            if (parts.size != 2) return@mapNotNull null
            val ref = when {
                parts[0].startsWith("saf:") -> DocumentRef.SafUri(parts[0].removePrefix("saf:"), parts[1])
                parts[0].startsWith("file:") -> DocumentRef.FilePath(parts[0].removePrefix("file:"))
                else -> return@mapNotNull null
            }
            RecentFile(ref, System.currentTimeMillis())
        }.sortedByDescending { it.openedAt }

    companion object {
        private const val KEY_ENCODING = "encoding"
        private const val KEY_TAB_WIDTH = "tab_width"
        private const val KEY_TAB_TO_SPACES = "tab_to_spaces"
        private const val KEY_LINE_NUMBERS = "line_numbers"
        private const val KEY_THEME_DARK = "theme_dark"
        private const val KEY_HIGHLIGHT = "highlight"
        private const val KEY_AUTO_SAVE = "auto_save"
        private const val KEY_AUTO_SAVE_INTERVAL = "auto_save_interval"
        private const val KEY_SEARCH_CASE = "search_case"
        private const val KEY_SEARCH_WHOLE = "search_whole"
        private const val KEY_SEARCH_REGEX = "search_regex"
        private const val KEY_MAX_RESULTS = "max_results"
        private const val KEY_FONT_SIZE = "font_size"
        private const val KEY_SHOW_LEFT_PANEL = "show_left_panel"
        private const val KEY_RECENT = "recent"
        private const val KEY_SEARCH_HISTORY = "search_history"
    }
}

/** 与 Models.kt 中的 AppSettings 合并：这里补充持久化字段。 */
data class AppSettings(
    val themeDark: Boolean = true,
    val defaultEncoding: TextEncoding = TextEncoding.UTF_8,
    val tabWidth: Int = 4,
    val tabToSpaces: Boolean = false,
    val showLineNumbers: Boolean = true,
    val syntaxHighlight: Boolean = true,
    val autoSave: Boolean = false,
    val autoSaveIntervalSec: Int = 30,
    val searchCase: Boolean = false,
    val searchWholeWord: Boolean = false,
    val searchRegex: Boolean = false,
    val searchMaxResults: Int = 5000,
    val fontSize: Float = 15f,
    /** 左侧文件夹栏是否显示（可切换并持久化）。 */
    val showLeftPanel: Boolean = true
)
