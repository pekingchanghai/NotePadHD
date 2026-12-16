package com.example.notepadhd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * 细长滚动位置指示条（Notepad++ 风格"滚动条缩略图"）。
 *
 * 作用：在浏览窗口右侧用一条细轨 + 滑块表示"当前看到的这段内容
 * 处在整篇文档的什么位置、占多大比例"。大文件缩放到极小比例时
 * 依然一眼可知进度，比系统默认滚动条的像素显卡尺更直观。
 *
 * @param fraction  当前滚动进度，0f = 顶部，1f = 底部。
 * @param thumbRatio 可视区域占全文的比例，0..1（会自动夹到最小可点尺寸）。
 * @param onSeek    用户点击轨道 / 拖动滑块时回调新的进度（0..1）。
 */
@Composable
fun ScrollbarIndicator(
    fraction: Float,
    thumbRatio: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    trackColor: Color = Color.Transparent,
    thumbColor: Color = Color(0x88999999)
) {
    var heightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val seek by rememberUpdatedState(onSeek)
    val barWidth = 10.dp

    // 滑块高度：至少 28dp 保证可点可拖；至多占满轨道。
    val minThumbPx = with(density) { 28.dp.toPx() }
    val thumbHeightPx = if (heightPx <= 0) 0f else {
        (heightPx * thumbRatio.coerceIn(0.03f, 1f))
            .coerceAtLeast(minThumbPx)
            .coerceAtMost(heightPx.toFloat())
    }
    val travel = (heightPx - thumbHeightPx).coerceAtLeast(0f)

    fun seekTo(y: Float) {
        if (heightPx <= 0 || travel <= 0f) return
        // 让滑块中心对准点击位置，拖动手感更自然。
        val next = ((y - thumbHeightPx / 2f) / travel).coerceIn(0f, 1f)
        seek(next)
    }

    // 局部函数每次重组都拿到最新的 thumbHeightPx / travel / seek，
    // 把它们作为 key 保证 pointerInput 闭包不会捕获过期值。
    val tapSeek: (Float) -> Unit = { y -> seekTo(y) }
    val dragSeek: (Float) -> Unit = { y -> seekTo(y) }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(barWidth)
            .onSizeChanged { heightPx = it.height }
            .clip(RoundedCornerShape(barWidth / 2))
            .background(trackColor)
            // 点击轨道跳到大致位置
            .pointerInput(heightPx, thumbHeightPx, travel) {
                detectTapGestures { offset -> tapSeek(offset.y) }
            }
            // 拖动滑块连续定位
            .pointerInput(heightPx, thumbHeightPx, travel) {
                detectDragGestures(
                    onDragStart = { dragSeek(it.y) },
                    onDrag = { change, _ ->
                        change.consume()
                        dragSeek(change.position.y)
                    }
                )
            },
        contentAlignment = Alignment.TopCenter
    ) {
        if (thumbHeightPx > 0f) {
            Box(
                modifier = Modifier
                    .width(barWidth)
                    .height(with(density) { thumbHeightPx.toDp() })
                    .offset { IntOffset(0, (fraction.coerceIn(0f, 1f) * travel).roundToInt()) }
                    .clip(RoundedCornerShape(barWidth / 2))
                    .background(thumbColor)
            )
        }
    }
}
