package io.github.lighttable.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import io.github.lighttable.ui.theme.LtMotion
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.ScrollableState

/**
 * スクロールで避けるヘッダーの状態（SPEC 4.8）。offset は 0（全部見える）〜 −高さ（隠れた）。
 * 下へスクロールすると、まずヘッダーが上へ避け、上へスクロールすると、どこにいてもまずヘッダーが戻る（Twitter のタイムラインと同じ）。
 * 指を離したときに途中なら、近いほうへ収まる。中身がスクロールできない（短い）ときは動かない。
 */
@Stable
class CollapsingHeaderState(initialOffset: Float = 0f) {
    var offset by mutableFloatStateOf(initialOffset)
        private set

    /** 畳み切った状態から作り直したか。はじめて高さを測ったときに、その高さで畳み切る（K-2） */
    private var restoredCollapsed = false

    /** 畳み切っているか */
    private val collapsed: Boolean get() = if (height > 0f) offset <= -height else restoredCollapsed

    /**
     * 中身がスクロールできるか（CollapsingHeaderColumn の canScroll）。できないほど短いときは、上へなぞっても畳まない（SPEC 4.8。I-17）。
     * 戻す向きはいつでも受ける（畳んだあとで中身が短くなっても、ヘッダーを戻せるように）
     */
    internal var canCollapse: () -> Boolean = { true }

    /**
     * ヘッダーの高さ（px）。測ったときに入る。畳み切っていたら、高さが変わっても畳み切ったままにする
     * （ビューアの全画面ではステータスバーの高さが 0 になる。低い高さに合わせた位置のままだと、バーが戻ったときに
     * 題名とボタンが時計・電池と重なって残る。K-2）
     */
    internal var height = 0f
        set(value) {
            if (value == field) return
            val wasCollapsed = collapsed
            field = value
            restoredCollapsed = false
            offset = if (wasCollapsed) 0f - value else offset.coerceAtLeast(0f - value)
        }

    /** 覚えておく値：位置と、畳み切っているか */
    internal fun save(): List<Any> = listOf(offset, collapsed)

    val connection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            val dy = available.y
            if (height <= 0f || dy == 0f) return Offset.Zero
            if (dy < 0f && !canCollapse()) return Offset.Zero
            val next = (offset + dy).coerceIn(-height, 0f)
            val used = next - offset
            offset = next
            return Offset(0f, used)
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            settle()
            return Velocity.Zero
        }
    }

    /** 途中で止まっていたら、近いほうへ収める */
    suspend fun settle() {
        if (offset <= -height || offset >= 0f) return
        val target = if (offset < -height / 2) -height else 0f
        animate(offset, target, animationSpec = tween(LtMotion.STANDARD, easing = LtMotion.standardEasing)) { v, _ -> offset = v }
    }

    /**
     * ヘッダーを出す（選択を始めたときなど、ヘッダーの中身を見せたいとき）。
     * follow を渡すと、ヘッダーが下がるぶん（px）を渡すので、中身をその分だけ進めると、中身は画面の上で動かない
     */
    suspend fun expand(follow: ((Float) -> Unit)? = null) {
        restoredCollapsed = false
        if (offset == 0f) return
        animate(offset, 0f, animationSpec = tween(LtMotion.STANDARD, easing = LtMotion.standardEasing)) { v, _ ->
            val d = v - offset
            offset = v
            follow?.invoke(d)
        }
    }

    internal companion object {
        /** [save] で覚えた値から作り直す */
        fun restore(saved: List<Any>): CollapsingHeaderState =
            CollapsingHeaderState(saved[0] as Float).apply { restoredCollapsed = saved[1] as Boolean }
    }
}

/**
 * ヘッダーを避けていたかを、ほかの画面へ移って戻ってきても覚えておく。一覧のスクロールの位置は覚えているので、
 * ヘッダーだけ出し直すと、ビューアから戻ったときに一覧がヘッダーの高さだけ下へずれる。
 * keys が変わったら、開いた状態から始める（一覧のスクロールの位置を同じ鍵で持ち直すとき。インポートのカードごと。F-23）
 */
@Composable
fun rememberCollapsingHeaderState(vararg keys: Any?): CollapsingHeaderState =
    rememberSaveable(*keys, saver = Saver(save = { it.save() }, restore = { CollapsingHeaderState.restore(it) })) { CollapsingHeaderState() }

/** 中身がどちらかへスクロールできるか（CollapsingHeaderColumn の canScroll に渡す） */
fun ScrollableState.canScroll(): Boolean = canScrollForward || canScrollBackward

/**
 * 上にヘッダー、下に中身を並べる。中身を下へスクロールすると、ヘッダーが上へ避けて中身が画面いっぱいになる。
 * ヘッダーは高さそのものが縮むので、中身は上へ広がる（中身もいっしょに上へ動いて見える。ヘッダーの下に隠れる部分はない）。
 * [collapsible] が false のときは避けず、ヘッダーはいつも見えたままになる（ライブラリと設定）。
 * [canScroll] は、中身がスクロールできるか（一覧の canScrollForward || canScrollBackward）。避ける画面は必ず渡す。
 * できないほど短いときは避けない（SPEC 4.8。I-17）
 */
@Composable
fun CollapsingHeaderColumn(
    modifier: Modifier = Modifier,
    state: CollapsingHeaderState = rememberCollapsingHeaderState(),
    collapsible: Boolean = true,
    canScroll: () -> Boolean = { true },
    header: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    SideEffect { state.canCollapse = canScroll }
    Column(if (collapsible) modifier.nestedScroll(state.connection) else modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .clipToBounds()
                .layout { measurable, constraints ->
                    val p = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                    state.height = p.height.toFloat()
                    val shift = state.offset.roundToInt()
                    layout(p.width, (p.height + shift).coerceAtLeast(0)) { p.place(0, shift) }
                },
            content = header,
        )
        content()
    }
}
