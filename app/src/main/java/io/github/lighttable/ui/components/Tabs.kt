package io.github.lighttable.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.lighttable.ui.theme.LightTableTheme
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.animatedColor
import io.github.lighttable.ui.theme.animatedFloat

/**
 * 文字だけのタブ（ライブラリ）。選択中は 700 と下線 2dp（Ink）、未選択は 500 と InkMuted。
 * 押したときの影は出さない（選ぶと文字の色と下線が動くので、反応はそれで伝わる。MASTER 4.1）。フォーカスは枠で示す。
 */
@Composable
fun LtTabRow(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 横にスワイプして移るとき、今のページの位置（0.0〜。ページの途中なら小数）。
     * 渡すと、下線が指に合わせてタブの間を動く（SPEC 4.1）。渡さなければ、選んだタブの下線が中央から伸び縮みする
     */
    position: (() -> Float)? = null,
    /** タブを真ん中に置く（大画面のライブラリ。SPEC 4.10） */
    centered: Boolean = false,
) {
    val colors = LtTheme.colors
    // 各タブの位置と幅（下線を動かすため）
    val placed = remember(tabs.size) { mutableStateListOf(*Array(tabs.size) { 0f to 0f }) }
    Row(
        modifier.fillMaxWidth().padding(start = if (centered) TAB_ROW_START_CENTERED else TAB_ROW_START, top = TAB_ROW_TOP, end = TAB_ROW_END),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (centered) Arrangement.Center else Arrangement.Start,
    ) {
        Row(
            Modifier.selectableGroup().drawBehind {
                if (position == null) return@drawBehind
                val p = position().coerceIn(0f, (tabs.size - 1).toFloat())
                val i = p.toInt().coerceAtMost(tabs.size - 1)
                val f = p - i
                val (ax, aw) = placed[i]
                val (bx, bw) = placed[(i + 1).coerceAtMost(tabs.size - 1)]
                val h = TAB_LINE.toPx()
                drawRect(colors.ink, Offset(ax + (bx - ax) * f, size.height - h), Size(aw + (bw - aw) * f, h))
            },
            horizontalArrangement = Arrangement.spacedBy(TabGap),
        ) {
            tabs.forEachIndexed { i, label ->
                val selected = i == selectedIndex
                // 下線は中央から伸び縮みし、文字の色もなめらかに変わる
                val line = animatedFloat(if (selected) 1f else 0f, label = "tabLine")
                val fg = animatedColor(if (selected) colors.ink else colors.inkMuted, "tabFg")
                Box(
                    Modifier
                        .height(LtTheme.dimens.touchTarget)
                        // 押せる範囲は、隣のタブとの間（8）を半分ずつ分け合う。下線と文字の位置は変わらない（2026-11-17）
                        .touchOutset(TabTouch)
                        .selectable(selected = selected, interactionSource = null, indication = textFocusRing(), role = Role.Tab, onClick = { onSelect(i) })
                        .padding(TabTouch)
                        .onPlaced { placed[i] = it.positionInParent().x to it.size.width.toFloat() }
                        .drawBehind {
                            if (position == null && line > 0f) {
                                val h = TAB_LINE.toPx()
                                val lw = size.width * line
                                drawRect(colors.ink, Offset((size.width - lw) / 2, size.height - h), Size(lw, h))
                            }
                        }
                        .padding(horizontal = TAB_PADDING_H),
                    contentAlignment = Alignment.Center,
                ) {
                    // タブの幅は、太字で測った幅に固定する（選ぶと太くなって幅が変わり、隣のタブや下線が跳ばないように。I-23）。
                    // 見えない太字の文字で幅を取り、その上に今の文字を中央に置く
                    Text(label, Modifier.alpha(0f).clearAndSetSemantics {}, style = LtTheme.typography.tabSelected)
                    Text(
                        label,
                        style = if (selected) LtTheme.typography.tabSelected else LtTheme.typography.tabUnselected,
                        color = fg,
                    )
                }
            }
        }
    }
}

@Preview(widthDp = 412)
@Composable
private fun TabsPreview() = LightTableTheme {
    LtTabRow(listOf("アルバム", "タグ", "カメラ"), selectedIndex = 0, onSelect = {}, modifier = Modifier.background(LtTheme.colors.background))
}

/** タブどうしの間と、その間を両隣で分け合う押せる範囲 */
private val TabGap = 8.dp
private val TabTouch = PaddingValues(horizontal = TabGap / 2)


/** タブの行の左（真ん中に置くとき・左に寄せるとき）・上・右の余白 */
private val TAB_ROW_START_CENTERED = 8.dp
private val TAB_ROW_START = 12.dp
private val TAB_ROW_TOP = 8.dp
private val TAB_ROW_END = 8.dp

/** 選んだタブの下線の太さと、文字の左右の余白 */
private val TAB_LINE = 2.dp
private val TAB_PADDING_H = 8.dp
