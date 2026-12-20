package com.example.notepadhd.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs

/**
 * 双指捏合缩放：仅当同时按下 2 个及以上指针时才消费事件并回调缩放系数，
 * 单指滚动 / 点击仍交给内部的 LazyColumn、verticalScroll 等组件处理，
 * 因此可以同时保留「单指滚动」和「双指改字号」两种手势。
 *
 * 关键点：必须在 [PointerEventPass.Initial] 阶段观察事件。若用 Main 阶段，
 * 子组件（LazyColumn / BasicTextField 的滚动）会先消费掉指针事件，
 * 导致此处看到 isConsumed=true 而直接放弃手势 —— 这正是「双指缩放无响应」的根因。
 *
 * 每个窗口各自持有一个 scale 状态，互不影响（单个窗口中的文字大小独立调整）。
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.pinchZoom(onZoom: (Float) -> Unit): Modifier = this.pointerInput(Unit) {
    awaitEachGesture {
        // 第一根手指按下时启动手势；不要求未被消费（子组件可能已消费 DOWN）。
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        while (true) {
            // Initial 阶段先于子组件拿到事件，此时事件尚未被滚动消费。
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } >= 2) {
                val z = event.calculateZoom()
                if (z.isFinite() && abs(z - 1f) > 0.001f) onZoom(z)
                // 双指缩放时消费全部指针位移，阻止子组件同时滚动；
                // 单指事件保持未消费，滚动/点击照常工作。
                event.changes.forEach { it.consume() }
            }
            // 所有手指抬起后结束本轮手势。
            if (event.changes.none { it.pressed }) break
        }
    }
}
