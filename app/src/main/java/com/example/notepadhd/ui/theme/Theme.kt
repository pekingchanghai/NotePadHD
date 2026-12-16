package com.example.notepadhd.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.example.notepadhd.highlight.SyntaxHighlighter

/** Notepad++ 风格配色：蓝色主操作色 + 深灰编辑器底色。 */
private val NppDark = darkColorScheme(
    primary = Color(0xFF4FC1FF),
    onPrimary = Color(0xFF0B1A24),
    primaryContainer = Color(0xFF12456B),
    secondary = Color(0xFFDCDCAA),
    background = Color(SyntaxHighlighter.DarkColors.Background),
    onBackground = Color(SyntaxHighlighter.DarkColors.Text),
    surface = Color(SyntaxHighlighter.DarkColors.Surface),
    onSurface = Color(SyntaxHighlighter.DarkColors.Text),
    surfaceVariant = Color(0xFF2D2D30),
    onSurfaceVariant = Color(0xFF9D9D9D),
    outline = Color(0xFF3F3F46),
    error = Color(0xFFF14C4C)
)

private val NppLight = lightColorScheme(
    primary = Color(0xFF0078D4),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCE8FF),
    secondary = Color(0xFF886000),
    background = Color(SyntaxHighlighter.LightColors.Background),
    onBackground = Color(SyntaxHighlighter.LightColors.Text),
    surface = Color(SyntaxHighlighter.LightColors.Surface),
    onSurface = Color(SyntaxHighlighter.LightColors.Text),
    surfaceVariant = Color(0xFFE8E8E8),
    onSurfaceVariant = Color(0xFF555555),
    outline = Color(0xFFCCCCCC),
    error = Color(0xFFC00000)
)

@Composable
fun NotePadTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) NppDark else NppLight,
        content = content
    )
}
