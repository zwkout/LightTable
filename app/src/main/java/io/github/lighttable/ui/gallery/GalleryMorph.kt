package io.github.lighttable.ui.gallery

import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import io.github.lighttable.exif.ExifFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.max
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.ui.gallery.GalleryLayout.Block
import io.github.lighttable.ui.theme.LtDimens
import io.github.lighttable.ui.theme.LtTheme

// 選び始めたとき・やめたときに、ふだんの並べ方（5 つの型とキャプション）と、選択中の並べ方（どの写真も同じ 3:2 の枠）の
// あいだを、写真ごとに位置と大きさを補って動かす（SPEC 4.4。2026-11-19）。前は 1 コマで入れ替えていたので、
// 押した写真は同じ位置に残っても、まわりの写真が一度に大きさを変え、なめらかに見えなかった。
// 段（項目）は両方の並べ方で同じものを使い、段の長さも補う。キャプションは同じ動きで薄くして消す。

/** 段の中の写真の位置と大きさ（段の左上から） */
@Immutable
internal data class PhotoBox(val x: Dp, val y: Dp, val w: Dp, val h: Dp)

private fun lerp(a: PhotoBox, b: PhotoBox, t: Float) = PhotoBox(lerp(a.x, b.x, t), lerp(a.y, b.y, t), lerp(a.w, b.w, t), lerp(a.h, b.h, t))

/**
 * 1 つの段の、ふだんと選択中の写真の位置。[uniformMain] は選択中の段の長さ（縦は高さ、横は幅）。
 * ふだんの段の長さはキャプションの高さで決まるので、測ってから出す（MorphBlock）
 */
internal class BlockGeometry(val normal: List<PhotoBox>, val uniform: List<PhotoBox>, val uniformMain: Dp)

/** 縦の画面（[width] は段の幅＝画面の幅）または横の画面（[s]）の、段の写真の位置 */
internal fun blockGeometry(block: Block, aspects: List<Float>, s: Spread?, width: Dp, d: LtDimens): BlockGeometry =
    if (s == null) portraitGeometry(block, aspects, width, d) else spreadGeometry(block, aspects, s, d)

private fun portraitGeometry(block: Block, aspects: List<Float>, width: Dp, d: LtDimens): BlockGeometry {
    val g = d.galleryGutter
    val normal = when (block) {
        is Block.FullWidth -> {
            val w = width - g * 2
            listOf(PhotoBox(g, 0.dp, w, w / aspects[0].safe()))
        }
        is Block.PortraitLeft -> {
            val w = width * PORTRAIT_FRACTION
            listOf(PhotoBox(g, 0.dp, w, w / aspects[0].safe()))
        }
        is Block.Pair -> {
            val bw = (width - g * 2 - d.galleryPairGap) / 2
            val bh = bw / PAIR_ASPECT
            aspects.mapIndexed { i, a ->
                val (fw, fh) = fitPhoto(a, bh, bw)
                PhotoBox(g + (bw + d.galleryPairGap) * i + (bw - fw) / 2, (bh - fh) / 2, fw, fh)
            }
        }
        is Block.FullBleed -> listOf(PhotoBox(0.dp, 0.dp, width, width / aspects[0].safe()))
        is Block.SmallRight -> {
            val box = width * SMALL_FRACTION
            val a = aspects[0].safe()
            val (w, h) = if (a >= 1f) box to box / a else box * a to box
            listOf(PhotoBox(width - g - w, 0.dp, w, h))
        }
    }
    val cw = width - g * 2
    val ch = cw / UNIFORM_ASPECT
    val uniform = aspects.mapIndexed { i, a ->
        val (fw, fh) = fitPhoto(a, ch, cw)
        PhotoBox(g + (cw - fw) / 2, (ch + d.galleryPairGap) * i + (ch - fh) / 2, fw, fh)
    }
    // ふだんの並べ方では、写真の上に時刻の場所を空ける（選択中は時刻を出さないので空けない）
    return BlockGeometry(normal.map { it.copy(y = it.y + TIME_SPACE) }, uniform, (ch + d.galleryPairGap) * aspects.size)
}

