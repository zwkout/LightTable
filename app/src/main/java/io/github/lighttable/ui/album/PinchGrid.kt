package io.github.lighttable.ui.album

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.IntSize

/**
 * グリッドの行の数え方（日付の見出しは全幅の 1 コマ、その下に写真が列数ずつ並ぶ）。番号は、グリッドの item の番号と同じ。
 * 列数を変えるとき、指の下にあった写真の行の先頭へ、新しい列数でスクロールするのに使う。
 *
 * @param counts セクションごとの写真の枚数
 */
internal class GridRows(counts: IntArray) {
    /** 各セクションの見出しの番号 */
    private val sectionStart = IntArray(counts.size).also { var i = 0; counts.forEachIndexed { s, c -> it[s] = i; i += 1 + c } }

    /** 列数 n で、番号 flat のコマがある行の、先頭の番号（見出しはそのまま） */
    fun rowStart(n: Int, flat: Int): Int {
        val sec = sectionStart.binarySearch(flat).let { if (it >= 0) it else -it - 2 }
        val local = flat - sectionStart[sec]
        return if (local == 0) flat else sectionStart[sec] + 1 + ((local - 1) / n) * n
    }
}

/**
 * 2 本指のピンチで列数を 1 段ずつ変える。広げると列が減り（大きく）、つまむと列が増える。
 * 指の間隔が前の段から STEP 倍（または 1 / STEP）を超えるたびに 1 段。数え直すので、続けて何段でも変わる。
 * min 列より少なく、max 列より多くはしない（スマホは 2〜6 列。大画面は窓の大きさで決まる。GridColumns）。端の列数では何も起きない。
 * 2 本目の指が触れてから全部の指を離すまでは、下のスクロールに動きを渡さない。1 本指の操作（スクロール、タップ）には触らない。
 *
 * @param onStart 2 本目の指が触れたとき（1 本目の指で始まっていたスクロールの勢いを止める）
 * @param onStep 変わる先の列数、2 本指の重心、この領域の大きさ、このピンチで最初の段かどうか
 * @param onEnd 指を離したとき。このピンチで列数が変わったときだけ、最後の列数で呼ぶ
 */
@Composable
internal fun Modifier.pinchSteps(
    columns: Int,
    min: Int,
    max: Int,
    onStart: () -> Unit,
    onStep: (next: Int, centroid: Offset, size: IntSize, first: Boolean) -> Unit,
    onEnd: (columns: Int) -> Unit,
): Modifier {
    val currentColumns by rememberUpdatedState(columns)
    val begin by rememberUpdatedState(onStart)
    val step by rememberUpdatedState(onStep)
    val end by rememberUpdatedState(onEnd)
    return pointerInput(min, max) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            val start = currentColumns
            var cols = start
            var ratio = 1f
            var pinching = false
            var first = true
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.none { it.pressed }) break
                if (event.changes.count { it.pressed } >= 2) {
                    if (!pinching) {
                        pinching = true
                        begin()
                    }
                    ratio *= event.calculateZoom()
                    val next = when {
                        ratio > STEP && cols > min -> cols - 1
                        ratio < 1f / STEP && cols < max -> cols + 1
                        else -> cols
                    }
                    if (next != cols) {
                        val c = event.calculateCentroid().takeIf { it.isSpecified } ?: Offset(size.width / 2f, size.height / 2f)
                        step(next, c, size, first)
                        first = false
                        cols = next
                        ratio = 1f
                    } else {
                        // 端の列数では、動かしすぎた分をためない（戻す向きにすぐ反応する）
                        ratio = ratio.coerceIn(1f / STEP, STEP)
                    }
                }
                // ピンチが始まったら、指が 1 本に戻っても、離し終わるまで下のスクロールに渡さない
                if (pinching) event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
            if (cols != start) end(cols)
        }
    }
}

/** 1 段変わる指の間隔の比。Nothing のギャラリーから推定した 1.15 では少しの動きで変わりすぎたので、大きめにした */
private const val STEP = 1.3f
