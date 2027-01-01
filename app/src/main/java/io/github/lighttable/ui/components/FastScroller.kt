package io.github.lighttable.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.animatedFloat
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * 大きな一覧の早送り（写真アプリの決まった操作）。グリッドの右端に、スクロールしているあいだだけつまみが出る。
 * つまみをつかんで上下に動かすと、一覧の位置へ飛ぶ。動かしているあいだは、つまみの横にその位置の日付を出す。
 * 受けるのはつまみの上から始めたドラッグだけ。右端の帯のほかの場所は、下の写真に操作を通す。
 * 一覧が短い（画面 4 つぶんより少ない）ときは出さない。止まって 1.2 秒で薄くなって消える。
 *
 * @param labelAt グリッドの位置（項目の番号）の日付。見出しから決める
 */
@Composable
fun BoxScope.FastScroller(grid: LazyGridState, labelAt: (Int) -> String?, modifier: Modifier = Modifier) {
    var dragging by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    // グリッドが入れ替わる（ピンチで列数を変える）ので、grid ごとに作り直す
    val long by remember(grid) {
        derivedStateOf {
            val info = grid.layoutInfo
            info.visibleItemsInfo.isNotEmpty() && info.totalItemsCount > info.visibleItemsInfo.size * MIN_SCREENS
        }
    }
    // スクロールが始まったら出し、止まって少ししたら消す
    LaunchedEffect(grid.isScrollInProgress, dragging, long) {
        if (!long) {
            shown = false
        } else if (grid.isScrollInProgress || dragging) {
            shown = true
        } else {
            delay(HIDE_AFTER)
            shown = false
        }
    }
    val fraction by remember(grid) {
        derivedStateOf {
            val info = grid.layoutInfo
            scrollerFraction(grid.firstVisibleItemIndex, info.totalItemsCount, info.visibleItemsInfo.size)
        }
    }
    // 下の余白（ナビゲーションバー・操作バーの裏）。つまみはその上までしか動かさない
    val bottomInset by remember(grid) { derivedStateOf { grid.layoutInfo.afterContentPadding.toFloat() } }
    // ステータスバーの高さ。ヘッダーが避けて一覧がその裏まで上がったときは、重なった分だけつまみを下げる
    val statusTop = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    // 帯の上端の、窓の中の位置（px）
    var windowTop by remember { mutableFloatStateOf(Float.MAX_VALUE) }

    AnimatedVisibility(
        shown,
        modifier.align(Alignment.TopEnd).fillMaxHeight(),
        enter = fadeIn(tween(LtMotion.QUICK)),
        exit = fadeOut(tween(LtMotion.STANDARD)),
    ) {
        BoxWithConstraints(Modifier.fillMaxHeight().width(TRACK_WIDTH + BUBBLE_ROOM).onGloballyPositioned { windowTop = it.positionInWindow().y }) {
            val density = LocalDensity.current
            val thumbPx = with(density) { THUMB_HEIGHT.toPx() }
            val track = ScrollerTrack(top = (statusTop - windowTop).coerceAtLeast(0f), bottom = constraints.maxHeight - bottomInset, thumb = thumbPx)
            val y = track.thumbTop(fraction)
            val currentY by rememberUpdatedState(y)
            val currentTrack by rememberUpdatedState(track)
            // つかめるのは、つまみの上（幅 44dp、高さはつまみと同じ）から始めたドラッグだけ。
            // 右端の帯のほかの場所は何も受けないので、下の写真のタップやスクロールはそのまま通る
            Box(
                Modifier
                    .offset { IntOffset(0, y.roundToInt()) }
                    .align(Alignment.TopEnd)
                    .size(TRACK_WIDTH, THUMB_HEIGHT)
                    .pointerInput(grid) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            // つかんだ位置（つまみの中）。つまみは指のこの位置に付いてくる
                            val grab = down.position.y
                            val first = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                                ?: return@awaitEachGesture
                            // つまみは指に付いて動くので、指の位置はつまみからの位置ではなく、帯の上からの位置で測る
                            // （動く部品の中の移動量で測ると、つまみが動いたぶんだけ指より遅れる）
                            val follow: (PointerInputChange) -> Unit = { change ->
                                val f = currentTrack.fractionAt(currentY + change.position.y - grab)
                                val info = grid.layoutInfo
                                val to = scrollerIndex(f, info.totalItemsCount, info.visibleItemsInfo.size)
                                // 日付の行に当たったときも、留まっているときと同じ高さに日付を出す（足さないと、動かすあいだ日付が PinnedDayTuck だけ上下に揺れる）
                                grid.requestScrollToItem(to, if (to == 0) 0 else PinnedDayTuck.roundToPx())
                            }
                            dragging = true
                            try {
                                follow(first)
                                verticalDrag(first.id) { change ->
                                    change.consume()
                                    follow(change)
                                }
                            } finally {
                                dragging = false
                            }
                        }
                    },
            ) {
                // つまみ（見た目は細い線）。つかむと濃くなる
                val ink = animatedFloat(if (dragging) 1f else 0.55f, LtMotion.QUICK, "scrollerThumb")
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = THUMB_END)
                        .size(THUMB_WIDTH, THUMB_HEIGHT)
                        .clip(LtTheme.shapes.pill)
                        .background(LtTheme.colors.ink.copy(alpha = ink)),
                )
            }
            // 動かしているあいだは、つまみの横に日付
            if (dragging) {
                labelAt(grid.firstVisibleItemIndex)?.let { label ->
                    Text(
                        label,
                        Modifier
                            .offset { IntOffset(0, (y + thumbPx / 2).roundToInt() - with(density) { BUBBLE_HALF_HEIGHT.roundToPx() }) }
                            .align(Alignment.TopEnd)
                            .padding(end = TRACK_WIDTH)
                            .clip(LtTheme.shapes.pill)
                            .background(LtTheme.colors.ink)
                            .padding(horizontal = BUBBLE_PADDING_H, vertical = BUBBLE_PADDING_V),
                        style = LtTheme.typography.meta,
                        color = LtTheme.colors.background,
                    )
                }
            }
        }
    }
}

