package com.example.notepadhd.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.notepadhd.data.AppSettings
import com.example.notepadhd.data.TextEncoding

/** 设置面板：编码默认值 / Tab / 行号 / 主题 / 自动保存 / 搜索默认 / 高亮。 */
@Composable
fun SettingsPanel(
    settings: AppSettings,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("设置", style = MaterialTheme.typography.headlineSmall)
            Row(Modifier.weight(1f)) {}
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "关闭") }
        }
        HorizontalDivider(Modifier.padding(vertical = 12.dp))

        SectionTitle("编辑器")
        SwitchRow("显示行号", settings.showLineNumbers) { checked ->
            onChange { s -> s.copy(showLineNumbers = checked) }
        }
        SwitchRow("语法高亮", settings.syntaxHighlight) { onChange { s -> s.copy(syntaxHighlight = it) } }
        SwitchRow("深色主题（默认）", settings.themeDark) { onChange { s -> s.copy(themeDark = it) } }
        SwitchRow("Tab 替换为空格", settings.tabToSpaces) { onChange { s -> s.copy(tabToSpaces = it) } }

        Text("Tab 宽度：${settings.tabWidth}", style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 12.dp))
        Slider(
            value = settings.tabWidth.toFloat(),
            onValueChange = { onChange { s -> s.copy(tabWidth = it.toInt().coerceIn(2, 16)) } },
            valueRange = 2f..16f,
            steps = 14
        )

        Text("字体大小：${settings.fontSize.toInt()} sp", style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = settings.fontSize,
            onValueChange = { onChange { s -> s.copy(fontSize = it) } },
            valueRange = 10f..28f
        )
        Text("提示：在编辑区双指缩放也可调整字体大小", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)

        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        SectionTitle("文件与保存")
        Text("默认编码：${settings.defaultEncoding.label}", style = MaterialTheme.typography.bodyMedium)
        Row {
            Text("手动选择：", style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.align(Alignment.CenterVertically))
        }
        Text(
            TextEncoding.all.joinToString(" / ") { it.label },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextEncoding.all.forEach { enc ->
                Text(
                    enc.label,
                    color = if (enc == settings.defaultEncoding) MaterialTheme.colorScheme.primary else Color.Gray,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .clickable { onChange { s -> s.copy(defaultEncoding = enc) } }
                        .padding(horizontal = 5.dp, vertical = 8.dp)
                )
            }
        }

        SwitchRow("自动保存", settings.autoSave) { onChange { s -> s.copy(autoSave = it) } }
        if (settings.autoSave) {
            Text("自动保存间隔：${settings.autoSaveIntervalSec} 秒", style = MaterialTheme.typography.bodyMedium)
            Slider(
                value = settings.autoSaveIntervalSec.toFloat(),
                onValueChange = { onChange { s -> s.copy(autoSaveIntervalSec = it.toInt().coerceIn(5, 300)) } },
                valueRange = 5f..120f
            )
        }

        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        SectionTitle("搜索默认值")
        SwitchRow("默认区分大小写", settings.searchCase) { onChange { s -> s.copy(searchCase = it) } }
        SwitchRow("默认全字匹配", settings.searchWholeWord) { onChange { s -> s.copy(searchWholeWord = it) } }
        SwitchRow("默认正则表达式", settings.searchRegex) { onChange { s -> s.copy(searchRegex = it) } }
        Text("最大搜索结果数：${settings.searchMaxResults}", style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 10.dp))
        Slider(
            value = settings.searchMaxResults.toFloat(),
            onValueChange = { onChange { s -> s.copy(searchMaxResults = it.toInt().coerceIn(200, 20000)) } },
            valueRange = 500f..10000f
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 6.dp))
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
