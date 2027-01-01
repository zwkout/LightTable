package io.github.lighttable.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.ui.format.photoCount
import io.github.lighttable.ui.preview.SampleData
import io.github.lighttable.ui.theme.LightTableTheme
import io.github.lighttable.ui.theme.LtTheme

/**
 * サムネイル列付きのリスト行（ライブラリの 3 タブ共通）。上に区切り線、余白 14/20/16。
 * 1 行目は名前（明朝）と枚数、下に新しい写真。meta があれば、あいだにアイコン＋等幅のメタ情報（フォルダを選ぶ画面のパスなど）。
 * 写真はどの行も同じ高さで、端を少し切り取って行の幅いっぱいに並べる（2026-12-29 に利用者が決めた）。
 * 写真が 1 枚もなければ、サムネイルの列を出さない（写真のないタグが、空いた行で並ばないように）。
 * 押したときの影は写真の後ろに出す（PressLayer）。
 */
@Composable
fun ThumbStripRow(
    title: String,
    count: String,
    thumbs: List<ThumbSource>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    meta: String = "",
    @DrawableRes metaIcon: Int? = null,
    onLongClick: (() -> Unit)? = null,
    /** 1 行目の右端（枚数の右）に置くもの。フォルダ登録のチェックなど */
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = LtTheme.colors
    val dimens = LtTheme.dimens
    // 押したときの影は、行の地の層（写真の後ろ）に出す。サムネイルは不透明なので、影は写真のまわりと文字の後ろにだけ見え、
    // 写真は暗くならない（MASTER 4.1。2026-11-14）
    val press = remember { MutableInteractionSource() }
    // 長押しはその他の操作のメニュー（読み上げで、長押しで何が起きるかを伝える）
    val longClickLabel = if (onLongClick != null) stringResource(R.string.cd_more) else null
    Box(modifier.fillMaxWidth().combinedClickable(press, indication = null, onLongClickLabel = longClickLabel, onLongClick = onLongClick, onClick = onClick)) {
        PressLayer(press)
        HorizontalDivider(thickness = dimens.hairline, color = colors.divider)
        Column(Modifier.fillMaxWidth().padding(start = dimens.listGutter, top = dimens.hairline + ROW_TOP, end = dimens.listGutter, bottom = ROW_BOTTOM)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(TITLE_GAP)) {
                Text(
                    title, Modifier.weight(1f).alignByBaseline(),
                    style = LtTheme.typography.rowTitle, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (trailing == null) {
                    Text(count, Modifier.alignByBaseline(), style = LtTheme.typography.meta, color = colors.inkMuted)
                } else {
                    // 右端のもの（丸いチェック）は、すぐ左の枚数の文字の縦の中心にそろえる。
                    // 名前の行の中央にそろえると、名前より小さい枚数の文字から 2 ほど上に浮くため（2026-11-17 に利用者が決めた）
                    Row(
                        Modifier.alignByBaseline(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(TITLE_GAP),
                    ) {
                        Text(count, style = LtTheme.typography.meta, color = colors.inkMuted)
                        Box(Modifier.centerWithoutHeight()) { trailing() }
                    }
                }
            }
            if (meta.isNotBlank()) {
                Row(
                    Modifier.padding(top = META_TOP),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(META_ICON_GAP),
                ) {
                    if (metaIcon != null) Icon(painterResource(metaIcon), null, Modifier.size(META_ICON), tint = colors.inkMuted)
                    Text(meta, style = LtTheme.typography.meta, color = colors.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (thumbs.isNotEmpty()) PhotoStrip(thumbs, Modifier.padding(top = STRIP_TOP))
        }
    }
}

/** 写真の列。どの行も同じ高さで、行の幅いっぱいに並べる（枚数は stripFit） */
@Composable
private fun PhotoStrip(thumbs: List<ThumbSource>, modifier: Modifier = Modifier) {
    val dimens = LtTheme.dimens
    val height = dimens.thumbStripHeight
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val aspects = remember(thumbs) { thumbs.map { stripAspect(it.aspect) } }
        val fit = remember(aspects, maxWidth) { stripFit(aspects, maxWidth.value, dimens.thumbStripGap.value, height.value) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(dimens.thumbStripGap)) {
            repeat(fit.count) { i ->
                // 幅いっぱいにするときは比率で分ける。どの写真も同じ割合だけ切れ、端数も右端に残らない
                val cell = if (fit.fills) Modifier.weight(aspects[i]) else Modifier.width(height * aspects[i])
                ThumbImage(thumbs[i], cell.height(height).clip(LtTheme.shapes.thumb))
            }
        }
    }
}

/** 写真の列に並べる枚数。fills は行の幅いっぱいに広げる（縮める）か。false なら比率のまま左から並べる */
internal data class StripFit(val count: Int, val fills: Boolean)

/**
 * 写真（aspects は幅 / 高さ）を先頭から何枚並べるか。高さは height に固定し、行の幅いっぱいにしたときに
 * 切り取る割合がいちばん小さい枚数を選ぶ（スマホの幅 372 なら、横長 3:2 は 2 枚、縦長 2:3 は 5 枚）。
 * 写真を全部並べても幅に届かず、広げると大きく切れるとき（1 枚だけのアルバムなど）は、切り取らずに左から並べる
 */
internal fun stripFit(aspects: List<Float>, width: Float, gap: Float, height: Float): StripFit {
    var sum = 0f
    var best = 0
    var bestStretch = 1f
    var bestKept = -1f
    aspects.forEachIndexed { i, a ->
        sum += a
        // 比率のままの幅に対して、何倍に広げる（縮める）と行の幅になるか。残る割合は、広げても縮めても 1 より小さい
        val stretch = (width - gap * i) / (height * sum)
        val kept = minOf(stretch, 1f / stretch)
        if (kept > bestKept) {
            best = i + 1
            bestStretch = stretch
            bestKept = kept
        }
    }
    return StripFit(best, fills = best < aspects.size || bestStretch <= STRIP_MAX_STRETCH)
}

/** 並べるときの比率。極端に細長い写真（パノラマなど）で列がつぶれないように、限りを決める（はみ出す分だけ切り取る） */
internal fun stripAspect(aspect: Float): Float = if (aspect.isFinite()) aspect.coerceIn(STRIP_MIN_ASPECT, STRIP_MAX_ASPECT) else 1.5f

/**
 * 高さ 0 として並べ、中身はその位置を中心に上下へはみ出して描く（Row の CenterVertically なら、行の中央が中身の中心になる）。
 * 丸いチェックが枚数の文字より高くても、行の高さを変えないため
 */
private fun Modifier.centerWithoutHeight(): Modifier = layout { measurable, constraints ->
    val p = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    layout(p.width, 0) { p.place(0, -p.height / 2) }
}

/** 行の上・下の余白、名前と枚数（とチェック）の間、2 行目の上の空きとアイコン、サムネイル列の上の空き */
private val ROW_TOP = 14.dp
private val ROW_BOTTOM = 16.dp
private val TITLE_GAP = 12.dp
private val META_TOP = 2.dp
private val META_ICON = 13.dp
private val META_ICON_GAP = 6.dp
private val STRIP_TOP = 10.dp

/** 並べるときの比率の限り（縦長・横長） */
private const val STRIP_MIN_ASPECT = 0.4f
private const val STRIP_MAX_ASPECT = 3f

/** 写真が足りないとき、行の幅いっぱいまで広げてよい限り。これを超えるなら左から並べる */
private const val STRIP_MAX_STRETCH = 1.2f

/** サムネイル列のために読む枚数。スマホに出るのは 2〜6 枚で、残りは行の広い窓（タブレットの上下の分割など）のため */
const val STRIP_SIZE = 12

@Preview(widthDp = 412)
@Composable
private fun ThumbStripRowPreview() = LightTableTheme {
    Column(Modifier.background(LtTheme.colors.background)) {
        SampleData.folders.take(2).forEach { f ->
            ThumbStripRow(f.name, photoCount(f.count), f.thumbs, onClick = {})
        }
        ThumbStripRow("京都", photoCount(142), SampleData.folders[2].thumbs, onClick = {})
        ThumbStripRow("散歩", photoCount(0), emptyList(), onClick = {})
        ThumbStripRow("家族", photoCount(1), SampleData.folders[0].thumbs.take(1), onClick = {})
        ThumbStripRow("Film Scans", photoCount(72), SampleData.folders[3].thumbs, onClick = {}, meta = "Pictures/Film Scans", metaIcon = R.drawable.ic_folder_meta)
    }
}
