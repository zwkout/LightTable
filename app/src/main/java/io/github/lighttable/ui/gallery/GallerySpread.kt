package io.github.lighttable.ui.gallery

import io.github.lighttable.exif.ExifFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import io.github.lighttable.R
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.ui.components.CheckMark
import io.github.lighttable.ui.components.pressCircle
import io.github.lighttable.ui.components.selectDay
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme

// 横画面のギャラリー（SPEC 4.4）。写真集を横に開いていくように、左から右へ並べる。
// 並びの型（GalleryLayout）・キャプション・日付の区切り・現れる動きは縦と同じで、向きだけを横に置き換える。
// 全画面で出し（ヘッダーとシステムのバーを隠す）、写真の大きさは画面の高さから決める：上の余白、写真、キャプション、下の余白を縦に積む。

/**
 * 写真の上の余白（全画面なので、画面の上端との間）。写真の左上の時刻（明朝 14）をここに置く。
 * 24 では時刻が画面の上端にくっついて見えたので、40 にした（2026-11-28 に利用者が決めた）
 */
private val SPREAD_TOP = 40.dp

/** キャプションの下の余白（画面の下端との間。選択中は操作バーの分を足す） */
private val SPREAD_BOTTOM = 20.dp

/**
 * キャプションに空けておく高さ（等幅 11 の 1 行分）。番号をやめて撮影情報だけになり、横の写真の幅なら 1 行に収まるので、
 * 2 行分（30）から詰めて、上の余白を広げた分に回した（写真の大きさがほぼ変わらないように。2026-11-28）
 */
internal val CAPTION_LINES = 15.dp

/** 写真の高さの下限（とても低い窓でも写真を潰さない） */
private val MIN_PHOTO = 120.dp

/** 全面の写真の横に置くキャプションの幅 */
internal val SIDE_CAPTION = 112.dp

/** 小さめの写真の枠（写真の高さに対して。縦の画面で幅の 200 / 412 にしたのと同じくらいの見え方） */
internal const val SMALL_OF_PHOTO = 0.6f

/** 冒頭の幅（画面の幅に対して）と、その上限 */
private const val OPENING_FRACTION = 0.5f
private val OPENING_MAX = 440.dp

// 並べ方の空き（役割の合うトークンがないので、画面の中の値。G-11）
/** 日付と枚数の間、枚数と選択中の丸いチェックの間 */
private val DATE_TO_COUNT = 4.dp
private val COUNT_TO_CHECK = 8.dp
/** 横のキャプションの、撮影時刻と撮影情報の間 */
private val SIDE_CAPTION_GAP = 6.dp
/** 末尾の写真の数の前（左）の空き */
private val SPREAD_END_LEAD = 8.dp

/**
 * 横画面の寸法。[height] は並びの高さ（全画面）、[inset] は上に重なる選択中のヘッダーの分、[top] は写真の上端、
 * [photo] は写真の高さ、[bottom] はキャプションの下の余白（選択中の操作バーを含む）。[width] は左右の安全な範囲の幅
 */
@Immutable
internal data class Spread(val width: Dp, val height: Dp, val inset: Dp, val top: Dp, val photo: Dp, val bottom: Dp, val gutter: Dp) {
    /** 写真を置ける幅の上限（パノラマが画面より広くならないように） */
    val maxPhotoWidth: Dp get() = width - gutter * 2

    companion object {
        fun of(width: Dp, height: Dp, topInset: Dp, bottomInset: Dp, gutter: Dp, captionGap: Dp): Spread {
            val top = SPREAD_TOP + topInset
            val bottom = SPREAD_BOTTOM + bottomInset
            val photo = (height - top - captionGap - CAPTION_LINES - bottom).coerceAtLeast(MIN_PHOTO)
            return Spread(width, height, topInset, top, photo, bottom, gutter)
        }
    }
}

/** 縦横比 [aspect] の写真を、高さ [maxHeight]・幅 [maxWidth] に収める大きさ（幅, 高さ） */
internal fun fitPhoto(aspect: Float, maxHeight: Dp, maxWidth: Dp): Pair<Dp, Dp> {
    val a = aspect.takeIf { it > 0f } ?: 1f
    val w = min(maxHeight * a, maxWidth)
    return w to w / a
}

/**
 * 冒頭：名前と期間 · 機種を、写真の下端にそろえて置く（表紙のように）。[spreadWidth] は並びの幅（[s] の width と同じ）。
 * [s] は選び始めたとき・やめたときに毎コマ変わるので、配置の中で読む（G-8）
 */
