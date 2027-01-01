package io.github.lighttable.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.ui.preview.SampleData
import io.github.lighttable.ui.theme.LightTableTheme
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import kotlinx.coroutines.delay

/**
 * SD カードの通知カード（ライブラリ）。地 Surface、角丸 16、内側の余白 14。
 * 左に新しい写真 photos（3 枚まで。新しいものほど手前）を重ね、中央に見出しと枚数、右に主ボタン。枚数の左に小さい SD のアイコン。
 * 写真は、読めたものから 1 枚ずつ上から収まる（2026-12-27 に利用者が決めた）。
 * photos が空なら（読み終える前、新規 0 枚、読めなかったとき）、写真の代わりに白い 44dp の台と SD アイコン（本文色。アクセントは右の操作だけ。MASTER 3.1）。
 * 見出しは機種の名前だけ（SD カードであることはアイコンで分かる）。長い名前は 2 行に折り、「…」で切らない（2026-11-13）。枚数の行も同じ。文字を大きくしたときは 3 行まで折る。
 * 言葉の途中で折れる・「…」で切れるほど幅が足りないときは、ボタンを下の段に移す（2026-12-29）。枚数は、呼び出し側で改行しない空白でつないで 1 つの言葉にする
 * （幅を測るときの目印。改行しない空白は別の書体で描かれて間が狭くなるので、表示はふつうの空白に戻す）。
 * meta が空なら 2 行目を出さず、見出しだけを台の高さの中で縦の中央に置く（カードの高さは変わらない）。
 * SD が読めなかったときは、呼び出し側で meta を空にし、右のボタンを「読み直す」に替える。
 */