private fun spreadGeometry(block: Block, aspects: List<Float>, s: Spread, d: LtDimens): BlockGeometry {
    val normal = when (block) {
        is Block.FullWidth, is Block.PortraitLeft -> {
            val (w, h) = fitPhoto(aspects[0], s.photo, s.maxPhotoWidth)
            listOf(PhotoBox(0.dp, s.top, w, h))
        }
        is Block.Pair -> {
            val bw = s.photo * PAIR_ASPECT
            aspects.mapIndexed { i, a ->
                val (fw, fh) = fitPhoto(a, s.photo, bw)
                PhotoBox((bw + d.galleryPairGap) * i + (bw - fw) / 2, s.top + (s.photo - fh) / 2, fw, fh)
            }
        }
        is Block.FullBleed -> {
            val room = s.height - s.inset
            val (w, h) = fitPhoto(aspects[0], room, s.maxPhotoWidth - SIDE_CAPTION)
            listOf(PhotoBox(0.dp, s.inset + (room - h) / 2, w, h))
        }
        is Block.SmallRight -> {
            val (w, h) = fitPhoto(aspects[0], s.photo * SMALL_OF_PHOTO, s.photo * SMALL_OF_PHOTO)
            listOf(PhotoBox(0.dp, s.top + s.photo - h, w, h))
        }
    }
    val ch = s.photo + d.galleryCaptionGap + CAPTION_LINES
    val cw = ch * UNIFORM_ASPECT
    val uniform = aspects.mapIndexed { i, a ->
        val (fw, fh) = fitPhoto(a, ch, cw)
        PhotoBox((cw + d.galleryPairGap) * i + (cw - fw) / 2, s.top + (ch - fh) / 2, fw, fh)
    }
    return BlockGeometry(normal, uniform, (cw + d.galleryPairGap) * aspects.size)
}

private fun Float.safe() = takeIf { it > 0f } ?: 1f

/**
 * 縦の画面で、写真の上に空けておく時刻の場所（明朝 14 の 1 行と、写真との間）。
 * 横の画面は、写真の上の余白（SPREAD_TOP）に置くので空けない
 */
internal val TIME_SPACE = 24.dp

/** 時刻の下端と写真の上端の間 */
private val TIME_GAP = 6.dp

/** [t] のときの i 枚目の写真の、段の始まりからの位置（縦は上端、横は左端） */
internal fun BlockGeometry.photoMain(i: Int, t: Float, horizontal: Boolean): Dp {
    val b = lerp(normal[i], uniform[i], t)
    return if (horizontal) b.x else b.y
}

/**
 * 写真の段。[morph] が 0 ならふだんの並べ方（型とキャプション）、1 なら選択中の並べ方（同じ大きさの枠、キャプションなし）。
 * そのあいだは、写真ごとに位置と大きさを補い、キャプションは薄くする。morph は配置の中で読むので、動くあいだは組み立て直さない
 */
