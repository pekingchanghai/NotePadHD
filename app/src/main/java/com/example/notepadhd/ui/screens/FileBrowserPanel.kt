package com.example.notepadhd.ui.screens

import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.notepadhd.R
import com.example.notepadhd.data.FileNode
import com.example.notepadhd.data.RecentFile
import com.example.notepadhd.data.StorageRoot
import com.example.notepadhd.data.StorageVolumes
import com.example.notepadhd.text.FileSourceProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 左侧文件面板：内部存储目录树 + SAF 文档入口 + 最近打开。
 * 横屏平板常驻分栏，点击文件即打开新标签。
 */
@Composable
fun FileBrowserPanel(
    recent: List<RecentFile>,
    onOpen: (com.example.notepadhd.data.DocumentRef) -> Unit,
    onPickSafTree: () -> Unit,
    onPickSafFile: () -> Unit,
    onSelectSearchDir: (path: String?, uri: String?) -> Unit,
    hasFileAccess: Boolean = true,
    onRequestFileAccess: () -> Unit = {},
    fontScale: Float = 1f,
    onFontScaleChange: (Float) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scheme = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    // 枚举全部已挂载存储：内部存储 + SD 卡（若有）
    val roots = remember { StorageVolumes.list(context) }
    val primaryRoot = remember { roots.firstOrNull { it.isPrimary } ?: roots.firstOrNull() }
    var currentDir by remember {
        mutableStateOf(primaryRoot?.path ?: Environment.getExternalStorageDirectory().absolutePath)
    }
    var revision by remember { mutableIntStateOf(0) }
    var showRecent by remember { mutableStateOf(false) }
    val atRoot = roots.any { it.path == currentDir }

    val nodes = remember(currentDir, revision) {
        runCatching {
            val dir = File(currentDir)
            (dir.listFiles() ?: emptyArray())
                .filter { it.name.startsWith(".").not() || it.name == ".config" }
                .map {
                    FileNode(
                        name = it.name,
                        path = it.absolutePath,
                        isDirectory = it.isDirectory,
                        lastModified = it.lastModified(),
                        size = if (it.isFile) it.length() else 0,
                        canRead = it.canRead(),
                        canWrite = it.canWrite()
                    )
                }
                .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        }.getOrDefault(emptyList())
    }

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(painterResource(R.drawable.ic_storage), null, modifier = Modifier.size(18.dp), tint = androidx.compose.ui.graphics.Color.Unspecified)
            Text(
                text = if (showRecent) "最近打开" else currentDir,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
                    .clickable {
                        showRecent = !showRecent
                        if (!showRecent) currentDir = primaryRoot?.path ?: currentDir
                    }
            )
            IconButton(onClick = {
                showRecent = false
                if (!atRoot) {
                    currentDir = File(currentDir).parentFile?.absolutePath ?: currentDir
                    revision++
                }
            }) { Text("↑") }
            IconButton(onClick = { revision++ }) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新")
            }
        }

        if (!hasFileAccess) {
            Text(
                "⚠ 点此授予内部存储访问（或用下方 SAF 文档）",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onRequestFileAccess)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
        // 多存储根（内部存储 + SD 卡）切换条；只有一个存储时保持原有界面
        if (roots.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                roots.forEach { root ->
                    StorageRootChip(
                        root = root,
                        selected = currentDir == root.path || currentDir.startsWith(root.path + File.separator),
                        onClick = {
                            showRecent = false
                            currentDir = root.path
                            revision++
                        }
                    )
                }
            }
        }
        Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            Text(
                "SAF 文档",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.clickable { onPickSafFile() }
            )
            Text("  |  ", color = Color.Gray)
            Text(
                "打开文件夹",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.clickable { onPickSafTree() }
            )
        }
        HorizontalDivider()

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            if (showRecent) {
                items(recent, key = { it.ref.id }) { item ->
                    RecentRow(item, scheme, fontScale) { onOpen(item.ref) }
                }
            } else {
                if (!atRoot && currentDir != "/") {
                    item {
                        Text(
                            "📁 .. (上级目录)",
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    currentDir = File(currentDir).parentFile?.absolutePath ?: "/"
                                    revision++
                                }
                                .padding(12.dp),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                items(nodes, key = { it.path }) { node ->
                    FileRow(node, scheme, fontScale, onOpen, onSelectSearchDir) {
                        if (node.isDirectory) {
                            currentDir = node.path
                            revision++
                        } else {
                            onOpen(com.example.notepadhd.data.DocumentRef.FilePath(node.path))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageRootChip(root: StorageRoot, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = "${if (root.isRemovable) "🗂" else "💾"} ${root.label}",
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        modifier = Modifier
            .padding(end = 8.dp)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

@Composable
private fun FileRow(
    node: FileNode,
    scheme: SimpleDateFormat,
    fontScale: Float,
    onOpen: (com.example.notepadhd.data.DocumentRef) -> Unit,
    onSelectSearchDir: (String?, String?) -> Unit,
    onClick: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onClick() }
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(if (node.isDirectory) R.drawable.ic_folder else R.drawable.ic_file),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = androidx.compose.ui.graphics.Color.Unspecified
            )
            Column(modifier = Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(node.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = MaterialTheme.typography.bodySmall.fontSize * fontScale))
                Text(
                    "${scheme.format(java.util.Date(node.lastModified))}  ${if (node.isDirectory) "" else formatSize(node.size)}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = MaterialTheme.typography.labelSmall.fontSize * fontScale)
                )
            }
            if (!node.isDirectory) {
                Text(
                    "打开",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.clickable { onOpen(com.example.notepadhd.data.DocumentRef.FilePath(node.path)) }
                )
            } else {
                Text(
                    "搜索",
                    color = MaterialTheme.colorScheme.secondary,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.clickable { onSelectSearchDir(node.path, null) }
                )
            }
        }
    }
}

@Composable
private fun RecentRow(item: RecentFile, scheme: SimpleDateFormat, fontScale: Float, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(painterResource(R.drawable.ic_history), null, modifier = Modifier.size(18.dp), tint = androidx.compose.ui.graphics.Color.Unspecified)
        Column(Modifier.padding(start = 8.dp)) {
            Text(item.ref.displayName, style = MaterialTheme.typography.bodySmall.copy(
                fontSize = MaterialTheme.typography.bodySmall.fontSize * fontScale))
            Text(scheme.format(java.util.Date(item.openedAt)), style = MaterialTheme.typography.labelSmall.copy(
                fontSize = MaterialTheme.typography.labelSmall.fontSize * fontScale),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun formatSize(size: Long): String = when {
    size < 1024 -> "$size B"
    size < 1024 * 1024 -> "${size / 1024} KB"
    else -> String.format(Locale.getDefault(), "%.1f MB", size / 1024.0 / 1024.0)
}
