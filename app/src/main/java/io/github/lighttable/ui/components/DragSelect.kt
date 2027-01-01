package io.github.lighttable.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** なぞって選ぶのを、どの操作で始めるか */
enum class DragSelectStart {
    /** 長押しして、そのままなぞる（写真一覧。Google フォトと同じ） */
    LongPress,

    /** 横になぞり始める（インポート。縦のなぞりはスクロール。長押しは全画面表示に使っているため） */
    Horizontal,
}

/**
 * グリッドを指でなぞって、まとめて選ぶ（写真アプリの決まった操作）。
 * なぞり始めた写真から今の写真までの範囲を、始めた写真が選ばれていなければ選び、選ばれていれば外す。
 * 範囲から外れた写真は、なぞる前の状態へ戻る。画面の上下の端に近づくと、一覧が自動でスクロールする。
 *
 * @param itemOf グリッドの項目の key から、選べる項目（写真）。見出しなど写真でなければ null
 * @param order 表示順の写真。範囲はこの並びで決める
 * @param selectable 選べるか（取込済などは範囲に入っても変えない）
 */
@Composable
fun <T : Any> Modifier.dragSelect(
    grid: LazyGridState,
    start: DragSelectStart,
    itemOf: (Any) -> T?,
    order: List<T>,
    selected: Set<T>,
    onSelection: (Set<T>) -> Unit,
    selectable: (T) -> Boolean = { true },
    enabled: Boolean = true,
): Modifier {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val currentOrder by rememberUpdatedState(order)
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelection by rememberUpdatedState(onSelection)
    val currentItemOf by rememberUpdatedState(itemOf)
    val currentSelectable by rememberUpdatedState(selectable)
    val currentEnabled by rememberUpdatedState(enabled)

    // グリッドの窓の中の位置。選び始めにヘッダーが出てグリッドがずれても、指の実際の移動量を測れるように（I-1）
    val origin = remember { GridOrigin() }

    return onGloballyPositioned { origin.value = it.positionInWindow() }.pointerInput(grid, start) {
        val edge = AUTO_SCROLL_EDGE.toPx()
        val maxSpeed = AUTO_SCROLL_SPEED.toPx()

        // 指の下の写真。操作バーやナビゲーションバーの裏（下の余白）に指が入っても、裏の写真は拾わず、見えている端の写真を拾う。
        // armed が false（選び始めてから指を本当に動かしていない）なら拾わない
        fun itemAt(p: Offset, armed: Boolean = true): T? {
            val y = band(grid, edge, maxSpeed).pickWhileDragging(p.y, armed) ?: return null
            return grid.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                p.x >= info.offset.x && p.x < info.offset.x + info.size.width && y >= info.offset.y && y < info.offset.y + info.size.height
            }?.let { currentItemOf(it.key) }
        }

        awaitEachGesture {
            // 使えるかは、指が触れてから確かめる。触れる前に抜けると、awaitEachGesture が指を待たずに
            // すぐ次の回へ進み、メインスレッドで回り続けて固まる（インポートで全画面表示を開いたとき）
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!currentEnabled) return@awaitEachGesture
            val begin: Offset = when (start) {
                DragSelectStart.LongPress -> awaitLongPressOrCancellation(down.id)?.position ?: return@awaitEachGesture
                DragSelectStart.Horizontal -> {
                    var horizontal = false
                    val slop = awaitTouchSlopOrCancellation(down.id) { change, over ->
                        // 横向きになぞり始めたときだけ受ける（縦は一覧のスクロールに渡す）
                        if (abs(over.x) > abs(over.y)) {
                            horizontal = true
                            change.consume()
                        }
                    }
                    if (slop == null || !horizontal) return@awaitEachGesture
                    down.position
                }
            }
            if (!currentEnabled) return@awaitEachGesture
            // 上に留まった日付の見出しの上からは始めない（すぐ下の写真を選ばないように）
            if (begin.y < grid.layoutInfo.visibleItemsInfo.pinnedDayBottom()) return@awaitEachGesture
            val anchor = itemAt(begin) ?: return@awaitEachGesture

            val range = DragRange(anchor, currentSelected, currentSelectable)
            // 指が同じ写真の上にあるあいだは、範囲を作り直さず、知らせもしない（I-14）
            fun apply(to: T) {
                range.selectionTo(to, currentOrder, currentSelectable)?.let(currentOnSelection)
            }
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            apply(anchor)

            // 上下の端の近くでは、指が止まっていても一覧を流す。
            // ただし、選び始めた場所から指を動かしてから（端の近くの写真を長押ししただけで流れないように。
            // 選択を始めると下の操作バーが出て一覧が短くなり、指が端の近くに入ることもある）。
            // 動かしたかは、窓の中の指の移動量で決める（選び始めにヘッダーが出てグリッドが下がると、
            // グリッドの中の指の位置だけが変わるため。I-1）
            val beginOrigin = origin.value
            var last = begin
            var armed = false
            val slop = viewConfiguration.touchSlop
            val autoScroll: Job = scope.launch {
                while (isActive) {
                    val speed = band(grid, edge, maxSpeed).speed(last.y, armed)
                    if (speed != 0f) {
                        grid.scrollBy(speed)
                        itemAt(last)?.let { apply(it) }
                    }
                    delay(16)
                }
            }
            try {
                trackUntilUp(down.id) { p ->
                    last = p
                    if (!armed && fingerTravel(begin, beginOrigin, p, origin.value) > slop) armed = true
                    // 指を本当に動かすまでは、長押しした 1 枚のまま（I-1 の残り）
                    itemAt(p, armed)?.let { apply(it) }
                }
            } finally {
                autoScroll.cancel()
            }
        }
    }
}

