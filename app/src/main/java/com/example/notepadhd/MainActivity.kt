package com.example.notepadhd

import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.notepadhd.data.DocumentRef
import com.example.notepadhd.text.DocumentModel
import com.example.notepadhd.ui.AppRoot
import com.example.notepadhd.ui.MainViewModel
import com.example.notepadhd.ui.theme.NotePadTheme

/**
 * 入口 Activity。
 * - 三个 SAF 入口：打开文件、打开文件夹（Find in Files）、另存为；
 * - 外接键盘快捷键：Ctrl+N/O/S/Shift+S/F/Shift+F/H/W/B/G/Z/Y，在 onPreviewKeyEvent
 *   阶段按 Key 常量精确匹配（不用 toString），优先于 TextField 的默认按键处理。
 */
class MainActivity : ComponentActivity() {

    private var pendingSaveAsModel: DocumentModel? = null
    private var openDocLauncher: ActivityResultLauncher<Array<String>>? = null
    private var openTreeLauncher: ActivityResultLauncher<Uri?>? = null
    private var saveAsLauncher: ActivityResultLauncher<String>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        openDocLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            grantPersistable(uri)
            val name = queryDisplayName(uri) ?: "SAF 文档"
            appViewModel?.openDocument(DocumentRef.SafUri(uri.toString(), name))
        }
        openTreeLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri == null) return@registerForActivityResult
            grantPersistable(uri)
            appViewModel?.setSearchDir(null, uri.toString())
        }
        saveAsLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri == null) return@registerForActivityResult
            grantPersistable(uri)
            val model = pendingSaveAsModel ?: return@registerForActivityResult
            pendingSaveAsModel = null
            appViewModel?.saveAs(
                DocumentRef.SafUri(uri.toString(), queryDisplayName(uri) ?: "未命名.txt"),
                source = model
            )
        }

        setContent {
            val vm: MainViewModel = viewModel()
            appViewModel = vm

            NotePadTheme(dark = vm.settings.themeDark) {
                AppRoot(
                    vm = vm,
                    onPickSafFile = { openDocLauncher?.launch(arrayOf("*/*")) },
                    onPickSafTree = { openTreeLauncher?.launch(null) },
                    hasFileAccess = hasFileAccess(),
                    onRequestFileAccess = { requestFileAccess() },
                    onPickSaveAs = { model ->
                        pendingSaveAsModel = model
                        saveAsLauncher?.launch(model.ref.displayName.ifEmpty { "note.txt" })
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.isCtrlPressed && !event.isAltPressed) {
                                val key = event.key.shortcutName() ?: return@onPreviewKeyEvent false
                                vm.handleShortcut(true, event.isShiftPressed, key)
                            } else false
                        }
                )
            }
        }
    }

    /** Android 11+ 目录树浏览需要 MANAGE_EXTERNAL_STORAGE；SAF 入口是无需此权限的替代路径。 */
    private fun hasFileAccess(): Boolean =
        Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()

    private fun requestFileAccess() {
        if (hasFileAccess()) return
        runCatching {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            intent.data = Uri.parse("package:$packageName")
            startActivity(intent)
        }.onFailure {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    private fun grantPersistable(uri: Uri) {
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        val cursor = contentResolver.query(uri, null, null, null, null) ?: return null
        return cursor.use {
            val idx = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && it.moveToFirst()) it.getString(idx) else null
        }
    }

    /** Compose 的 Key.toString() 在不同版本格式不同，必须按常量精确映射。 */
    private fun Key.shortcutName(): String? = when (this) {
        Key.F -> "f"
        Key.H -> "h"
        Key.O -> "o"
        Key.S -> "s"
        Key.N -> "n"
        Key.W -> "w"
        Key.B -> "b"
        Key.G -> "g"
        Key.Z -> "z"
        Key.Y -> "y"
        else -> null
    }

    companion object {
        var appViewModel: MainViewModel? = null   // SAF 回调中访问 ViewModel 的桥接
    }
}
