package io.github.lighttable.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.VerticalDivider
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.ui.theme.LightTableTheme
import io.github.lighttable.ui.theme.LtTheme
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding

/**
 * 下部の操作バー：上に区切り線、余白 12/16/20、行の間 12。ナビゲーションバーの分は下に足す。
 * 大画面では、中身を幅 actionBarMaxWidth（560）の中に寄せる。線と地は全幅のまま（SPEC 4.10）
 */
@Composable
fun BottomActionBar(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val window = LtTheme.window
    Column(modifier.fillMaxWidth().background(LtTheme.colors.background)) {
        HorizontalDivider(thickness = LtTheme.dimens.hairline, color = LtTheme.colors.divider)
        Column(
            Modifier
                .then(if (window.isLarge) Modifier.align(Alignment.CenterHorizontally).widthIn(max = window.actionBarMaxWidth).fillMaxWidth() else Modifier)
                .navigationBarsPadding()
                .padding(start = BAR_PADDING_START, top = BAR_PADDING_TOP, end = BAR_PADDING_END, bottom = BAR_PADDING_BOTTOM),
            verticalArrangement = Arrangement.spacedBy(BAR_ROW_GAP),
            content = content,
        )
    }
}

/**
 * チップを 1 行に並べる（インポートでは「[フォルダ 取り込み先] [ピン 位置を付ける] [京都 ×] [+ タグ]」）。
 * 取り込み先と位置は、前は高さ 52 の欄を 1 段ずつ使っていた。写真の見える範囲を広げるため、チップにして 1 行にまとめた（2026-11-13）。
 * デザインにあった左の小見出し「タグ」は出さない（CLAUDE.md の方針）。
 * 中のチップはタップ領域 44 で見た目 32 なので、デザインどおり上下 6 ずつ前後の行に寄せる。横にあふれたらスクロールする。
 * チップの左右にはタップ領域の透明な余白（2）があるので、並びをその分だけ外へ出し、最初のピルの左端を入れ物の左端
 * （ほかの行の文字の左端）にそろえる。スクロールしきったときも、最後のピルの右端が入れ物の右端にそろう（2026-11-14）
 * ピルの間（6）は、両隣のチップの押せる範囲で半分ずつ分け合う（間に押せない隙間を作らない。2026-11-17）
 * 見える範囲は、入れ物の左右の余白（edges。既定は下部の操作バーの余白 16/16）まで広げて画面の端まで流し、
 * その分の空きはスクロールの中に置く（端より内側でまっすぐ切れないように。I-6 の試し）
 */
@Composable
fun ChipRow(modifier: Modifier = Modifier, edges: PaddingValues = BottomActionBarDefaults.ChipRowEdges, content: @Composable () -> Unit) {
    val inset = CHIP_TOUCH_INSET + CHIP_ROW_GAP / 2
    val dir = LocalLayoutDirection.current
    val start = edges.calculateStartPadding(dir)
    val end = edges.calculateEndPadding(dir)
    // 横スクロールは見える範囲の外を切るので、見える範囲そのものを入れ物の余白の分だけ左右に広げる。
    // 並びの中に「余白 − inset」を置き、最初のピルの左端を入れ物の左端（ほかの行の文字の左端）にそろえる
    RingScrollRoom {
        Row(modifier.fillMaxWidth().overlapVertical(CHIP_OVERLAP).touchOutset(PaddingValues(start = start, end = end)).horizontalScroll(rememberScrollState())) {
            Row(Modifier.padding(start = (start - inset).coerceAtLeast(0.dp), end = (end - inset).coerceAtLeast(0.dp)), verticalAlignment = Alignment.CenterVertically) {
                // 横に流れるので、名前の幅は切らない（文字を大きくしたとき。P2-7）
                CompositionLocalProvider(LocalChipTouchInset provides inset, LocalChipLabelMax provides Dp.Unspecified) { content() }
            }
        }
    }
}

/**
 * チップを入るだけ並べて折り返す（ChipRow の折り返す形。大画面の横長の窓で、右の列に置くとき。SPEC 4.10）。
 * 左右の端と、ピルの間の押せる範囲の分け方は ChipRow と同じ。行と行は押せる範囲（44）で接し、ピルの間は 12 になる
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val inset = CHIP_TOUCH_INSET + CHIP_ROW_GAP / 2
    FlowRow(modifier.fillMaxWidth().overlapVertical(CHIP_OVERLAP).touchOutset(PaddingValues(horizontal = inset))) {
        CompositionLocalProvider(LocalChipTouchInset provides inset) { content() }
    }
}

/**
 * 右の列（大画面の横長の窓で、写真を左に置き、操作をまとめる所。SPEC 4.10）。左に区切り線、余白は下部の操作バーと同じ。
 * ナビゲーションバーの分は下に足す
 */