@Composable
internal fun MorphBlock(
    block: Block,
    photos: List<PhotoEntity>,
    caption: (PhotoEntity) -> List<ExifFormat.Part>,
    time: (PhotoEntity) -> String?,
    pick: PhotoPick,
    reveal: Reveal,
    morph: () -> Float,
    /** 横の画面の寸法（縦の画面は null）。morph とともに毎コマ変わるので、配置の中で読む（G-8） */
    spread: (() -> Spread)?,
) {
    val d = LtTheme.dimens
    val aspects = photos.map { it.aspect }
    val side = spread != null && (block is Block.FullBleed || block is Block.SmallRight)
    // キャプションの組（2 枚並びは撮影情報を出さないので、なし。ほかは 1 つ）
    val captions = if (block is Block.Pair) emptyList() else listOf(0)
    // 写真の左上の時刻（撮影日時のある写真だけ）。横の全面の写真は上に場所がないので、横のキャプションに入れる
    val sideTime = spread != null && block is Block.FullBleed
    val timed = if (sideTime) emptyList() else photos.indices.filter { time(photos[it]) != null }
    // 選択中は、薄くして消したキャプションと時刻を読み上げからも外す（G-12）
    val hidden = if (pick.selection != null) Modifier.clearAndSetSemantics {} else Modifier
    Layout(
        contents = listOf(
            { photos.forEachIndexed { i, p -> Photo(p, Modifier, pick, reveal, i) } },
            {
                captions.forEach { i ->
                    Box(Modifier.graphicsLayer { alpha = 1f - morph() }.then(hidden)) {
                        val info = caption(photos[i])
                        when {
                            side -> SideCaption(info, if (sideTime) time(photos[i]) else null, reveal, Modifier)
                            spread == null && block is Block.SmallRight -> EndCaption(info, reveal)
                            else -> Caption(info, reveal, i)
                        }
                    }
                }
            },
            {
                timed.forEach { i ->
                    Box(Modifier.graphicsLayer { alpha = 1f - morph() }.then(hidden)) { TimeLabel(time(photos[i]).orEmpty(), reveal, i) }
                }
            },
        ),
    ) { (photoMs, captionMs, timeMs), constraints ->
        val t = morph().coerceIn(0f, 1f)
        val s = spread?.invoke()
        // 横では段の幅に上限がない（LazyRow）。幅を使うのは縦の画面だけ
        val width = if (s == null) constraints.maxWidth.toDp() else 0.dp
        val geo = blockGeometry(block, aspects, s, width, d)
        val gap = if (block is Block.Pair) d.galleryGapAfterPair else d.galleryGap
        val cg = d.galleryCaptionGap
        // キャプションの幅と、ふだんの位置（写真が動いた分だけ、いっしょに動かす）。2 枚並びにはキャプションがない（captions）
        val capWidth: Dp = when {
            side -> SIDE_CAPTION
            s == null && block is Block.FullBleed -> width - d.galleryGutter * 2
            s == null && block is Block.SmallRight -> width - d.galleryGutter * 2
            else -> geo.normal[0].w
        }
        val capPlaceables = captionMs.map { m ->
            val w = capWidth.roundToPx()
            // 縦の小さめの型は、右に寄せて中身の幅だけ（ほかは決めた幅いっぱい）
            if (s == null && block is Block.SmallRight) m.measure(Constraints(maxWidth = w)) else m.measure(Constraints.fixedWidth(w))
        }
        val capH = capPlaceables.maxOfOrNull { it.height }?.toDp() ?: 0.dp
        // Caption は上の間（galleryCaptionGap）を自分で持つ。縦の小さめの型の EndCaption と、横の SideCaption は持たない
        val ownGap = if (s == null && block is Block.SmallRight) cg else 0.dp
        val normalMain: Dp
        val capPos: (Int) -> Pair<Dp, Dp>
        if (s == null) {
            val photoBottom = TIME_SPACE + if (block is Block.Pair) {
                (width - d.galleryGutter * 2 - d.galleryPairGap) / 2 / PAIR_ASPECT
            } else {
                geo.normal[0].h
            }
            normalMain = photoBottom + ownGap + capH + gap
            capPos = { j ->
                val x = if (block is Block.SmallRight) width - d.galleryGutter - capPlaceables[j].width.toDp() else d.galleryGutter
                x to photoBottom + ownGap
            }
        } else {
            val n = geo.normal
            normalMain = when (block) {
                is Block.Pair -> s.photo * PAIR_ASPECT * 2 + d.galleryPairGap + gap
                is Block.FullBleed, is Block.SmallRight -> n[0].w + d.galleryPairGap + SIDE_CAPTION + gap
                else -> n[0].w + gap
            }
            capPos = { j ->
                if (side) n[0].w + d.galleryPairGap to s.top + s.photo - capPlaceables[j].height.toDp() else 0.dp to s.top + n[0].h
            }
        }
        val main = lerp(normalMain, geo.uniformMain, t)
        val boxes = geo.normal.indices.map { lerp(geo.normal[it], geo.uniform[it], t) }
        val photoPlaceables = photoMs.mapIndexed { i, m ->
            m.measure(Constraints.fixed(boxes[i].w.roundToPx().coerceAtLeast(1), boxes[i].h.roundToPx().coerceAtLeast(1)))
        }
        val timePlaceables = timeMs.map { it.measure(Constraints()) }
        val layoutW = if (s == null) constraints.maxWidth else main.roundToPx()
        val layoutH = if (s == null) main.roundToPx() else max(s.height, 0.dp).roundToPx()
        layout(layoutW, layoutH) {
            photoPlaceables.forEachIndexed { i, p -> p.place(boxes[i].x.roundToPx(), boxes[i].y.roundToPx()) }
            capPlaceables.forEachIndexed { j, p ->
                val i = captions[j]
                val (x, y) = capPos(j)
                // 写真が動いた分だけ、キャプションもいっしょに動かす
                val dx = boxes[i].x - geo.normal[i].x
                val dy = boxes[i].y - geo.normal[i].y
                p.place((x + dx).roundToPx(), (y + dy).roundToPx())
            }
            // 時刻は写真の左上の外に、写真といっしょに動かす（縦の全面の写真は、左の余白にそろえる）
            timePlaceables.forEachIndexed { j, p ->
                val i = timed[j]
                val n = geo.normal[i]
                val x = if (s == null && block is Block.FullBleed) d.galleryGutter else n.x
                val y = n.y - TIME_GAP - p.height.toDp()
                p.place((x + boxes[i].x - n.x).roundToPx(), (y + boxes[i].y - n.y).roundToPx())
            }
        }
    }
}

