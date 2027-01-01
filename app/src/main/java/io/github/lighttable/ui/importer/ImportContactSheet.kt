package io.github.lighttable.ui.importer

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lighttable.data.db.ImportItemEntity
import io.github.lighttable.data.db.ImportItemStatus
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.media.MediaStoreSource
import io.github.lighttable.exif.FileKind
import io.github.lighttable.image.CachedThumb
import io.github.lighttable.image.ThumbCache
import io.github.lighttable.importer.importShots
import io.github.lighttable.importer.sd.SdFile
import io.github.lighttable.ui.components.ThumbImage
import io.github.lighttable.ui.components.ThumbSource
import io.github.lighttable.ui.components.thumbModel
import io.github.lighttable.ui.components.thumbSource
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import kotlin.math.floor

/** 取り込み中のベタ焼きの 1 マス（写真 1 枚。RAW+JPG の組は 1 マス）。face は絵に使うファイル、done は組の全部がコピーできたか */
data class ImportFrame(val key: Long, val face: ImportItemEntity, val done: Boolean)

/** 取り込むファイルを、写真ごとのマスにする（コピーする順。スキップしたものは入れない） */
internal fun importFrames(items: List<ImportItemEntity>): List<ImportFrame> = importShots(items).map { files ->
    // 組の絵は、インポートの一覧と同じく JPG など（RAW だけなら RAW）
    val face = files.firstOrNull { FileKind.of(it.fileName, it.mimeType) != FileKind.RAW } ?: files.first()
    ImportFrame(files.first().id, face, files.all { it.status == ImportItemStatus.Done })
}

/** ベタ焼きの列の数と、一度に見せる行の数 */
internal data class SheetGrid(val columns: Int, val rows: Int)

/**
 * count 枚を width × height に並べる列の数。6 列から始め、全部が入るまで 1 列ずつ細かくする（1 マスは minCell まで）。
 * それでも入りきらなければ、いちばん細かい列で、入るだけの行を見せる（残りはコピーに合わせて流す。sheetFirstRow）
 */
internal fun sheetGrid(count: Int, width: Float, height: Float, gap: Float, minCell: Float): SheetGrid {
    val finest = floor((width + gap) / (minCell + gap)).toInt().coerceAtLeast(SHEET_COLUMNS)
    var rows = 1
    for (columns in SHEET_COLUMNS..finest) {
        val cell = (width - gap * (columns - 1)) / columns
        rows = floor((height + gap) / (cell + gap)).toInt().coerceAtLeast(1)
        val needed = (count + columns - 1) / columns
        if (needed <= rows) return SheetGrid(columns, needed)
    }
    return SheetGrid(finest, rows)
}

/** いちばん上に見せる行：次にコピーする写真 current の行が中ほどに来るように。端では端にそろえる */
internal fun sheetFirstRow(current: Int, count: Int, grid: SheetGrid): Int {
    val total = (count + grid.columns - 1) / grid.columns
    return (current / grid.columns - grid.rows / 2).coerceIn(0, (total - grid.rows).coerceAtLeast(0))
}

/**
 * 取り込む写真を並べたベタ焼き。はじめは薄く、コピーが済んだ写真から色が入る（2026-12-27 に利用者が決めた。前は進捗バー）。
 * 数は下の文字で読み上げるので、ここは読み上げない。
 * sourceOf は絵。まだ用意がなければ null（マスだけを出す）。follow のあいだは、入りきらない写真をコピーに合わせて流す
 */
@Composable
internal fun ImportContactSheet(frames: List<ImportFrame>, sourceOf: (ImportFrame) -> ThumbSource?, follow: Boolean, maxHeight: Dp, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth().clearAndSetSemantics { }) {
        val gap = LtTheme.dimens.contactSheetGap
        val grid = remember(frames.size, maxWidth, maxHeight) { sheetGrid(frames.size, maxWidth.value, maxHeight.value, gap.value, SHEET_MIN_CELL.value) }
        // 端数で最後の行が欠けないよう、マスと全体の高さは画素で決める
        val density = LocalDensity.current
        val cell = with(density) { (constraints.maxWidth - gap.roundToPx() * (grid.columns - 1)) / grid.columns }
        val height = with(density) { (cell * grid.rows + gap.roundToPx() * (grid.rows - 1)).toDp() }
        val cellHeight = with(density) { cell.toDp() }
        val current = (frames.indexOfLast { it.done } + 1).coerceAtMost(frames.lastIndex)
        val top = sheetFirstRow(current, frames.size, grid) * grid.columns
        val state = rememberLazyGridState(initialFirstVisibleItemIndex = top)
        LaunchedEffect(top) { if (follow) state.animateScrollToItem(top) }
        LazyVerticalGrid(
            GridCells.Fixed(grid.columns),
            Modifier.fillMaxWidth().height(height),
            state,
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap),
            userScrollEnabled = !follow,
        ) {
            items(frames, key = { it.key }) { f -> SheetFrame(sourceOf(f), f.done, Modifier.height(cellHeight)) }
        }
    }
}

@Composable
private fun SheetFrame(source: ThumbSource?, done: Boolean, modifier: Modifier) {
    val shown by animateFloatAsState(if (done) 1f else SHEET_WAITING, tween(LtMotion.ENTER, easing = LtMotion.enterEasing), label = "sheetFrame")
    Box(modifier.fillMaxWidth().clip(LtTheme.shapes.frame).background(LtTheme.colors.surfaceVariant)) {
        if (source != null) ThumbImage(source, Modifier.fillMaxSize().graphicsLayer { alpha = shown })
    }
}

/**
 * インポートの一覧で見て、もう手元に作ってあるサムネイル（マスの key → 絵）。
 * 作っていないものをここで SD から読むと、写真のコピーが遅くなるので、コピーが済んでから copiedThumb で出す
 */
internal fun seenThumbs(context: Context, frames: List<ImportFrame>, files: List<SdFile>): Map<Long, ThumbSource> {
    val byUri = files.associateBy { it.uri.toString() }
    return frames.mapNotNull { f ->
        val file = byUri[f.face.sourceUri] ?: return@mapNotNull null
        val model = thumbModel(file.uri, file.kind, file.lastModified, file.sizeBytes) as? CachedThumb ?: return@mapNotNull null
        if (ThumbCache.fileFor(context, model).exists()) f.key to file.thumbSource() else null
    }.toMap()
}

/** コピーした先の写真のサムネイル。まだなら null。startedAt は取り込みを始めた時刻（同じ id が使い回されても、前の絵を出さないように） */
internal fun copiedThumb(frame: ImportFrame, startedAt: Long): ThumbSource? {
    val id = frame.face.destMediaStoreId?.takeIf { frame.done } ?: return null
    val kind = FileKind.of(frame.face.fileName, frame.face.mimeType)
    val uri = MediaStoreSource.contentUri(if (kind == FileKind.VIDEO) MediaKind.Video else MediaKind.Image, id)
    return ThumbSource.Image(thumbModel(uri, kind, startedAt, frame.face.sizeBytes), 1f)
}

/** ベタ焼きのいちばん粗い列の数、1 マスの下限、コピーを待つ写真の濃さ */
private const val SHEET_COLUMNS = 6
internal val SHEET_MIN_CELL = 34.dp
private const val SHEET_WAITING = 0.16f