@Composable
fun SidePanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Row(modifier.background(LtTheme.colors.background)) {
        VerticalDivider(thickness = LtTheme.dimens.hairline, color = LtTheme.colors.divider)
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .navigationBarsPadding()
                .padding(start = BAR_PADDING_START, top = BAR_PADDING_TOP, end = BAR_PADDING_END, bottom = BAR_PADDING_BOTTOM),
            verticalArrangement = Arrangement.spacedBy(BAR_ROW_GAP),
            content = content,
        )
    }
}

/**
 * 下部の操作バーの下の段：左に選んだ枚数などの summary、右に主ボタン button（どちらも要素は 1 つ）。
 * 文字を大きくしていて、短い言い方の枚数 shortCount もボタンの左に入らないときは、上下に重ねてどちらも幅いっぱいにする
 */
@Composable
internal fun SummaryAndButton(shortCount: String, gap: Dp, summary: @Composable () -> Unit, button: @Composable () -> Unit) {
    val measurer = rememberTextMeasurer()
    val style = LtTheme.typography.emphasis
    val density = LocalDensity.current
    val need = remember(shortCount, style, density, measurer) { measurer.measure(shortCount, style, softWrap = false, maxLines = 1).size.width }
    Layout({ summary(); button() }, Modifier.fillMaxWidth()) { (left, right), constraints ->
        val width = constraints.maxWidth
        val space = gap.roundToPx()
        val free = width - right.maxIntrinsicWidth(Constraints.Infinity) - space
        if (free >= need) {
            val b = right.measure(Constraints(maxWidth = width))
            val s = left.measure(Constraints.fixedWidth(free))
            val height = maxOf(b.height, s.height)
            layout(width, height) {
                s.placeRelative(0, (height - s.height) / 2)
                b.placeRelative(width - b.width, (height - b.height) / 2)
            }
        } else {
            val s = left.measure(Constraints.fixedWidth(width))
            val b = right.measure(Constraints.fixedWidth(width))
            val top = s.height + BAR_ROW_GAP.roundToPx()
            layout(width, top + b.height) {
                s.placeRelative(0, 0)
                b.placeRelative(0, top)
            }
        }
    }
}

/** タグのチップ（LtTagChip・LtAddTagChip など）の、タップ領域の左右の透明な余白 */
internal val CHIP_TOUCH_INSET = 2.dp

/** ChipRow のピルどうしの間 */
private val CHIP_ROW_GAP = 6.dp

/** チップの押せる範囲の、ピルの左右の余白。ChipRow の中では、ピルの間を埋めるように広げる */
internal val LocalChipTouchInset = staticCompositionLocalOf { CHIP_TOUCH_INSET }

/**
 * 下部の操作バーの下の段に置く主ボタンの、押せる範囲の広げ方。バーの右と下の余白まで押せるようにする（見た目は変わらない）。
 * 幅いっぱいのボタンは左右の余白も（2026-11-17）
 */
object BottomActionBarDefaults {
    /** ChipRow が流れ込む、下部の操作バーの左右の余白 */
    val ChipRowEdges = PaddingValues(start = BAR_PADDING_START, end = BAR_PADDING_END)

    val EndButtonTouch = PaddingValues(end = BAR_PADDING_END, bottom = BAR_PADDING_BOTTOM)
    val FullWidthButtonTouch = PaddingValues(start = BAR_PADDING_START, end = BAR_PADDING_END, bottom = BAR_PADDING_BOTTOM)

    /**
     * 上の一覧が行（左の余白 listGutter）のとき、バーの左の文字（「n 件を選択中」など）の前に足す空き。
     * 文字の左端を、行の名前の左端にそろえる（2026-11-17 に利用者が決めた）
     */
    val ListTextInset: Dp
        @Composable get() = LtTheme.dimens.listGutter - BAR_PADDING_START
}

private val BAR_PADDING_START = 16.dp
private val BAR_PADDING_END = 16.dp
private val BAR_PADDING_BOTTOM = 20.dp

private val BAR_PADDING_TOP = 12.dp

/** 操作バーの行と行の間 */
private val BAR_ROW_GAP = 12.dp

/** チップのタップ領域（44）と見た目（32）の差の半分。この分だけ前後の行に寄せる */
private val CHIP_OVERLAP = 6.dp

@Preview(widthDp = 412)
@Composable
private fun BottomActionBarPreview() = LightTableTheme {
    BottomActionBar {
        ChipRow {
            LtFieldChip(R.drawable.ic_folder, "Camera", onClick = {})
            LtFieldChip(R.drawable.ic_pin, stringResource(R.string.geo_add), onClick = {})
            LtRemovableTagChip("京都", onRemove = {})
            LtAddTagChip(stringResource(R.string.import_tag_add), onClick = {})
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("16 枚を選択", style = LtTheme.typography.emphasis, color = LtTheme.colors.ink)
                Text("約 544 MB · DNG+JPG", style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted)
            }
            LtPrimaryButton(stringResource(R.string.import_button), {}, icon = R.drawable.ic_download)
        }
    }
}
