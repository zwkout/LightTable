package io.github.lighttable.ui.viewer

import io.github.lighttable.ui.components.photoFocusRing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.ui.components.ThumbImage
import io.github.lighttable.ui.components.thumbSource
import io.github.lighttable.ui.format.rememberPhotoLabel
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.animatedFloat

/*
 * ビューアのフィルムストリップ（SPEC 4.10 の D）。前後の写真を正方形に切り取って小さく並べ、今の写真に ink の枠を付ける。
 * 押すとその写真へめくり、めくると一緒に流れて、今の写真が並びの中ほどに来る。並びはビューアのめくりと同じ。
 * サムネイルは写真一覧と同じもの（ThumbCache の 512px と同じ記憶キャッシュのキー）を使う。
 */

/** 縦長の窓：操作バーの上に 1 列で、横に流れる */
@Composable
fun FilmstripRow(photos: List<PhotoEntity>, current: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val d = LtTheme.dimens
    val gutter = d.listGutter
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // 見える枚数。今の写真がその中ほどに来るように、左端の写真を決める
        val visible = ((maxWidth - gutter * 2 + d.filmstripGap) / (d.filmstripThumb + d.filmstripGap)).toInt().coerceAtLeast(1)
        val first = (current - visible / 2).coerceIn(0, (photos.size - visible).coerceAtLeast(0))
        val state = rememberLazyListState(initialFirstVisibleItemIndex = first)
        LaunchedEffect(first) {
            if (state.firstVisibleItemIndex != first || state.firstVisibleItemScrollOffset != 0) state.animateScrollToItem(first)
        }
        val label = stringResource(R.string.cd_filmstrip)
        val photoLabel = rememberPhotoLabel()
        LazyRow(
            Modifier.fillMaxWidth().semantics { contentDescription = label }.selectableGroup(),
            state = state,
            contentPadding = PaddingValues(horizontal = gutter),
            horizontalArrangement = Arrangement.spacedBy(d.filmstripGap),
        ) {
            items(photos.size, key = { photos[it].id }) { i ->
                FilmstripThumb(photos[i], photoLabel(photos[i]), i == current, { onSelect(i) }, Modifier.size(d.filmstripThumb))
            }
        }
    }
}

/**
 * 横長の大画面：右の列の空いた所に 3 列で。入るだけの行数（行の途中で切らない）にし、1 行も入らなければ出さない
 */
@Composable
fun FilmstripGrid(photos: List<PhotoEntity>, current: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val d = LtTheme.dimens
    BoxWithConstraints(modifier) {
        // 撮影情報と同じ左右の余白（左 20・右 16）。下は操作バーの線との間を空ける
        val start = d.listGutter
        val end = d.cardGutter
        val cell = (maxWidth - start - end - d.filmstripGap * (COLUMNS - 1)) / COLUMNS
        val rows = ((maxHeight - BOTTOM_SPACE + d.filmstripGap) / (cell + d.filmstripGap)).toInt()
        if (rows < 1 || cell <= 0.dp) return@BoxWithConstraints
        val totalRows = (photos.size + COLUMNS - 1) / COLUMNS
        val firstRow = (current / COLUMNS - rows / 2).coerceIn(0, (totalRows - rows).coerceAtLeast(0))
        val state = rememberLazyGridState(initialFirstVisibleItemIndex = firstRow * COLUMNS)
        LaunchedEffect(firstRow) {
            val first = firstRow * COLUMNS
            if (state.firstVisibleItemIndex != first || state.firstVisibleItemScrollOffset != 0) state.animateScrollToItem(first)
        }
        val label = stringResource(R.string.cd_filmstrip)
        val photoLabel = rememberPhotoLabel()
        LazyVerticalGrid(
            GridCells.Fixed(COLUMNS),
            Modifier.fillMaxWidth().height(rowsHeight(cell, rows, d.filmstripGap)).semantics { contentDescription = label }.selectableGroup(),
            state = state,
            contentPadding = PaddingValues(start = start, end = end),
            verticalArrangement = Arrangement.spacedBy(d.filmstripGap),
            horizontalArrangement = Arrangement.spacedBy(d.filmstripGap),
        ) {
            items(photos.size, key = { photos[it].id }) { i ->
                FilmstripThumb(photos[i], photoLabel(photos[i]), i == current, { onSelect(i) }, Modifier.aspectRatio(1f))
            }
        }
    }
}

private fun rowsHeight(cell: Dp, rows: Int, gap: Dp): Dp = cell * rows + gap * (rows - 1)

/**
 * 1 枚。押したときの影は出さない（写真の上。枠が移るので反応は伝わる。MASTER 4.1）。
 * フォーカスの枠は、今の写真の枠の内側に出す（今の写真かどうかも見えるように）。
 * 読み上げは撮影日時とファイル名（label。MASTER 8。H-11）と、今の写真か
 */
@Composable
private fun FilmstripThumb(p: PhotoEntity, label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val ink = LtTheme.colors.ink
    val paper = LtTheme.colors.background
    val frameWidth = LtTheme.dimens.filmstripFrame
    val frame = animatedFloat(if (selected) 1f else 0f, label = "filmstripFrame")
    ThumbImage(
        p.thumbSource(),
        modifier
            .clip(LtTheme.shapes.thumb)
            .selectable(selected, interactionSource = null, indication = photoFocusRing(inset = frameWidth), role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = label }
            .drawWithContent {
                drawContent()
                if (frame > 0f) {
                    // ink の枠の内側に地の色の細い線を挟む（暗い写真の上でも枠が見えるように）
                    val w = frameWidth.toPx()
                    drawRoundRect(
                        paper,
                        topLeft = Offset(w * 1.5f, w * 1.5f),
                        size = Size(size.width - w * 3, size.height - w * 3),
                        style = Stroke(w),
                        alpha = frame,
                    )
                    drawRoundRect(
                        ink,
                        topLeft = Offset(w / 2, w / 2),
                        size = Size(size.width - w, size.height - w),
                        cornerRadius = CornerRadius(THUMB_RADIUS.toPx()),
                        style = Stroke(w),
                        alpha = frame,
                    )
                }
            },
    )
}

private const val COLUMNS = 3

/** 右の列で、写真の並びの下に空ける分（操作バーの線に付かないように） */
private val BOTTOM_SPACE = 12.dp

/** 枠の角の丸み（サムネイルの角丸 3 の内側を通る線） */
private val THUMB_RADIUS = 2.dp
