package io.github.lighttable.ui.components

import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.indication
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.lighttable.ui.theme.LightTableTheme
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.animatedColor

/**
 * ピル型のセグメント（設定の選ぶ行）。地は SurfaceVariant、高さ 44、選択中は Ink の地に白文字。幅いっぱいに等分する。
 * 文字を大きくして 1 行に入りきらないときは、切らずに縦に並べる（MASTER 3.4）。
 * 押したときの影は出さない（選ぶと地の色が動くので、反応はそれで伝わる。MASTER 4.1）。
 * touchExtra は、押せる範囲だけを上下へ広げる分（見た目は変えない。前後の行との間に押せない帯を作らないため。MASTER 4.3）。
 * 縦に並べた形では、上は最初の項目、下は最後の項目だけを広げる。
 * track は地の色。面（surface）の上に置くときは、面に紛れないように白（background）を渡す
 */
@Composable
fun LtPillSegment(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    touchExtra: PaddingValues = NoTouchExtra,
    track: Color = LtTheme.colors.surfaceVariant,
) {
    val measurer = rememberTextMeasurer()
    val style = LtTheme.typography.label
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val slot = with(density) { (constraints.maxWidth / options.size.coerceAtLeast(1)).toDp() } - SegmentPadding * 2
        val fits = options.all { label -> with(density) { measurer.measure(label, style, maxLines = 1).size.width.toDp() } <= slot }
        if (fits) SegmentRow(options, selectedIndex, onSelect, touchExtra, track)
        else SegmentColumn(options, selectedIndex, onSelect, touchExtra, track)
    }
}

private val SegmentPadding = 16.dp

/** 選んだ地の上下の余白（文字を大きくして折り返したとき） */
private val SegmentPaddingV = 4.dp

/** フォーカスの枠の、項目の端からの位置（内側へ 3） */
private val SegmentRingOutset = (-3).dp

@Composable
private fun SegmentRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    touchExtra: PaddingValues,
    track: Color,
) {
    val extra = verticalOnly(touchExtra)
    // 地は clip せずに形で塗る（clip すると、外へ広げた押せる範囲も切られる）
    Row(
        Modifier
            .fillMaxWidth()
            .height(LtTheme.dimens.segment)
            .background(track, LtTheme.shapes.pill)
            .selectableGroup(),
    ) {
        options.forEachIndexed { i, label ->
            SegmentOption(label, i == selectedIndex, { onSelect(i) }, Modifier.weight(1f).height(LtTheme.dimens.segment), maxLines = 1, extra, track)
        }
    }
}

/** 縦に並べた形。地は角丸 16 の面、選んだものはピル */
@Composable
private fun SegmentColumn(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, touchExtra: PaddingValues, track: Color) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(track, LtTheme.shapes.card)
            .selectableGroup(),
    ) {
        options.forEachIndexed { i, label ->
            val extra = PaddingValues(
                top = if (i == 0) touchExtra.calculateTopPadding() else 0.dp,
                bottom = if (i == options.lastIndex) touchExtra.calculateBottomPadding() else 0.dp,
            )
            SegmentOption(label, i == selectedIndex, { onSelect(i) }, Modifier.fillMaxWidth().heightIn(min = LtTheme.dimens.segment), maxLines = Int.MAX_VALUE, extra, track)
        }
    }
}

/** 上下だけを取り出す（左右に広げると、隣の項目と重なる） */
private fun verticalOnly(p: PaddingValues): PaddingValues =
    if (p == NoTouchExtra) NoTouchExtra else PaddingValues(top = p.calculateTopPadding(), bottom = p.calculateBottomPadding())

@Composable
private fun SegmentOption(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier, maxLines: Int, touchExtra: PaddingValues, track: Color) {
    val colors = LtTheme.colors
    val focus = remember { MutableInteractionSource() }
    // フォーカスの枠は、隣と接しているので内側に出す。選んだ項目は Ink の地なので白
    val ring = FocusRing(LtTheme.shapes.pill, if (selected) colors.background else colors.ink, LtTheme.dimens.focusRing, outset = SegmentRingOutset)
    Text(
        label,
        modifier
            .touchOutset(touchExtra)
            .selectable(selected = selected, interactionSource = focus, indication = null, role = Role.Tab, onClick = onClick)
            .padding(touchExtra)
            .indication(focus, ring)
            .background(animatedColor(if (selected) colors.ink else track, "segmentBg"), LtTheme.shapes.pill)
            .padding(horizontal = SegmentPadding, vertical = SegmentPaddingV)
            .wrapCenter(),
        style = LtTheme.typography.label,
        color = animatedColor(if (selected) colors.background else colors.ink, "segmentFg"),
        textAlign = TextAlign.Center,
        maxLines = maxLines,
    )
}

@Preview
@Composable
private fun SegmentPreview() = LightTableTheme {
    Column(Modifier.background(LtTheme.colors.background).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LtPillSegment(listOf("グリッド", "ギャラリー"), selectedIndex = 0, onSelect = {})
        LtPillSegment(listOf("白帯", "プリント", "フチなし"), selectedIndex = 0, onSelect = {})
    }
}