/**
 * なぞって選ぶ 1 回分の範囲。なぞり始めた写真（anchor）から今の写真までを、始めた写真が選ばれていなければ選び、
 * 選ばれていれば外す。範囲から外れた写真は、なぞる前の状態（initial）へ戻る。選べない写真は範囲に入っても変えない
 */
internal class DragRange<T : Any>(private val anchor: T, private val initial: Set<T>, selectable: (T) -> Boolean) {
    private val adding = !(anchor in initial && selectable(anchor))
    private var last: T? = null

    /** to までなぞったときの選択。前回と同じ写真のとき、どちらかが並びにないときは null（知らせ直さない） */
    fun selectionTo(to: T, order: List<T>, selectable: (T) -> Boolean): Set<T>? {
        if (to == last) return null
        val a = order.indexOf(anchor)
        val b = order.indexOf(to)
        if (a < 0 || b < 0) return null
        last = to
        val range = order.subList(minOf(a, b), maxOf(a, b) + 1).filter(selectable).toSet()
        return if (adding) initial + range else initial - range
    }
}

/** 指を離すまで位置を伝える。下の部品（写真のタップ、一覧のスクロール）には渡さない */
private suspend fun AwaitPointerEventScope.trackUntilUp(id: PointerId, onMove: (Offset) -> Unit) {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val change = event.changes.firstOrNull { it.id == id } ?: event.changes.firstOrNull() ?: return
        change.consume()
        if (!change.pressed) return
        onMove(change.position)
    }
}

/** グリッドの窓の中の位置（描き直しを起こさないよう、状態ではなくただの値で持つ） */
private class GridOrigin {
    var value: Offset = Offset.Zero
}

/**
 * 指の実際の移動量（px）。位置はグリッドの中の位置（begin・now）と、そのときのグリッドの窓の中の位置（origin）で渡す。
 * グリッドがずれた分は数えない（I-1）
 */
internal fun fingerTravel(begin: Offset, beginOrigin: Offset, now: Offset, nowOrigin: Offset): Float =
    ((now + nowOrigin) - (begin + beginOrigin)).getDistance()

/** いまのグリッドの見えている帯。上に留まった日付の見出しと、下の余白（操作バー・ナビゲーションバーの裏）を除く。どちらも途中で変わるので毎回読む */
private fun band(grid: LazyGridState, edge: Float, maxSpeed: Float): DragSelectBand {
    val info = grid.layoutInfo
    return DragSelectBand(
        top = info.visibleItemsInfo.pinnedDayBottom().toFloat(),
        // 上の余白は、一覧の上の端に隠れている（pinnedDayRoom）
        bottom = (info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding).toFloat(),
        edge = edge,
        maxSpeed = maxSpeed,
    )
}

/**
 * なぞって選ぶときに、指を受ける帯（グリッドの中の位置、px）。上下の余白の裏（下の操作バーやナビゲーションバーに
 * 重なった所）は除く。自動スクロールの速さと、指の下の写真を拾う位置をここで決める（I-2）
 *
 * @param edge 端からこの距離に入ると自動で流す
 * @param maxSpeed 端に着いたときの速さ（px／回）
 */
internal class DragSelectBand(val top: Float, val bottom: Float, private val edge: Float, private val maxSpeed: Float) {
    /**
     * 指の位置 y での自動スクロールの速さ（px／回。負は上へ）。端に近いほど速く、帯の外では最も速い。
     * armed は、選び始めてから指を動かしたか（動かすまでは流さない）
     */
    fun speed(y: Float, armed: Boolean): Float {
        if (!armed || edge <= 0f) return 0f
        return when {
            y < top + edge -> -maxSpeed * (1f - (y - top) / edge).coerceIn(0f, 1f)
            y > bottom - edge -> maxSpeed * (1f - (bottom - y) / edge).coerceIn(0f, 1f)
            else -> 0f
        }
    }

    /** 写真を拾う位置。帯の外は帯の端へ寄せる（裏に隠れた写真を、見えないまま範囲に入れないように） */
    fun pick(y: Float): Float = y.coerceIn(top, maxOf(top, bottom - 1f))

    /**
     * なぞっているあいだに写真を拾う位置。指を本当に動かすまで（armed でないあいだ）は null で、範囲を変えない
     * （選び始めにヘッダーが出てグリッドが下がると、指は止まっていてもグリッドの上に出て、帯の上端へ寄せた先頭の行を
     * 拾っていた。I-1 の残り）
     */
    fun pickWhileDragging(y: Float, armed: Boolean): Float? = if (armed) pick(y) else null
}

private val AUTO_SCROLL_EDGE = 72.dp
private val AUTO_SCROLL_SPEED = 18.dp
