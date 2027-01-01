package io.github.lighttable.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import java.time.LocalDate
import kotlin.math.roundToInt

/*
 * スクロールしても、見ている日の見出しを一覧の上に留める（写真一覧のグリッド・インポート・タグの写真選び。2026-12-29 に利用者が決めた。SPEC 4.8）。
 * 留めるのは LazyGridScope.stickyHeader。次の日の見出しが来ると、押し上げられて入れ替わる。
 * 見出しの上の空きは、留まっているあいだは広すぎるので、[PinnedDayTuck] だけ一覧の上の端に隠す。
 * そのために一覧を上へ同じだけ伸ばし（[pinnedDayRoom]）、contentPadding の上にも同じだけ足す。
 * こうすると、項目の位置（LazyGridItemInfo.offset）は、伸ばす前の一覧の座標のままになる
 */

/** 留まった見出しの上の空きのうち、一覧の上の端に隠す高さ。contentPadding の上に、必ず同じだけ足す */
val PinnedDayTuck = 10.dp

/** 次の日に押し上げられている見出しの、文字と線の濃さ（[dayPush] が決める） */
@Stable
internal class DayPush {
    var alpha by mutableFloatStateOf(1f)
}

/**
 * 次の日に押し上げられていくときの、見出しの動きと濃さ。
 * - 見出しの高さには線の下の空き（LineBottom）が入っているので、そのまま押し上げると、線と次の日の間に、前の日の写真の下の端が細く見える。
 *   はじめの LineBottom 分は動かさず、線が写真の下の端に重なってから動かす
 * - 文字と線は、一覧の上の端で切れる前に薄くして消す（[PUSH_FADE]）
 * （2026-12-29 に、スムーズに見えないという利用者の指摘で直した）
 */
internal fun Modifier.dayPush(push: DayPush): Modifier = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    layout(p.width, p.height) {
        // 位置を読むと、一覧が見出しを動かすたびに、同じコマでここが呼ばれる
        val pushed = -(coordinates?.positionInParent()?.y ?: 0f)
        push.alpha = pushedDayAlpha(pushed, PUSH_FADE.toPx())
        p.place(0, pushedDayHold(pushed, SectionHeaderDefaults.LineBottom.toPx()).roundToInt())
    }
}

/** 上の端から pushed 出た見出しを、下へ戻す量 */
internal fun pushedDayHold(pushed: Float, lineBottom: Float): Float = pushed.coerceIn(0f, lineBottom)

/** 上の端から pushed 出た見出しの、文字と線の濃さ */
internal fun pushedDayAlpha(pushed: Float, fade: Float): Float = 1f - (pushed / fade).coerceIn(0f, 1f)

/** 押し上げられはじめてから、文字と線が消えるまでの距離 */
private val PUSH_FADE = 24.dp

/** 日付の見出しの key。撮影日の分からないまとまり（見出しは出さない）は null */
fun dayKey(date: LocalDate?): String = DAY_KEY + date

/** グリッドを、上へ [PinnedDayTuck] だけ伸ばして、その分を切る。dragSelect より後ろに付ける（なぞる位置を、項目の位置と同じ座標にするため） */
fun Modifier.pinnedDayRoom(): Modifier = clipToBounds().layout { measurable, constraints ->
    val tuck = PinnedDayTuck.roundToPx()
    val p = measurable.measure(constraints.offset(vertical = tuck))
    layout(p.width, p.height - tuck) { p.place(0, -tuck) }
}

/** [pinnedDayRoom] を付けたグリッドの contentPadding。上に [PinnedDayTuck]、下に bottom を足す */
@Composable
fun PaddingValues.withPinnedDay(bottom: Dp = 0.dp): PaddingValues {
    val dir = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(dir),
        top = calculateTopPadding() + PinnedDayTuck,
        end = calculateEndPadding(dir),
        bottom = calculateBottomPadding() + bottom,
    )
}

/** 上の端に留まっている（または、ちょうど上の端を通っている）見出し。なければ null */
fun List<LazyGridItemInfo>.pinnedDay(): LazyGridItemInfo? =
    firstOrNull { (it.key as? String)?.startsWith(DAY_KEY) == true && it.offset.y <= 0 }

/** 留まっている見出しの下の端（px）。ここより上の写真は、見出しの裏に隠れている。留まっていなければ 0 */
fun List<LazyGridItemInfo>.pinnedDayBottom(): Int = pinnedDay()?.let { it.offset.y + it.size.height }?.coerceAtLeast(0) ?: 0

/** 留まっている見出しの、見えている線の下の端（px）。押し上げの始めは [dayPush] が線を止めておくので、その分を足す。留まっていなければ 0 */
fun List<LazyGridItemInfo>.pinnedDayLine(tuck: Float, lineBottom: Float): Float =
    pinnedDay()?.let { pinnedDayLine(it.offset.y, it.size.height, tuck, lineBottom) } ?: 0f

/** 上の端が y、高さが height の見出しの、見えている線の下の端 */
internal fun pinnedDayLine(y: Int, height: Int, tuck: Float, lineBottom: Float): Float =
    (y + height - lineBottom + pushedDayHold(-tuck - y, lineBottom)).coerceAtLeast(0f)

private const val DAY_KEY = "h-"