@Composable
internal fun SpreadOpening(title: String, photos: List<PhotoEntity>, cameraNames: Map<String, String>, item: RevealItem, motion: GalleryMotionSpec, spreadWidth: Dp, s: () -> Spread) {
    val d = LtTheme.dimens
    val width = min(spreadWidth * OPENING_FRACTION, OPENING_MAX)
    Box(
        Modifier.fillMaxHeight().width(width)
            .layoutPadding(top = { s().top }, end = { d.galleryHeadBottom }, bottom = { s().bottom + d.galleryCaptionGap + CAPTION_LINES }),
    ) {
        OpeningText(title, photos, cameraNames, item, motion, width - d.galleryHeadBottom, Modifier.align(Alignment.BottomStart))
    }
}

/**
 * 日付の区切り：写真の高さの縦の罫線（上から下へ引く）と、その右上に日付。
 * [s]・[lead]・[morph] は選び始めたとき・やめたときに毎コマ変わるので、配置の中で読む（G-8）
 */
@Composable
internal fun SpreadDivider(
    date: String,
    count: String,
    allSelected: Boolean?,
    onToggle: () -> Unit,
    item: RevealItem,
    motion: GalleryMotionSpec,
    s: () -> Spread,
    /** 区切りの前に足す間 */
    lead: () -> Dp,
    /** 選択中の並べ方への進み具合（0〜1）。1 では罫線を枠の高さ（写真とキャプションの分）にそろえる */
    morph: () -> Float,
) {
    val d = LtTheme.dimens
    Row(Modifier.fillMaxHeight().layoutPadding(start = lead, top = { s().top }, end = { d.galleryHeadBottom })) {
        VerticalDivider(
            Modifier.layoutHeight { s().photo + (d.galleryCaptionGap + CAPTION_LINES) * morph() }.revealLineDown(item, motion),
            thickness = d.hairline,
            color = LtTheme.colors.ink,
        )
        DayColumn(date, count, allSelected, onToggle, Modifier.padding(start = DIVIDER_TO_DATE).revealRise(item, motion, motion.stagger * 2))
    }
}

/**
 * 日付（明朝）。選択中は下に丸いチェックを出し、押すとその日の写真をまとめて選ぶ・外す。
 * 縦の画面では日付の右に置くが、横では幅が変わると後ろの写真がずれるので、下に置く
 */
@Composable
private fun DayColumn(date: String, count: String, allSelected: Boolean?, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val press = remember { MutableInteractionSource() }
    Column(modifier.selectDay(allSelected, press, stringResource(R.string.cd_select_day, date), onToggle)) {
        Text(date, Modifier.semantics { heading() }, style = LtTheme.typography.galleryDate, color = LtTheme.colors.ink)
        // その日の枚数。横では日付の右に置くと列の幅が変わるので、下に置く
        Text(count, Modifier.padding(top = DATE_TO_COUNT), style = LtTheme.typography.metaSmall, color = LtTheme.colors.inkMuted)
        AnimatedVisibility(allSelected != null, enter = fadeIn(tween(LtMotion.STANDARD)), exit = fadeOut(tween(LtMotion.EXIT))) {
            CheckMark(allSelected == true, Modifier.padding(top = COUNT_TO_CHECK).pressCircle(press, LtTheme.dimens.touchTarget))
        }
    }
}

/** 写真の横に置くキャプション：[time]（横の全面の写真の撮影時刻。明朝）、その下に撮影情報（項目の間で折り返す） */
@Composable
internal fun SideCaption(info: List<ExifFormat.Part>, time: String?, reveal: Reveal, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(SIDE_CAPTION_GAP)) {
        if (time != null) {
            Text(
                time,
                Modifier.revealFade(reveal.item, reveal.captionStart(0), reveal.duration),
                style = LtTheme.typography.galleryTime,
                color = LtTheme.colors.inkMuted,
            )
        }
        CaptionParts(info, reveal, 0, Alignment.Start)
    }
}

/** 末尾の写真の数。写真の高さの中ほどに（[s] は配置の中で読む。G-8） */
@Composable
internal fun SpreadEnd(text: String, s: () -> Spread) {
    Box(Modifier.layoutPadding(start = { SPREAD_END_LEAD }, top = { s().top }, end = { END_TRAIL }).layoutHeight { s().photo }, contentAlignment = Alignment.Center) {
        Text(text, style = LtTheme.typography.metaSmall, color = LtTheme.colors.inkMuted)
    }
}

/** 日付の区切りの縦の罫線：上から下へ引く */
private fun Modifier.revealLineDown(item: RevealItem, spec: GalleryMotionSpec): Modifier =
    graphicsLayer {
        scaleY = item.progress(0, spec.lineDraw, LtMotion.emphasizedDecelerate)
        transformOrigin = TransformOrigin(0.5f, 0f)
    }
