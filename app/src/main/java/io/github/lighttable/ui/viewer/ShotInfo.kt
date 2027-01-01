package io.github.lighttable.ui.viewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.exif.ExifFormat
import io.github.lighttable.ui.theme.LtTheme
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 撮影情報の色：日付と値、補助（時刻・機種とレンズ・欠けた項目）、マスを区切る線 */
@Immutable
internal data class ShotInfoColors(val ink: Color, val muted: Color, val line: Color) {
    companion object {
        /** 白地（ビューア） */
        @Composable
        fun onLight() = LtTheme.colors.run { ShotInfoColors(ink, inkMuted, outline) }

        /** 黒地（インポートの全画面表示） */
        @Composable
        fun onDark() = LtTheme.colors.run { ShotInfoColors(onViewer, onViewerMuted, viewerOutline) }
    }
}

/**
 * 撮影日と時刻、撮影情報の 4 マス、機種とレンズ。ビューアとインポートの全画面表示で同じ形にする（2026-12-31 に利用者が決めた）。
 * 行の間を [SHOT_INFO_LINE_GAP] にした Column の中に置く。続けてファイルの行を置く。
 * exifShown を false にすると、4 マスと機種は場所だけ取って見せない（ファイルから読み終えるまで）
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShotInfoLines(at: LocalDateTime?, slots: List<ExifFormat.Slot>, camera: String, colors: ShotInfoColors, exifShown: Boolean = true, cameraMaxLines: Int = Int.MAX_VALUE) {
    val locale = LocalConfiguration.current.locales[0]
    val exif = if (exifShown) Modifier else Modifier.alpha(0f).clearAndSetSemantics { }
    if (at != null) {
        // 入りきらないとき（文字を大きくしたときの右の列など）は、時刻を下の行に折る
        FlowRow(
            // 撮影情報がなければ、すぐ下の小さい行との間を少し空ける
            Modifier.padding(bottom = if (slots.isEmpty()) DATE_BOTTOM else 0.dp).semantics(mergeDescendants = true) { },
            horizontalArrangement = Arrangement.spacedBy(DATE_TO_TIME),
        ) {
            Text(
                DateTimeFormatter.ofPattern(stringResource(R.string.date_pattern_viewer_date), locale).format(at),
                Modifier.alignByBaseline(), style = LtTheme.typography.viewerDate, color = colors.ink,
            )
            Text(
                DateTimeFormatter.ofPattern(stringResource(R.string.date_pattern_viewer_time), locale).format(at),
                Modifier.alignByBaseline(), style = LtTheme.typography.viewerTime, color = colors.muted,
            )
        }
    }
    if (slots.isNotEmpty()) ExposureRow(slots, colors, Modifier.padding(top = if (at != null) EXPOSURE_VERTICAL else 0.dp, bottom = EXPOSURE_VERTICAL).then(exif))
    if (camera.isNotEmpty()) Text(camera, exif, style = LtTheme.typography.meta, color = colors.muted, maxLines = cameraMaxLines, overflow = TextOverflow.Ellipsis)
}

/**
 * 撮影情報の並び。縦の細い線で、同じ幅の 4 マスに区切る。欠けた項目も場所を残すので、写真をめくっても位置が動かない。
 * 1 マスに入りきらない文字があるとき（文字を大きくしたときなど）は、2 マスずつ 2 段にする。写真ごとに段の数が変わると、めくったときに位置が動くので、
 * よくある長さの値（[EXPOSURE_USUAL]）が入るかで決め、それより長い値のときだけ、その値で決める
 */
@Composable
private fun ExposureRow(slots: List<ExifFormat.Slot>, colors: ShotInfoColors, modifier: Modifier = Modifier) {
    val style = LtTheme.typography.exposure
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth().semantics(mergeDescendants = true) { }) {
        val widest = remember(slots, style, measurer) { (slots.map { it.text } + EXPOSURE_USUAL).maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width } }
        val room = with(LocalDensity.current) { (maxWidth / slots.size - EXPOSURE_CELL_SIDE * 2).toPx() }
        Column(verticalArrangement = Arrangement.spacedBy(EXPOSURE_ROW_GAP)) {
            slots.chunked(if (widest <= room) slots.size else slots.size / 2).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEachIndexed { i, slot ->
                        Text(
                            slot.text,
                            Modifier.weight(1f)
                                .drawBehind {
                                    if (i == 0) return@drawBehind
                                    val x = if (layoutDirection == LayoutDirection.Rtl) size.width else 0f
                                    drawLine(colors.line, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                                }
                                .padding(horizontal = EXPOSURE_CELL_SIDE, vertical = EXPOSURE_CELL_VERTICAL)
                                // 欠けた項目の印は、読み上げない
                                .then(if (slot.known) Modifier else Modifier.clearAndSetSemantics { }),
                            style = if (slot.known) style else style.copy(fontWeight = FontWeight.Normal),
                            color = if (slot.known) colors.ink else colors.muted,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** 撮影情報の行の間 */
internal val SHOT_INFO_LINE_GAP = 2.dp

/** 撮影日と時刻の間、撮影情報がないときの日付の下の空き */
private val DATE_TO_TIME = 10.dp
private val DATE_BOTTOM = 6.dp

/** 撮影情報の 4 マスの上下の空き（行の間 SHOT_INFO_LINE_GAP に足して 12）、マスの中の左右と上下の空き（縦の線は、マスの高さいっぱい）、2 段のときの段の間 */
private val EXPOSURE_VERTICAL = 10.dp
private val EXPOSURE_CELL_SIDE = 2.dp
private val EXPOSURE_CELL_VERTICAL = 5.dp
private val EXPOSURE_ROW_GAP = 6.dp

/** 撮影情報の段の数を決めるのに使う、よくある長さの値（等幅なので、「1/8000」や「f/2.8」はこれより短い） */
private const val EXPOSURE_USUAL = "ISO6400"
