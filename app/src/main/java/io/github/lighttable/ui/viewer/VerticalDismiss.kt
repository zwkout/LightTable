package io.github.lighttable.ui.viewer

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.lighttable.ui.theme.LtMotion
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 全画面表示を上下のスワイプで閉じる（写真アプリの決まった操作）。
 * 縦に動かし始めたら、そのあとは写真が指に付いて上下左右に動き、離れるほど少し小さくなる（2026-11-10）。
 * 縦に一定より動かすか、縦に速く払うと閉じる。足りなければ元へ戻る。
 */
@Stable
class DismissDragState(private val scope: CoroutineScope) {
    /** 縦に動かした量（px）。閉じるかどうかと、小さくする量はこれで決める */
    var offset by mutableFloatStateOf(0f)
        private set

    /** 横に動かした量（px）。指に付いて動くだけ */
    var offsetX by mutableFloatStateOf(0f)
        private set
    private var settling: Job? = null

    /** 拡大中か（ビューアが入れる）。拡大中に閉じるときは、写真を等倍へ戻してから閉じる */
    var zoomed = false

    /** 画面の高さ（px。ビューアが入れる） */
    var height = 0f

    /** 閉じると決めたあと、等倍へ戻しきる分（0〜1） */
    private var finishing by mutableFloatStateOf(0f)

    /** 0（動かしていない）〜 1（画面の高さの半分まで動かした） */
    fun progress(height: Float): Float = if (height <= 0f) 0f else (abs(offset) / (height / 2)).coerceIn(0f, 1f)

    /**
     * 拡大した写真を、等倍へどれだけ戻すか（0〜1）。下げるほど戻り、閉じる距離を少し越えたところで等倍になる。
     * 写真は画面の枠で切られずに全体が見えてくるので、閉じたあと一覧のサムネイルへそのまま縮んでいける
     */
    fun collapse(): Float {
        val t = (progress(height) / COLLAPSE_AT).coerceIn(0f, 1f)
        return maxOf(t * t * (3 - 2 * t), finishing)
    }

    /** 閉じる。拡大したまま閉じるときは、等倍へ戻しきってから（短い動き）閉じる */
    internal fun dismiss(onDismiss: () -> Unit) {
        val from = collapse()
        if (!zoomed || from >= 0.99f) {
            onDismiss()
            return
        }
        settling?.cancel()
        settling = scope.launch {
            animate(from, 1f, animationSpec = tween(LtMotion.QUICK, easing = LtMotion.standardEasing)) { v, _ -> finishing = v }
            onDismiss()
        }
    }

    internal fun dragBy(dx: Float, dy: Float) {
        settling?.cancel()
        offsetX += dx
        offset += dy
    }

    /** 戻るジェスチャーの進み具合（0〜1）で、写真を少し下げて小さくする（上下のスワイプと同じ見た目） */
    fun backProgress(progress: Float, height: Float) {
        settling?.cancel()
        offsetX = 0f
        offset = progress * height / 4
    }

    /** 戻るジェスチャーをやめたとき、元へ戻す */
    fun cancel() = settle()

    /**
     * 元の位置へ戻す。velocity は離したときの指の縦の速さ（px/秒）。
     * 離した瞬間から元の位置へ向かって動き出すようにする（一度止まって見えないように）。
     * - 指が元の位置へ速く向かっていたら（下の動きより速ければ）、その速さを引き継ぐ
     * - 外へ向かっていたら、その勢いは捨て、はじめが速く終わりがゆっくりの動きで戻す
     *   （勢いを引き継ぐと、外へ少し流れてから折り返すので、離した瞬間に止まって見える）
     * 横は、縦と同じ長さで元へ戻す。
     */
    internal fun settle(velocity: Float = 0f) {
        finishing = 0f
        val start = offset
        val startX = offsetX
        settling = scope.launch {
            launch {
                animate(startX, 0f, animationSpec = tween(LtMotion.STANDARD, easing = LtMotion.enterEasing)) { v, _ -> offsetX = v }
            }
            val towardHome = velocity * start < 0f && abs(velocity) * LtMotion.STANDARD / 1000f > abs(start)
            if (towardHome) {
                animate(start, 0f, initialVelocity = velocity, animationSpec = spring(stiffness = Spring.StiffnessMedium)) { v, _ -> offset = v }
            } else {
                animate(start, 0f, animationSpec = tween(LtMotion.STANDARD, easing = LtMotion.enterEasing)) { v, _ -> offset = v }
            }
        }
    }
}

