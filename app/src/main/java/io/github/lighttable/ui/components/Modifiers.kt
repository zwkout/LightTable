package io.github.lighttable.ui.components

import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.ripple
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.Dp

/** 高さを決めた Text の文字を、上下の中央に置く */
internal fun Modifier.wrapCenter(): Modifier = wrapContentHeight(Alignment.CenterVertically)

/**
 * 上下に amount ずつ、前後の要素へ食い込ませる（CSS の負の margin と同じ）。
 * タップ領域は 44 のまま、見た目の行間だけを詰めるのに使う。
 */
internal fun Modifier.overlapVertical(amount: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val cut = amount.roundToPx()
    layout(placeable.width, (placeable.height - cut * 2).coerceAtLeast(0)) {
        placeable.place(0, -cut)
    }
}

/**
 * 押せる範囲だけを外へ広げる（見た目の大きさと位置は変えない）。
 * `touchOutset(p).clickable(…).padding(p)` の形で使う。clickable は p の分だけ大きくなるが、並びの中では p を除いた大きさとして置かれる。
 * 隣との隙間やバーの下の余白のように、ボタンの外にある押せない帯をなくすのに使う（2026-11-17）。
 * 広げた分は親の外へはみ出してよいが、clip されたところ（横スクロールの外など）は押せない
 */
internal fun Modifier.touchOutset(extra: PaddingValues): Modifier = if (extra == NoTouchExtra) this else layout { measurable, constraints ->
    val left = extra.calculateLeftPadding(layoutDirection).roundToPx()
    val right = extra.calculateRightPadding(layoutDirection).roundToPx()
    val top = extra.calculateTopPadding().roundToPx()
    val bottom = extra.calculateBottomPadding().roundToPx()
    val placeable = measurable.measure(constraints.offset(left + right, top + bottom))
    layout((placeable.width - left - right).coerceAtLeast(0), (placeable.height - top - bottom).coerceAtLeast(0)) {
        placeable.place(-left, -top)
    }
}

/** 押せる範囲を広げないとき（touchOutset・touchExtra の既定） */
val NoTouchExtra = PaddingValues()

/**
 * 押せる範囲が見た目より広い部品で、押した位置を見た目の中へ寄せてから押下の影に渡す。
 * 波紋は押した位置から広がるので、見た目の外（touchOutset で広げた所）を押すと、波紋が見た目に届くまで何も見えないため（2026-11-17）。
 * 使い方：clickable の直後に `pressFrom(inside)`、影を出す見た目の要素に `pressTo(inside)` を付け、影には `inside.source` を渡す
 */
@Stable
internal class PressInside {
    internal var from: LayoutCoordinates? = null
    internal var to: LayoutCoordinates? = null
    val source = MutableInteractionSource()

    /** 押した位置（押す要素の中）を、見た目の要素の中の位置にして、はみ出した分は端に寄せる */
    internal fun map(position: Offset): Offset {
        val f = from?.takeIf { it.isAttached } ?: return position
        val t = to?.takeIf { it.isAttached } ?: return position
        val p = t.localPositionOf(f, position)
        return Offset(p.x.coerceIn(0f, t.size.width.toFloat()), p.y.coerceIn(0f, t.size.height.toFloat()))
    }
}

@Composable
internal fun rememberPressInside(press: InteractionSource): PressInside {
    val inside = remember { PressInside() }
    LaunchedEffect(press) {
        val sent = HashMap<PressInteraction.Press, PressInteraction.Press>()
        press.interactions.collect { i ->
            when (i) {
                is PressInteraction.Press -> PressInteraction.Press(inside.map(i.pressPosition)).also { sent[i] = it; inside.source.emit(it) }
                is PressInteraction.Release -> sent.remove(i.press)?.let { inside.source.emit(PressInteraction.Release(it)) }
                is PressInteraction.Cancel -> sent.remove(i.press)?.let { inside.source.emit(PressInteraction.Cancel(it)) }
                else -> inside.source.emit(i)
            }
        }
    }
    return inside
}

/** 押す要素（clickable の直後に付ける） */
internal fun Modifier.pressFrom(inside: PressInside): Modifier = onPlaced { inside.from = it }

/** 影を出す見た目の要素 */
internal fun Modifier.pressTo(inside: PressInside): Modifier = onPlaced { inside.to = it }

// ---- 押下の反応（リップル）。MASTER 4.1「押下」（2026-11-14）----
// 押せる範囲（44 以上）・読み上げ・フォーカスは外側の clickable などのまま変えず、色が付く形だけを部品に合わせる。
// - 外すもの：clickable などに interactionSource = null, indication = null を渡す（選ぶと色や下線が動くもの、写真の上）
// - 形を合わせるもの：外側の clickable に MutableInteractionSource を渡して indication = null にし、
//   同じ source を、形を切った内側の要素の pressShape・pressCircle に渡す
// - 写真の後ろに出すもの：PressLayer を中身より先に置く

/**
 * 押下の影を、shape で切ったこの要素の中にだけ出す（ピルの文字ボタン・チップ）。
 * color は影の色（Unspecified なら LocalContentColor。濃い地の上では白を渡す）
 */
internal fun Modifier.pressShape(source: InteractionSource, shape: Shape, color: Color = Color.Unspecified): Modifier =
    clip(shape).indication(source, ripple(color = color))

/**
 * 押下の影を、この要素の中心に直径 diameter の丸で出す（要素より大きくてもよい。並びは変えない）。
 * アイコンボタン・日付の見出しの丸など
 */
internal fun Modifier.pressCircle(source: InteractionSource, diameter: Dp): Modifier =
    indication(source, circleRipple(diameter))

/** 中心から直径 diameter の丸に出る押下の影（押せる範囲の四角いっぱいには出さない） */
internal fun circleRipple(diameter: Dp) = ripple(bounded = false, radius = diameter / 2)

/**
 * 押下の影を、中身の後ろ（行の地の層）に出す。Box の最初の子に置く。
 * 写真など不透明なものは影の上に描かれるので、影は写真のまわりと文字の後ろにだけ見える（ライブラリの行など）
 */
@Composable
internal fun BoxScope.PressLayer(source: InteractionSource) {
    Spacer(Modifier.matchParentSize().indication(source, ripple()))
}