@Composable
fun SdNoticeCard(
    title: String,
    meta: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    photos: List<ThumbSource> = emptyList(),
) {
    val colors = LtTheme.colors
    val typography = LtTheme.typography
    val measurer = rememberTextMeasurer()
    val button: @Composable () -> Unit = { LtPrimaryButton(actionLabel, onAction, size = LtButtonSize.Small, tight = photos.isNotEmpty()) }
    BoxWithConstraints(
        modifier
            .noticeCardFrame(LtTheme.dimens, LtTheme.shapes, colors)
            .padding(start = LtTheme.dimens.cardPadding, top = LtTheme.dimens.cardPadding, end = SD_CARD_END, bottom = LtTheme.dimens.cardPadding),
    ) {
        // 文字を大きくしたときなど、機種名や枚数が言葉の途中で折れる・「…」で切れるなら、ボタンを下の段に移して文字の幅を広げる
        val density = LocalDensity.current
        val below = remember(title, meta, actionLabel, photos.size, constraints.maxWidth, typography, density, measurer) {
            fun width(text: String, style: TextStyle) = measurer.measure(text, style, softWrap = false, maxLines = 1).size.width
            fun longestWord(text: String, style: TextStyle) = text.split(' ').maxOf { width(it.plainSpaces(), style) }
            with(density) {
                val pile = if (photos.isEmpty()) PILE_PHOTO else pileWidth(photos.size)
                val icon = if (photos.isEmpty()) 0 else (SD_ICON + SD_ICON_GAP).roundToPx()
                val action = width(actionLabel, typography.buttonSmall) + (primaryButtonSide(tight = photos.isNotEmpty()) * 2).roundToPx()
                val room = constraints.maxWidth - (pile + SD_CARD_GAP * 2).roundToPx() - action
                maxOf(longestWord(title, typography.sectionTitle), longestWord(meta, typography.meta) + icon) > room ||
                    // 言葉は収まっても、機種名が折れる限りを超えて「…」になるとき
                    measurer.measure(title, typography.sectionTitle, constraints = Constraints(maxWidth = room)).lineCount > SD_CARD_LINES
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(SD_CARD_ROW_GAP)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(SD_CARD_GAP)) {
                // 読み終えて写真に替わるときは、幅の違いで文字が飛ばないように、なめらかに広がる
                AnimatedContent(
                    photos,
                    contentKey = { it.isEmpty() },
                    transitionSpec = {
                        fadeIn(tween(LtMotion.STANDARD)) togetherWith fadeOut(tween(LtMotion.QUICK)) using
                            SizeTransform(clip = false) { _, _ -> tween(LtMotion.STANDARD, easing = LtMotion.standardEasing) }
                    },
                    contentAlignment = Alignment.CenterStart,
                    label = "sdPhotos",
                ) { shown ->
                    if (shown.isNotEmpty()) PhotoPile(shown, ground = colors.surface) else SdIconTile()
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(SD_CARD_LINE_GAP)) {
                    Text(title, style = LtTheme.typography.sectionTitle, color = colors.ink, maxLines = SD_CARD_LINES, overflow = TextOverflow.Ellipsis)
                    if (meta.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(SD_ICON_GAP)) {
                            if (photos.isNotEmpty()) Icon(painterResource(R.drawable.ic_sd_card), null, Modifier.size(SD_ICON), tint = colors.inkMuted)
                            Text(meta.plainSpaces(), style = LtTheme.typography.meta, color = colors.inkMuted, maxLines = SD_CARD_LINES, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (!below) button()
            }
            if (below) button()
        }
    }
}

/** 写真がないカードに出す、44dp の白い台と SD のアイコン */
@Composable
private fun SdIconTile() {
    Box(Modifier.size(PILE_PHOTO).clip(LtTheme.shapes.iconTile).background(LtTheme.colors.background), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_sd_card), null, Modifier.size(LtTheme.dimens.icon), tint = LtTheme.colors.ink)
    }
}

/**
 * 設定の、面に載せた行の左に重ねる写真。「SD カードの通知」はそのカードから取り込んだ写真（2026-12-29 に利用者が決めた）、
 * 「機種と取り込み先」は取り込み先のアルバムの写真（2027-01-01 に利用者が決めた）。新しい順に [SETTINGS_PHOTOS] 枚まで。
 * 通知カードと同じ形で重ね、写真がなければ、同じ重なりの形の白い紙に icon（2026-12-31）。
 * どちらでも幅は同じで、名前の左端がそろう。動かさない
 */
@Composable
fun SettingsPhotoPile(photos: List<ThumbSource>, @DrawableRes icon: Int) {
    Box(Modifier.width(pileWidth(SETTINGS_PHOTOS))) {
        if (photos.isNotEmpty()) PhotoPile(photos, ground = LtTheme.colors.surface, drop = false) else BlankPile(icon)
    }
}

/** 写真のない、重ねた紙。大きさ・ずらす幅・縁は PhotoPile と同じ。手前の 1 枚は白で、icon を置く */
@Composable
private fun BlankPile(@DrawableRes icon: Int) {
    val colors = LtTheme.colors
    Box(Modifier.size(width = pileWidth(SETTINGS_PHOTOS), height = PILE_PHOTO)) {
        // いちばん奥から
        listOf(colors.outline, colors.divider, colors.background).forEachIndexed { order, paper ->
            val front = order == SETTINGS_PHOTOS - 1
            Box(
                Modifier
                    .offset(x = PILE_STEP * (SETTINGS_PHOTOS - 1 - order))
                    .size(PILE_PHOTO)
                    .clip(LtTheme.shapes.pile)
                    .background(colors.surface)
                    .padding(PILE_BORDER)
                    .clip(LtTheme.shapes.thumb)
                    .background(paper),
                contentAlignment = Alignment.Center,
            ) {
                if (front) Icon(painterResource(icon), null, Modifier.size(LtTheme.dimens.iconSmall), tint = colors.inkMuted)
            }
        }
    }
}

/**
 * 少しずつずらして重ねた写真。photos は手前（左）から。いちばん奥から順に、読めた写真が上から収まる。
 * 動くのは出てきたときの 1 回だけで、ほかの画面から戻ったときは収まった形で出す。drop が false なら、はじめから収まった形で出す。
 * ground は後ろの地の色（重なりの境目の縁に使う）
 */
@Composable
private fun PhotoPile(photos: List<ThumbSource>, ground: Color, drop: Boolean = true) {
    var settled by rememberSaveable(photos) { mutableStateOf(!drop) }
    Box(Modifier.size(width = pileWidth(photos.size), height = PILE_PHOTO)) {
        photos.asReversed().forEachIndexed { order, photo ->
            key(photo) {
                val fall = remember { Animatable(if (settled) 1f else 0f) }
                var ready by remember { mutableStateOf(photo !is ThumbSource.Image) }
                LaunchedEffect(ready) {
                    if (!ready || fall.value == 1f) return@LaunchedEffect
                    delay(LtMotion.STAGGER.toLong() * order)
                    fall.animateTo(1f, tween(LtMotion.DROP, easing = LtMotion.strongDecelerate))
                    if (order == photos.lastIndex) settled = true
                }
                ThumbImage(
                    photo,
                    Modifier
                        .offset(x = PILE_STEP * (photos.lastIndex - order))
                        .size(PILE_PHOTO)
                        .graphicsLayer {
                            val left = 1f - fall.value
                            alpha = fall.value
                            translationY = -PILE_DROP.toPx() * left
                            scaleX = 1f + PILE_DROP_SCALE * left
                            scaleY = 1f + PILE_DROP_SCALE * left
                        }
                        // 重なりの境目が分かるように、後ろの地の色で縁を付ける
                        .clip(LtTheme.shapes.pile)
                        .background(ground)
                        .padding(PILE_BORDER)
                        .clip(LtTheme.shapes.thumb),
                    onReady = { ready = true },
                )
            }
        }
    }
}

/** 重ねた写真の一辺（写真がないときのアイコンの台も同じ）、ずらす幅、縁の太さ、収まるときに落ちてくる高さと、始めの大きさに足す分 */
private val PILE_PHOTO = 44.dp
private val PILE_STEP = 12.dp
private val PILE_BORDER = 2.dp
private val PILE_DROP = 14.dp
private const val PILE_DROP_SCALE = 0.06f

/** 改行しない空白を、ふつうの空白に戻す */
private fun String.plainSpaces() = replace('\u00A0', ' ')

/** 設定の行に重ねる写真の数の上限 */
const val SETTINGS_PHOTOS = 3

/** count 枚を重ねた全体の幅 */
private fun pileWidth(count: Int): Dp = PILE_PHOTO + PILE_STEP * (count - 1)

/** 見出しと枚数の折り返しの限り。ふつうの文字の大きさでは 2 行まで、2 倍の文字では 3 行になる */
private const val SD_CARD_LINES = 3

/** 枚数の左の小さい SD のアイコンと、文字との間 */
private val SD_ICON = 13.dp
private val SD_ICON_GAP = 5.dp

/** カードの右の余白（ボタンの側は内側の余白より少し狭い）、並びの間（ボタンが「インポート」になって広がったので 12 から詰めた。2026-12-29）、見出しと枚数の間、下の段に移したボタンとの間 */
private val SD_CARD_END = 12.dp
private val SD_CARD_GAP = 8.dp
private val SD_CARD_LINE_GAP = 2.dp
private val SD_CARD_ROW_GAP = 12.dp

@Preview(widthDp = 412)
@Composable
private fun SdNoticeCardPreview() = LightTableTheme {
    Column(Modifier.background(LtTheme.colors.background)) {
        SdNoticeCard("SD カード", "新規\u00A024\u00A0枚", "取り込む", onAction = {})
        SdNoticeCard("SD カード", "", "読み直す", onAction = {})
        SdNoticeCard("Camera X1 ほか", "新規\u00A024\u00A0枚", "取り込む", onAction = {}, photos = SampleData.palette.take(3).map { ThumbSource.Swatch(it, 1f) })
    }
}

@Preview(widthDp = 412, fontScale = 2f)
@Composable
private fun SdNoticeCardLargeTextPreview() = SdNoticeCardPreview()