@Composable
fun rememberDismissDragState(): DismissDragState {
    val scope = rememberCoroutineScope()
    return remember { DismissDragState(scope) }
}

/**
 * 上下のスワイプを受ける。拡大中も受けるが、拡大中の縦の動きは写真（ZoomableImage）が先に受け、写真が縦にもう動かせない
 * ときだけここへ届く（SPEC 4.8）。
 * 縦に動かし始めるまでは、横のめくり（ページャー）と取り合う。縦が先に決まったら、離すまでの指の動きを
 * すべて先に受け取り（Initial のパス）、ページャーに渡さない。斜めや横に動かしても、写真が指に付いたまま動く
 * （前は縦だけを受けていたので、下げてから横へ動かすと、ページャーが次の写真へめくっていた）。
 */
fun Modifier.verticalDismiss(state: DismissDragState, onDismiss: () -> Unit): Modifier =
    pointerInput(state) {
        val threshold = DISMISS_DISTANCE.toPx()
        val fling = DISMISS_VELOCITY.toPx()
        val tracker = VelocityTracker()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            tracker.resetTracking()
            tracker.addPosition(down.uptimeMillis, down.position)
            // 縦に動かし始めたか（横のめくりが先なら、ページャーが受けた動きで取り消される）
            val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, over ->
                change.consume()
                state.dragBy(0f, over)
            } ?: return@awaitEachGesture
            tracker.addPosition(start.uptimeMillis, start.position)
            var pointer = start.id
            var cancelled = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == pointer }
                    ?: event.changes.firstOrNull { it.pressed }?.also { pointer = it.id }
                    ?: break
                if (!change.pressed) {
                    change.consume()
                    break
                }
                // 2 本目の指が触れたら（つまむ）、閉じる操作をやめて元へ戻す
                if (event.changes.count { it.pressed } > 1) {
                    cancelled = true
                    break
                }
                val d = change.positionChange()
                event.changes.forEach { it.consume() }
                tracker.addPosition(change.uptimeMillis, change.position)
                state.dragBy(d.x, d.y)
            }
            val v = tracker.calculateVelocity().y
            if (!cancelled && (abs(state.offset) > threshold || abs(v) > fling)) state.dismiss(onDismiss) else state.settle(if (cancelled) 0f else v)
        }
    }

/**
 * 動かしている写真（指に付いて動き、離れるほど小さく）。
 * 見た目だけ（graphicsLayer）でなく大きさと位置そのものを変える。閉じたときに一覧へ戻る動き（共有要素）が、
 * 今の小さくなった位置から始まり、つなぎ目で写真が跳ねない
 */
fun Modifier.dismissOffset(state: DismissDragState, height: Float, inLayout: () -> Boolean = { true }): Modifier = layout { measurable, constraints ->
    val w = constraints.maxWidth
    val h = constraints.maxHeight
    if (!inLayout()) {
        // 見た目だけで動かしているあいだ（dismissLayer）は、大きさと位置を変えない
        val placeable = measurable.measure(Constraints.fixed(w, h))
        return@layout layout(w, h) { placeable.place(0, 0) }
    }
    val s = 1f - state.progress(height) * 0.25f
    val placeable = measurable.measure(Constraints.fixed((w * s).roundToInt().coerceAtLeast(1), (h * s).roundToInt().coerceAtLeast(1)))
    layout(w, h) {
        placeable.place((w - placeable.width) / 2 + state.offsetX.roundToInt(), (h - placeable.height) / 2 + state.offset.roundToInt())
    }
}

private val DISMISS_DISTANCE = 96.dp

/** 拡大した写真が等倍へ戻りきる、動かした量（progress。閉じる距離の少し先） */
private const val COLLAPSE_AT = 0.25f
private val DISMISS_VELOCITY = 1200.dp

/**
 * dismissOffset と同じ動き（指に付いて動き、離れるほど小さく）を、見た目だけで付ける。写真（中央に置いた絵）に付ける。
 * 一覧から写真が広がる動き（共有要素）の途中に使う。大きさと位置そのものを変えると、広がる動きの行き先が毎コマ変わり、
 * 動きが始め直しになって写真が止まって見えるため。共有要素の中に描くので、動いているあいだも効く
 */
fun Modifier.dismissLayer(state: DismissDragState, height: Float, active: () -> Boolean): Modifier = graphicsLayer {
    if (active()) {
        val s = 1f - state.progress(height) * 0.25f
        scaleX = s
        scaleY = s
        translationX = state.offsetX
        translationY = state.offset
    }
}
