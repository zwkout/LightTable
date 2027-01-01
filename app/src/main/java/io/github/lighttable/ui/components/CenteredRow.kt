package io.github.lighttable.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import kotlin.math.roundToInt

/**
 * 左・中央・右を 1 行に並べる（選択中のヘッダー：「すべて選択」・枚数・×）。中央は行の真ん中に置く。
 * 左と右を先に測って切らずに置き、中央は残りの幅に収める（入りきらないときは、中央の文字が「…」で縮む）。
 * 文字を大きくして左右に押され、真ん中に置けないときは、空いている範囲に寄せる。
 * ふだんの大きさでは、左右を同じ重みの箱にして中央をはさむ並べ方と同じ位置になる。
 * start・center・end には、それぞれ部品を 1 つだけ置く
 */
@Composable
fun CenteredRow(
    modifier: Modifier = Modifier,
    start: @Composable () -> Unit,
    end: @Composable () -> Unit,
    center: @Composable () -> Unit,
) {
    Layout(contents = listOf(start, center, end), modifier = modifier) { (starts, centers, ends), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val full = constraints.maxWidth
        val s = starts.firstOrNull()?.measure(loose)
        val sw = s?.width ?: 0
        val e = ends.firstOrNull()?.measure(loose.copy(maxWidth = (full - sw).coerceAtLeast(0)))
        val ew = e?.width ?: 0
        val c = centers.firstOrNull()?.measure(loose.copy(maxWidth = (full - sw - ew).coerceAtLeast(0)))
        val height = maxOf(s?.height ?: 0, c?.height ?: 0, e?.height ?: 0).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(full, height) {
            s?.placeRelative(0, middle(height, s.height))
            e?.placeRelative(full - ew, middle(height, e.height))
            if (c != null) {
                // 横は切り捨て（Row が同じ重みの箱 2 つに余りを分けるときと同じ位置になる）
                val x = ((full - c.width) / 2).coerceIn(sw, maxOf(sw, full - ew - c.width))
                c.placeRelative(x, middle(height, c.height))
            }
        }
    }
}

/** 縦の真ん中の位置。端数の丸め方を Row（Alignment.CenterVertically）と同じにする（1 px もずらさないため） */
private fun middle(space: Int, size: Int): Int = ((space - size) / 2f).roundToInt()
