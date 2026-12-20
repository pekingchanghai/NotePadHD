package com.example.notepadhd.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs

/**
 * 双指捏合缩放：仅当同时按下 2 个及以上指针时才消费事件并回调缩放系数，
 * 单指滚动 / 点击仍交给内部的 LazyColumn、verticalScroll 等组件处理，
 * 因此可以同时保留「单指滚动」和「双指改字号」两种手势。
 *
 * 每个窗口各自持有一个 scale 状态，互不影响（单个窗口中的文字大小独立调整）。
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.pinchZoom(onZoom: (Float) -> Unit): Modifier = this.pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var active = true
        while (active) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val canceled = event.changes.any { it.isConsumed }
            if (canceled) {
                active = false
            } else if (event.changes.size >= 2) {
                val z = event.calculateZoom()
                if (z.isFinite() && abs(z - 1f) > 0.001f) onZoom(z)
                // 只吞掉双指位移，避免同时触发子组件的滚动
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
            if (event.changes.none { it.pressed }) active = false
        }
    }
}
