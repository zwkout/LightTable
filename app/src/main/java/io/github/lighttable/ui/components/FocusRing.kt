package io.github.lighttable.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Indication
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lighttable.ui.theme.LtTheme
import kotlinx.coroutines.launch

/**
 * キーボードなどのフォーカスが来ているあいだだけ出す枠（MASTER 4.1。2026-12-29 に利用者が決めた）。
 * 押したときの影を出さない部品（indication = null だった所）に渡す。指で触れているだけでは出ない。
 * 配置は変えず、押したときも何も描かない。
 *
 * [outset] は、付けた要素の端から枠の外側までの距離（正で外へ、負で内へ）。
 * [edge] を渡すと、枠のすぐ外側にその色の線を足す（写真の上。暗い写真でも明るい写真でも見えるように）
 */
internal data class FocusRing(
    val shape: Shape,
    val color: Color,
    val width: Dp,
    val outset: Dp = 0.dp,
    val edge: Color = Color.Unspecified,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = FocusRingNode(this, interactionSource)
}

private class FocusRingNode(private val ring: FocusRing, private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private var focused = false

    override fun onAttach() {
        coroutineScope.launch {
            var count = 0
            source.interactions.collect { i ->
                when (i) {
                    is FocusInteraction.Focus -> count++
                    is FocusInteraction.Unfocus -> count--
                }
                val now = count > 0
                if (now != focused) {
                    focused = now
                    invalidateDraw()
                }
            }
        }
    }

    override fun onDetach() {
        focused = false
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (!focused) return
        val w = ring.width.toPx()
        val out = ring.outset.toPx()
        if (ring.edge == Color.Unspecified) {
            line(ring.color, out, w)
        } else {
            line(ring.edge, out, w)
            line(ring.color, out - w, w)
        }
    }

    /** 外側の端が、要素の端から out だけ外に来る、太さ w の線 */
    private fun ContentDrawScope.line(color: Color, out: Float, w: Float) {
        val o = out - w / 2
        val s = Size(size.width + o * 2, size.height + o * 2)
        if (s.minDimension <= 0f) return
        translate(-o, -o) { drawOutline(ring.shape.createOutline(s, layoutDirection, this), color, style = Stroke(w)) }
    }
}

/** 文字だけの部品（タブ、ビューアの版の札）の枠。押せる範囲の少し内側に、角の丸い四角で出す */
@Composable
internal fun textFocusRing(): Indication = FocusRing(TextRingShape, LtTheme.colors.ink, LtTheme.dimens.focusRing, outset = TEXT_RING_OUTSET)

/** ピルの形の部品（チップ）の枠。ピルのまわりに、間を空けて出す（選んだ Ink の地でも見えるように） */
@Composable
internal fun pillFocusRing(): Indication = FocusRing(LtTheme.shapes.pill, LtTheme.colors.ink, LtTheme.dimens.focusRing, outset = LtTheme.dimens.focusRing * 2)

/**
 * 写真の上の枠。写真の端の内側に、地の色の線と Ink の線を重ねて出す。
 * inset は写真の端からの空き（フィルムストリップの、表示中の枠の内側に出すとき）
 */
@Composable
internal fun photoFocusRing(inset: Dp = 0.dp): Indication =
    FocusRing(RectangleShape, LtTheme.colors.ink, LtTheme.dimens.focusRing, outset = -inset, edge = LtTheme.colors.background)

/**
 * 横に流れるチップの行を包む。キーボードで移ったチップを見えるところへ流すとき、チップのまわりに出る枠（[pillFocusRing]）の分だけ
 * 余分に流す（そのままだとチップの端までで止まり、枠の端が行の端で切れるため）
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RingScrollRoom(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val spec = remember(density) {
        val room = with(density) { RING_SCROLL_ROOM.toPx() }
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                ringScrollDistance(offset, size, containerSize, room)
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/** offset〜offset+size を、両側に room を空けて containerSize の中へ入れるための移動量。入りきらなければ先頭をそろえる */
internal fun ringScrollDistance(offset: Float, size: Float, containerSize: Float, room: Float): Float {
    val start = offset - room
    val end = offset + size + room
    return when {
        start >= 0f && end <= containerSize -> 0f
        start < 0f || end - start > containerSize -> start
        else -> end - containerSize
    }
}

/** 枠の外側までの 4 に、少し空きを足した幅 */
private val RING_SCROLL_ROOM = 8.dp

private val TextRingShape = RoundedCornerShape(7.dp)
private val TEXT_RING_OUTSET = (-3).dp
