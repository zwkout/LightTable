package io.github.lighttable.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.floor
import kotlin.math.roundToInt

/*
 * 下から出るシートの一覧が、半分まで開いたときの下の端で、いつも行の途中で見切れるようにする（2027-01-01 に利用者が決めた。MASTER 3.7）。
 * 開いたときのシートは画面の半分までで（Material 3 の標準）、端がちょうど行の切れ目に来ると、一覧がそこで終わって見える。
 * 一覧が端より下へ続くときだけ、行の高さを少し変えて、端に来る行が、名前の下の段（パス）の途中で切れるようにそろえる。
 * 真ん中で切ると、角の丸い画面では名前が端に付いて見えた（同じ日に利用者の指摘で直した）。
 * 詰められる行は詰め（見える行が増える。同じ日に利用者の指摘で直した。前は広げていて、間が空きすぎた）、詰めすぎになるときだけ広げる。
 */

/** シートの、半分まで開いたときに見える高さ（visible）と、一覧の上にある部分の高さ（[peekHead] が測る） */
@Stable
class SheetPeek internal constructor(private val visible: Int) {
    internal var head by mutableIntStateOf(0)

    /** 半分まで開いたときに、一覧が見える高さ（px） */
    internal val list: Int get() = visible - head
}

@Composable
fun rememberSheetPeek(): SheetPeek {
    val density = LocalDensity.current
    // ボタン式のナビゲーションバーは中身を隠すので、その上で切れて見えるようにする（ジェスチャー式では 0）
    val visible = LocalWindowInfo.current.containerSize.height / 2 - with(density) { LtSheetHandleHeight.roundToPx() } - WindowInsets.tappableElement.getBottom(density)
    return remember(visible) { SheetPeek(visible) }
}

/** 一覧の上にある部分（題名、セグメントなど）に付ける。一覧より先に置くこと（高さを、同じコマで行に伝えるため） */
fun Modifier.peekHead(peek: SheetPeek): Modifier = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    peek.head = p.height
    layout(p.width, p.height) { p.place(0, 0) }
}

/**
 * 一覧の行に付ける。rows は一覧の行の数。tight は、行を [TIGHT_ROW] まで詰めてよいか（上下に余白を持たない行だけ。
 * 文字を大きくしているときは、2 段の文字が入る高さまで）
 */
fun Modifier.peekRow(peek: SheetPeek, rows: Int, tight: Boolean = false): Modifier = layout { measurable, constraints ->
    val natural = measurable.minIntrinsicHeight(constraints.maxWidth)
    // sp は大きいほど伸びが小さい（Android 14 の文字の拡大）ので、行の高さをまとめて sp で書かず、2 段の文字の大きさから出す
    val text = (TIGHT_NAME.toPx() + TIGHT_PATH.toPx()) * LINE_HEIGHT
    val least = if (tight) maxOf(TIGHT_ROW.toPx(), text).roundToInt().coerceAtMost(natural) else natural
    val height = peekRowHeight(peek.list, natural, rows, least, CUT_BELOW_CENTER.roundToPx())
    val p = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
    layout(p.width, p.height) { p.place(0, 0) }
}

/**
 * 行の高さ（px）。available に rows 行が収まるなら natural のまま。収まらなければ、available の端が、
 * 行の真ん中から cut だけ下に来る高さにする。
 * least 以上で詰められれば詰め、詰めすぎになるなら広げる
 */
internal fun peekRowHeight(available: Int, natural: Int, rows: Int, least: Int, cut: Int): Int {
    if (natural <= 0 || natural * rows <= available) return natural
    val room = available - cut
    val whole = floor(room.toFloat() / natural - 0.5f)
    // 1 行も収まらない（横向きのスマホなど）ときは、そろえない
    if (whole < 1f) return natural
    val tight = (room / (whole + 1.5f)).roundToInt()
    // 詰めて最後の行まで見えるなら、見切れる行がなくなるので詰めない
    if (tight >= least && whole + 1 < rows) return tight
    return if (whole < rows) (room / (whole + 0.5f)).roundToInt() else natural
}

/** 行の真ん中から切れる所まで。行は名前とパスの 2 段なので、名前は全部見え、パスの文字が途中で切れる */
private val CUT_BELOW_CENTER = 10.sp

/** 詰めるときの行の高さの下限（押せる範囲 44 より大きく）と、行の 2 段（名前とパス）の文字の大きさ */
private val TIGHT_ROW = 48.dp
private val TIGHT_NAME = 16.sp
private val TIGHT_PATH = 12.sp

/** 文字の大きさに対する、1 行の高さ（書体の高さに少し足した値） */
private const val LINE_HEIGHT = 1.5f