/** 写真の左上の撮影時刻（明朝）。写真のキャプションと同じときに薄く現れる */
@Composable
private fun TimeLabel(time: String, reveal: Reveal, index: Int) {
    Text(
        time,
        Modifier.revealFade(reveal.item, reveal.captionStart(index), reveal.duration),
        style = LtTheme.typography.galleryTime,
        color = LtTheme.colors.inkMuted,
    )
}

/** 縦の小さめの型のキャプション：写真の右端にそろえた撮影情報。入りきらなければ折り返す */
@Composable
private fun EndCaption(info: List<ExifFormat.Part>, reveal: Reveal) {
    CaptionParts(info, reveal, 0, Alignment.End, Modifier.semantics(mergeDescendants = true) {})
}

/**
 * padding と同じ計算で、値を配置の中で読む余白。morph のように毎コマ変わる値を、組み立て直さずに反映する（G-8）。
 * 値は 0 以上（padding と同じ）
 */
internal fun Modifier.layoutPadding(
    start: () -> Dp = { 0.dp },
    top: () -> Dp = { 0.dp },
    end: () -> Dp = { 0.dp },
    bottom: () -> Dp = { 0.dp },
): Modifier = layout { measurable, constraints ->
    val left = start().roundToPx()
    val up = top().roundToPx()
    val horizontal = left + end().roundToPx()
    val vertical = up + bottom().roundToPx()
    val placeable = measurable.measure(constraints.offset(-horizontal, -vertical))
    layout(constraints.constrainWidth(placeable.width + horizontal), constraints.constrainHeight(placeable.height + vertical)) {
        placeable.placeRelative(left, up)
    }
}

/** height と同じ計算で、値を配置の中で読む高さ（G-8） */
internal fun Modifier.layoutHeight(height: () -> Dp): Modifier = layout { measurable, constraints ->
    val h = height().roundToPx().coerceAtLeast(0)
    val placeable = measurable.measure(constraints.constrain(Constraints(minHeight = h, maxHeight = h)))
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}