/** 一覧の位置（先頭に見えている項目）を、つまみの位置の割合（0〜1）にする */
internal fun scrollerFraction(first: Int, total: Int, visible: Int): Float =
    if (total <= visible) 0f else (first.toFloat() / (total - visible)).coerceIn(0f, 1f)

/** つまみの位置の割合（0〜1）から、飛ぶ先の項目の番号。scrollerFraction の逆 */
internal fun scrollerIndex(fraction: Float, total: Int, visible: Int): Int =
    (fraction.coerceIn(0f, 1f) * (total - visible).coerceAtLeast(0)).roundToInt()

/**
 * つまみの動く範囲（帯の中の位置、px）。上下の余白（ステータスバー、ナビゲーションバー・操作バーの裏）を除いた
 * top〜bottom の中を動く（I-3）
 *
 * @param thumb つまみの高さ
 */
internal class ScrollerTrack(private val top: Float, bottom: Float, thumb: Float) {
    private val room = (bottom - top - thumb).coerceAtLeast(0f)

    /** 割合 fraction のときの、つまみの上端 */
    fun thumbTop(fraction: Float): Float = top + room * fraction.coerceIn(0f, 1f)

    /** つまみの上端が thumbTop のときの割合。thumbTop の逆 */
    fun fractionAt(thumbTop: Float): Float = if (room <= 0f) 0f else ((thumbTop - top) / room).coerceIn(0f, 1f)
}

private val TRACK_WIDTH = 44.dp
private val BUBBLE_ROOM = 160.dp
private val THUMB_WIDTH = 4.dp
private val THUMB_HEIGHT = 48.dp
private const val MIN_SCREENS = 4
private const val HIDE_AFTER = 1200L


/** つまみの線の、右端からの空き */
private val THUMB_END = 6.dp

/** 日付の吹き出しの左右・上下の余白と、高さのおよそ半分（つまみの中心にそろえる） */
private val BUBBLE_PADDING_H = 12.dp
private val BUBBLE_PADDING_V = 6.dp
private val BUBBLE_HALF_HEIGHT = 16.dp
