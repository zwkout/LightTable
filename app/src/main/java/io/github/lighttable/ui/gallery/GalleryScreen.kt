package io.github.lighttable.ui.gallery

import io.github.lighttable.ui.components.photoFocusRing
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import io.github.lighttable.ui.album.ReturnScroll
import androidx.compose.runtime.snapshotFlow
import io.github.lighttable.ui.theme.LtDimens
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import io.github.lighttable.ui.components.pressCircle
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.github.lighttable.R
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.data.media.MediaStoreSource
import io.github.lighttable.exif.ExifFormat
import io.github.lighttable.exif.FileKind
import io.github.lighttable.image.RawPreview
import io.github.lighttable.ui.album.galleryPhotos
import io.github.lighttable.ui.album.gallerySections
import io.github.lighttable.ui.components.CheckMark
import io.github.lighttable.ui.components.SelectBadge
import io.github.lighttable.ui.components.selectDay
import io.github.lighttable.ui.format.rememberPhotoLabel
import io.github.lighttable.ui.format.shotLocalTime
import io.github.lighttable.ui.gallery.GalleryLayout.Block
import io.github.lighttable.ui.navigation.sharedPhoto
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.animatedFloat
import io.github.lighttable.ui.theme.rememberAnimationsEnabled
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.foundation.layout.heightIn

/** 縦長を左に寄せるときの幅（画面の幅に対して。デザインの 236 / 412） */
internal const val PORTRAIT_FRACTION = 236f / 412f

/** 小さめを右に寄せるときの枠（画面の幅に対して。デザインの 200 / 412） */
internal const val SMALL_FRACTION = 200f / 412f

/** 2 枚並びの枠の比率（縦長 2:3。写真は切り取らずに収める） */
internal const val PAIR_ASPECT = 2f / 3f

/** 選択中に、どの写真も収める枠の比率（幅 / 高さ） */
internal const val UNIFORM_ASPECT = 3f / 2f

/** ギャラリーに並べる 1 日分 */
private data class Day(val date: LocalDate?, val blocks: List<Block>, val photos: List<PhotoEntity>)

/**
 * ギャラリーモード（design/screens/06_gallery_full.png）。白地と大きな余白で、写真集のように縦に並べる。
 * - 冒頭：名前（明朝 52）と、期間 · 機種（等幅 12）
 * - 撮影日ごとに、細い線と日付（明朝 30）で区切る（最初の日も区切る）
 * - 写真の縦横比に合わせて 5 つの型を順に使う（GalleryLayout）
 * - キャプション：撮影情報（あるものだけ。2 枚並びには出さない）。撮影時刻は写真の左上に明朝で（日付は区切りに任せる）
 * - 選択中は、どの写真も同じ 3:2 の枠に収めて並べ（キャプションと時刻は消す。GalleryMorph.kt）、
 *   日付の行に、その日の写真をまとめて選ぶ・外すチェック（縦は右端、横は日付の下）
 * PNG にある英字の小見出し（「142 PHOTOGRAPHS」「SUN · 38 PHOTOGRAPHS」）は出さない（CLAUDE.md の方針）。
 * 動画は並べない（写真集なので静止画だけ）。
 * 写真・文字・線は、画面に入ったときに 1 回だけ現れる（GalleryMotion.kt）。
 */
@Composable
fun GalleryContent(
    title: String,
    photos: List<PhotoEntity>,
    onOpen: (PhotoEntity) -> Unit,
    modifier: Modifier = Modifier,
    /** 選んだ写真（選択モードでなければ null。SPEC 4.3.5） */
    selection: Set<Long>? = null,
    /** 長押し：選択モードに入る（選択中なら選ぶ・外す） */
    onLongPress: (PhotoEntity) -> Unit = {},
    /** 選択中のタップ：選ぶ・外す */
    onToggle: (PhotoEntity) -> Unit = {},
    /** 選択中の日付の行のチェック：その日の写真をまとめて選ぶ・外す */
    onToggleDay: (List<Long>) -> Unit = {},
    /** 現れる動きの値（部品カタログの調整画面だけが変える） */
    motion: GalleryMotionSpec = GalleryMotionSpec(),
    listState: LazyListState = rememberLazyListState(),
    /** 下に重なる操作バーの分の余白（選択中） */
    bottomSpace: Dp = 0.dp,
    /** 上に重なるヘッダーの分の余白（横画面の選択中） */
    topSpace: Dp = 0.dp,
    /** 横画面：写真集を横に開いていく形で並べる（GallerySpread.kt。SPEC 4.4） */
    horizontal: Boolean = false,
    /** 利用者が付けた機種の表示名（機種 → 表示名）。冒頭の機種に使う */
    cameraNames: Map<String, String> = emptyMap(),
    /**
     * 横画面を全画面で出しているか（スマホ）。大画面ではヘッダーとシステムのバーを出したままにするので false：
     * 写真の大きさはヘッダーの下からナビゲーションバーの上までの高さで決め、左右はカメラの穴と横のバーを避ける（SPEC 4.10）
     */
    fullscreen: Boolean = true,
    /** ビューアから戻ったときの戻り先（ビューアで最後に見ていた写真）。1 回だけ使う（G-3） */
    returnScroll: ReturnScroll? = null,
    /** 前に見えていた並びの範囲（戻ってきた最初の描画では一覧の見え方がまだないので、前の画面のものを使う） */
    lastVisible: () -> IntRange = { IntRange.EMPTY },
    /** 見えている並びの範囲が変わった */
    onVisible: (IntRange) -> Unit = {},
) {
    val pick = PhotoPick(selection, onOpen, onToggle, onLongPress, rememberPhotoLabel())
    val reveal = rememberSaveable(saver = GalleryReveal.Saver) { GalleryReveal(emptyList()) }
    val animations = rememberAnimationsEnabled()
    val still by rememberUpdatedState(selection != null || !animations)
    val stills = remember(photos) { galleryPhotos(photos) }
    val zone = ZoneId.systemDefault()
    // 撮影日の分からない写真は、見出しを付けずに最後にまとめる（一覧と同じ並べ方）
    val days = remember(stills) {
        gallerySections(stills, zone).map { s -> Day(s.date, GalleryLayout.layout(s.photos.map { it.aspect }), s.photos) }
    }
    val locale = LocalConfiguration.current.locales[0]
    val dividerPattern = stringResource(R.string.date_pattern_gallery_divider)
    val timePattern = stringResource(R.string.date_pattern_gallery_time)
    val dividerDate = remember(dividerPattern, locale) { DateTimeFormatter.ofPattern(dividerPattern, locale) }
    val photoTime = remember(timePattern, locale) { DateTimeFormatter.ofPattern(timePattern, locale) }
    // その日の枚数は英語で（2026-11-27 に利用者が決めた）。日本語の複数形の規則は 1 つしかないので、1 枚だけ別の文字列にする
    val oneDay = stringResource(R.string.gallery_day_count_one)
    val manyDay = stringResource(R.string.gallery_day_count)
    val dayCount: (Int) -> String = { n -> if (n == 1) oneDay else manyDay.format(n) }
    val d = LtTheme.dimens

    // 選択中は、どの写真も同じ大きさの枠に収めて 1 列に並べる（型とキャプションをやめる。2026-11-19 に利用者が決めた）。
    // 切り替えは 1 コマで入れ替えず、写真ごとに位置と大きさを補って動かし、キャプションは薄くして消す（GalleryMorph.kt）
    val uniform = selection != null
    val entries = remember(days) { galleryEntries(days) }
    // 段のキーから写真の id（一覧が変わって組み直した段で、出ていた写真を見分ける。G-6）
    val photosOf by rememberUpdatedState(remember(entries) { entries.filterIsInstance<Entry.Blk>().associate { b -> b.key to b.photos.map { it.id } } })
    LaunchedEffect(reveal, motion) { reveal.watch(listState, motion, { key -> photosOf[key].orEmpty() }) { still } }
    val dayIds = remember(days) { days.map { day -> day.photos.map { it.id } } }
    // ビューアから戻ったとき、最後に見ていた写真の段が画面の外なら、その段（日の初めの段なら日付の区切り）が上に来るよう動かす。
    // 最初の描画より前に動かすので、写真がビューアから一覧の位置へ戻る動きにも間に合い、動かした先の段は現れる動きなしで出る
    // （覚えを戻した直後に見えているものは出ている扱い。GalleryReveal）。副作用を remember の中に置くのは、グリッドと同じ（1 コマ遅れないように）
    @Suppress("RememberReturnType")
    remember(entries) {
        returnScroll?.take(lastVisible()) { id -> blockIndexOf(entries, id) }
            ?.let { i -> listState.requestScrollToItem(if (entries.getOrNull(i - 1) is Entry.Divider) i - 1 else i) }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo }
            .collect { items -> if (items.isNotEmpty()) onVisible(items.first().index..items.last().index) }
    }
    val morph = remember { Animatable(if (uniform) 1f else 0f) }
    val morphValue: () -> Float = { morph.value }
    val density = LocalDensity.current
    val frame = remember { MorphFrame() }
    // 横で上下に重なる選択中のヘッダーとバーの高さ（出入りは morph と同じ動きで、写真を縮めて空ける）
    if (topSpace > 0.dp) frame.topMax = topSpace
    if (bottomSpace > 0.dp) frame.bottomMax = bottomSpace
    LaunchedEffect(uniform) {
        val target = if (uniform) 1f else 0f
        if (morph.value == target) return@LaunchedEffect
        // 押した写真（なければ、画面の中で始まる最初の写真）を、動くあいだも画面の同じ位置に留める
        val anchor = frame.anchorOf(listState, entries, selection?.singleOrNull(), morph.value, horizontal, d, density)
        morph.animateTo(target, tween(LtMotion.STANDARD, easing = LtMotion.standardEasing)) {
            if (anchor != null) frame.hold(listState, anchor, value, horizontal, d, density)
        }
    }
    // 撮影日時は出さない（日付は区切りに、時刻はビューアにある。2026-11-27 に利用者が決めた）
    val caption: (PhotoEntity) -> List<ExifFormat.Part> = { p -> ExifFormat.parts(p.focalLength, p.fNumber, p.exposureTime, p.iso) }
    // 写真の左上の撮影時刻（明朝。2026-11-27 に利用者が決めた）。撮った所の時刻（ビューアと同じ。G-4）
    val time: (PhotoEntity) -> String? = { p -> p.shotLocalTime(zone)?.let(photoTime::format) }

    // 縦（LazyColumn）と横（LazyRow）で、項目とキーは同じにする（回転しても、見ていた写真と現れた覚えが続く）
    // 横の寸法 s と、区切りの前に足す間は morph で毎コマ変わるので、配置の中で読む（組み立ての中で読むと、選び始めたときに全部の段を毎コマ組み立て直す。G-8）。
    // spreadWidth は横の冒頭の幅を決める、並びの幅（morph によらない）
    fun LazyListScope.galleryItems(s: (() -> Spread)?, spreadWidth: Dp = 0.dp) {
        items(entries, key = { it.key }) { e ->
            when (e) {
                Entry.Opening -> {
                    val item = rememberRevealItem(reveal, OPENING_KEY, maxOf(motion.textRise, motion.stagger * 2 + motion.reveal))
                    if (s == null) Opening(title, stills, cameraNames, item, motion) else SpreadOpening(title, stills, cameraNames, item, motion, spreadWidth, s)
                }
                // 撮影日の分からない写真（最後のまとまり）は、区切りも日付も出さない（MASTER 10 章。「—」で埋めない）
                is Entry.Divider -> {
                    val ids = dayIds[e.day]
                    val allSelected = selection?.let { sel -> ids.all { it in sel } }
                    val item = rememberRevealItem(reveal, e.key, maxOf(motion.lineDraw, motion.stagger * 2 + motion.textRise))
                    // 同じ大きさで並べるときは、写真の間が狭いので、区切りの前に間を足す
                    val lead = { (d.galleryGap - d.galleryPairGap) * morph.value }
                    if (s != null) {
                        SpreadDivider(dividerDate.format(e.date), dayCount(ids.size), allSelected, { onToggleDay(ids) }, item, motion, s, lead, morphValue)
                    } else {
                        Column(Modifier.layoutPadding(start = { d.galleryGutter }, top = lead, end = { d.galleryGutter }, bottom = { d.galleryHeadBottom })) {
                            HorizontalDivider(Modifier.revealLine(item, motion), thickness = LtTheme.dimens.hairline, color = LtTheme.colors.ink)
                            DayRow(
                                dividerDate.format(e.date),
                                dayCount(ids.size),
                                allSelected,
                                { onToggleDay(ids) },
                                Modifier.padding(top = DIVIDER_TO_DATE).revealRise(item, motion, motion.stagger * 2),
                            )
                        }
                    }
                }
                is Entry.Blk -> {
                    // 写真は 1 枚ごとに STAGGER ずらし、キャプションはその写真の STAGGER 後。撮影情報の項目は、さらに 1 つずつ STAGGER ずらす（5.3）
                    val total = motion.stagger * (e.photos.size + CAPTION_PARTS_MAX - 1) + motion.reveal
                    val item = rememberRevealItem(reveal, e.key, total, images = e.photos.size, photos = remember(e) { e.photos.map { it.id } })
                    MorphBlock(e.block, e.photos, caption, time, pick, Reveal(item, motion), morphValue, s)
                }
                Entry.End -> {
                    // 写真の数は 0 で詰めない（「— 5 —」。2026-12-07 に利用者が決めた。G-10）
                    val end = stringResource(R.string.gallery_end, stills.size.toString())
                    if (s != null) {
                        SpreadEnd(end, s)
                    } else {
                        Text(
                            end,
                            Modifier.fillMaxWidth().padding(top = END_LEAD, bottom = END_TRAIL),
                            style = LtTheme.typography.metaSmall,
                            color = LtTheme.colors.inkMuted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }

    if (horizontal) {
        val dir = LocalLayoutDirection.current
        // スマホの横は全画面（システムのバーを隠す。PhotoListScreen）。端からのスワイプで少しのあいだ出るバーには合わせず、
        // カメラの穴だけを避ける（バーに合わせると、出るたびに写真の大きさが変わる）。
        // 大画面はバーを出したままなので、横のバーとカメラの穴を避け、下はナビゲーションバーの上までに収める
        val side = (if (fullscreen) WindowInsets.displayCutout else WindowInsets.safeDrawing).only(WindowInsetsSides.Horizontal).asPaddingValues()
        val start = side.calculateStartPadding(dir)
        val end = side.calculateEndPadding(dir)
        val navBottom = if (fullscreen) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        BoxWithConstraints(modifier) {
            val w = maxWidth - start - end
            val h = maxHeight - navBottom
            // 選択中のヘッダーと操作バーが上下に重なる分は、写真を縮めて空ける（出入りと同じ動きで。morph）
            val spreadAt: (Float) -> Spread = { t ->
                Spread.of(width = w, height = h, topInset = frame.topMax * t, bottomInset = frame.bottomMax * t, gutter = d.galleryGutter, captionGap = d.galleryCaptionGap)
            }
            frame.spreadAt = spreadAt
            val spread: () -> Spread = { spreadAt(morph.value) }
            LazyRow(
                Modifier.fillMaxSize().onGloballyPositioned { frame.listStart = it.positionInRoot().x },
                listState,
                contentPadding = PaddingValues(start = start + d.galleryGutter, end = end),
            ) {
                galleryItems(spread, w)
            }
        }
    } else {
        LazyColumn(
            modifier.fillMaxWidth().onGloballyPositioned {
                frame.width = it.size.width
                frame.listStart = it.positionInRoot().y
            },
            listState,
            contentPadding = WindowInsets.navigationBars.asPaddingValues().plusBottom(bottomSpace),
        ) {
            galleryItems(null)
        }
    }
}

/** ギャラリーの並びの 1 項目。キーは縦と横で同じ */
private sealed interface Entry {
    val key: String

    data object Opening : Entry {
        override val key = OPENING_KEY
    }

    data class Divider(val day: Int, val date: LocalDate) : Entry {
        override val key get() = "$DIVIDER_KEY_PREFIX$date"
    }

    /** 写真の段 */
    data class Blk(val block: Block, val photos: List<PhotoEntity>) : Entry {
        override val key get() = "b-${photos.first().id}"
    }

    data object End : Entry {
        override val key = "end"
    }
}

/** 写真 [photoId] の入った段の、並びの中の位置。なければ null */
private fun blockIndexOf(entries: List<Entry>, photoId: Long): Int? =
    entries.indexOfFirst { e -> e is Entry.Blk && e.photos.any { it.id == photoId } }.takeIf { it >= 0 }

private fun galleryEntries(days: List<Day>): List<Entry> = buildList {
    add(Entry.Opening)
    days.forEachIndexed { i, day ->
        val date = day.date
        // 最初の日も区切る（2026-11-27 に利用者が決めた。前は冒頭の期間で分かるとして、選択中だけ日付の行を出していた）
        if (date != null) add(Entry.Divider(i, date))
        day.blocks.forEach { b ->
            val ps = b.items.map { day.photos[it] }
            add(Entry.Blk(b, ps))
        }
    }
    add(Entry.End)
}

/** 動くあいだ留めておく写真：段の番号、段の中の何枚目か、画面での位置（px。一覧の外の位置を含む） */
private class MorphAnchor(val index: Int, val block: Entry.Blk, val photo: Int, val screen: Float)

/**
 * 並べ方を補って動かすときの、いまの寸法。縦は段の幅、横は morph から Spread を作る式。
 * listStart は一覧の始まりの画面での位置（縦で選び始めたときに上のヘッダーが戻ってきて、一覧そのものが動くため）
 */
private class MorphFrame {
    var width = 0
    var listStart = 0f
    var spreadAt: ((Float) -> Spread)? = null
    // 横の寸法の式（spreadAt）が配置の中で読むので、変わったら置き直されるよう state にする
    var topMax by mutableStateOf(0.dp)
    var bottomMax by mutableStateOf(0.dp)

    private fun geometry(b: Entry.Blk, t: Float, horizontal: Boolean, d: LtDimens, density: Density): BlockGeometry? {
        val s = if (horizontal) spreadAt?.invoke(t) ?: return null else null
        val w = with(density) { width.toDp() }
        return blockGeometry(b.block, b.photos.map { it.aspect }, s, w, d)
    }

    fun anchorOf(list: LazyListState, entries: List<Entry>, target: Long?, t: Float, horizontal: Boolean, d: LtDimens, density: Density): MorphAnchor? {
        val visible = list.layoutInfo.visibleItemsInfo.mapNotNull { v -> (entries.getOrNull(v.index) as? Entry.Blk)?.let { v to it } }
        val hit = target?.let { id -> visible.firstOrNull { (_, b) -> b.photos.any { it.id == id } } }
        val (item, block) = hit ?: visible.firstOrNull { it.first.offset >= 0 } ?: visible.firstOrNull() ?: return null
        val photo = target?.let { id -> block.photos.indexOfFirst { it.id == id } }?.takeIf { it >= 0 } ?: 0
        val geo = geometry(block, t, horizontal, d, density) ?: return null
        val pos = with(density) { geo.photoMain(photo, t, horizontal).toPx() }
        return MorphAnchor(item.index, block, photo, listStart + item.offset + pos)
    }

    /** t のときの写真の位置を、画面で動かないところへ合わせる */
    fun hold(list: LazyListState, a: MorphAnchor, t: Float, horizontal: Boolean, d: LtDimens, density: Density) {
        val geo = geometry(a.block, t, horizontal, d, density) ?: return
        val pos = with(density) { geo.photoMain(a.photo, t, horizontal).toPx() }
        list.requestScrollToItem(a.index, (pos - (a.screen - listStart)).roundToInt())
    }
}

@Composable
private fun Opening(title: String, photos: List<PhotoEntity>, cameraNames: Map<String, String>, item: RevealItem, motion: GalleryMotionSpec) {
    val d = LtTheme.dimens
    val width = LocalConfiguration.current.screenWidthDp.dp - d.galleryGutter * 2
    OpeningText(
        title, photos, cameraNames, item, motion, width,
        Modifier.padding(start = d.galleryGutter, top = d.galleryTop, end = d.galleryGutter, bottom = d.galleryHeadBottom),
    )
}

/** 冒頭の名前と、期間 · 機種。機種は利用者が付けた表示名（[cameraNames]）があればそれ。[titleWidth] は題名を収める幅 */
@Composable
internal fun OpeningText(title: String, photos: List<PhotoEntity>, cameraNames: Map<String, String>, item: RevealItem, motion: GalleryMotionSpec, titleWidth: Dp, modifier: Modifier) {
    val locale = LocalConfiguration.current.locales[0]
    val fullPattern = stringResource(R.string.date_pattern_other_year)
    val shortPattern = stringResource(R.string.date_pattern_this_year)
    val range = stringResource(R.string.gallery_period)
    val zone = ZoneId.systemDefault()
    // 期間と機種の集計は、写真が変わったときだけやり直す（選択が変わるたびに全部の写真をたどらない。G-8）
    val period = remember(photos, fullPattern, shortPattern, range, locale, zone) {
        val full = DateTimeFormatter.ofPattern(fullPattern, locale)
        val short = DateTimeFormatter.ofPattern(shortPattern, locale)
        val dates = photos.mapNotNull { p -> p.shotLocalTime(zone)?.toLocalDate() }
        if (dates.isEmpty()) null else {
            val a = dates.min()
            val b = dates.max()
            when {
                a == b -> full.format(a)
                a.year == b.year -> String.format(locale, range, full.format(a), short.format(b))
                else -> String.format(locale, range, full.format(a), full.format(b))
            }
        }
    }
    val cameras = remember(photos, cameraNames) {
        photos.mapNotNull { it.cameraKey }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { cameraNames[it.key] ?: it.key }
    }
    val camera = when (cameras.size) {
        0 -> null
        1 -> cameras[0]
        else -> stringResource(R.string.camera_more, cameras[0], cameras.size - 1)
    }
    Column(modifier) {
        // 題名は 52sp が基本。フォルダ名に多い長い英数字が単語の途中で折れるときは、収まる大きさまで縮める
        val measurer = rememberTextMeasurer()
        val base = LtTheme.typography.galleryTitle
        val width = with(LocalDensity.current) { titleWidth.roundToPx() }
        val titleStyle = remember(title, base, width) {
            val words = unbreakableWords(title)
            val size = GALLERY_TITLE_SIZES.firstOrNull { sp ->
                words.all { w -> measurer.measure(w, base.copy(fontSize = sp.sp), softWrap = false, maxLines = 1).size.width <= width }
            } ?: GALLERY_TITLE_SIZES.last()
            base.copy(fontSize = size.sp)
        }
        Text(
            title,
            Modifier.revealRise(item, motion, 0).semantics { heading() },
            style = titleStyle,
            color = LtTheme.colors.ink,
        )
        val sub = listOfNotNull(period, camera).joinToString(" · ")
        if (sub.isNotEmpty()) {
            Text(
                sub,
                Modifier.padding(top = TITLE_TO_SUB).revealSub(item, motion, motion.stagger * 2),
                style = LtTheme.typography.meta,
                color = LtTheme.colors.inkMuted,
            )
        }
    }
}

/** 写真の段の現れ。i 枚目の写真と、そのキャプションの始まり */
internal class Reveal(val item: RevealItem, val spec: GalleryMotionSpec) {
    fun photoStart(i: Int) = i * spec.stagger
    fun captionStart(i: Int) = photoStart(i) + spec.stagger

    /** i 枚目のキャプションの、k 番目の撮影情報の項目の始まり（左から順に） */
    fun partStart(i: Int, k: Int) = captionStart(i) + k * spec.stagger
    val duration get() = spec.reveal
}

/** 撮影情報の項目の数の上限（焦点距離・絞り・シャッター速度・ISO） */
private const val CAPTION_PARTS_MAX = 4

/** 撮影情報の項目の間（中黒を置かず、間だけで区切る） */
private val CAPTION_PART_GAP = 12.dp

// 並べ方の空き（役割の合うトークンがないので、画面の中の値。G-11）
/** 日付の区切りの罫線と日付の間（縦は線の下、横は線の右） */
internal val DIVIDER_TO_DATE = 14.dp
/** 末尾の写真の数の前（縦は上）と、あと（縦は下、横は右。一覧の終わりまで）の空き */
private val END_LEAD = 24.dp
internal val END_TRAIL = 48.dp
/** 冒頭の名前と、期間 · 機種の間 */
private val TITLE_TO_SUB = 8.dp
/** 選択の印を置く、写真の内側からの位置（DESIGN.md 4.3.2） */
private val BADGE_INSET = 10.dp

/** ギャラリーの写真を押したとき・長押ししたときの動き。選択モードなら選ぶ・外す */
internal class PhotoPick(
    val selection: Set<Long>?,
    val onOpen: (PhotoEntity) -> Unit,
    val onToggle: (PhotoEntity) -> Unit,
    val onLongPress: (PhotoEntity) -> Unit,
    /** 写真の読み上げの名前（撮影日時とファイル名。MASTER 8） */
    val label: (PhotoEntity) -> String = { it.fileName },
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Photo(p: PhotoEntity, modifier: Modifier, pick: PhotoPick, reveal: Reveal, index: Int, scale: ContentScale = ContentScale.Crop) {
    val uri = MediaStoreSource.contentUri(p.mediaKind, p.mediaStoreId)
    val model: Any = if (p.fileKind == FileKind.RAW) RawPreview(uri, p.dateModified) else uri
    val selected = pick.selection?.let { p.id in it }
    val overlay = animatedFloat(if (selected == true) 1f else 0f, label = "gallerySelected")
    val colors = LtTheme.colors
    val stateText = selected?.let { stringResource(if (it) R.string.cd_selected else R.string.cd_not_selected) }
    // 読めなかったときは、地の色にアイコンを 1 つ（MASTER 4.1、ThumbImage と同じ）
    var failed by remember(model) { mutableStateOf(false) }
    Box(
        modifier
            // 選択モードのあいだは Checkbox として、選択の状態を読み上げで伝える（MASTER 8 章）
            // 写真の上には押したときの影を出さない（MASTER 4.1）
            .combinedClickable(
                interactionSource = null,
                indication = photoFocusRing(),
                role = if (selected != null) Role.Checkbox else Role.Image,
                onLongClick = { pick.onLongPress(p) },
                onClick = { if (pick.selection != null) pick.onToggle(p) else pick.onOpen(p) },
            )
            .semantics {
                if (selected != null) toggleableState = ToggleableState(selected)
                if (stateText != null) stateDescription = stateText
            },
    ) {
        val item = reveal.item
        val image = Modifier
            .matchParentSize()
            .sharedPhoto(p.id)
            .background(colors.surfaceVariant)
            .drawWithContent {
                drawContent()
                if (overlay > 0f) drawRect(colors.selectedOverlay.copy(alpha = colors.selectedOverlay.alpha * overlay))
            }
        // 読み込みが遅いときは、先に地の色で場所を示す
        if (item.slow) Box(Modifier.matchParentSize().background(colors.surfaceVariant))
        // 現れる動きが読み込みのフェードを兼ねるので、Coil のフェードは切る（二重にならないように。5.3）
        val context = LocalContext.current
        val request = remember(model) { ImageRequest.Builder(context).data(model).crossfade(false).build() }
        Box(Modifier.matchParentSize().revealFade(item, reveal.photoStart(index), reveal.duration)) {
            AsyncImage(
                model = request,
                contentDescription = pick.label(p),
                contentScale = scale,
                modifier = image,
                onSuccess = { failed = false; item.markLoaded(index) },
                onError = { failed = true; item.markLoaded(index) },
            )
            if (failed) {
                Icon(
                    painterResource(R.drawable.ic_image_off),
                    stringResource(R.string.cd_unreadable),
                    Modifier.align(Alignment.Center).size(LtTheme.dimens.icon),
                    tint = colors.inkMuted,
                )
            }
        }
        // 印は写真の内側 10 の位置（DESIGN.md 4.3.2）
        if (selected != null) SelectBadge(selected, Modifier.align(Alignment.TopEnd).padding(BADGE_INSET))
    }
}

@Composable
internal fun Caption(info: List<ExifFormat.Part>, reveal: Reveal, index: Int) {
    // 撮影情報を右に寄せる。番号は出さない（2026-11-27 に利用者が決めた。等幅・明朝の番号を試したが、なくてよかった）
    CaptionParts(
        info, reveal, index, Alignment.End,
        Modifier.fillMaxWidth().padding(top = LtTheme.dimens.galleryCaptionGap).semantics(mergeDescendants = true) {},
    )
}

/**
 * キャプションの撮影情報。カメラの表記（ƒ2・1/500s・ISO 200。ExifFormat.camera）で、色は inkMuted 1 色
 * （単位を薄くする案・数字だけ濃くする案は差が分かりにくかった。2026-11-27）。
 * 項目は左から順に STAGGER ずつずらして薄く現れる。入りきらなければ項目の間で折り返す（途中で切って「…」にしない）
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CaptionParts(parts: List<ExifFormat.Part>, reveal: Reveal, index: Int, align: Alignment.Horizontal, modifier: Modifier = Modifier) {
    if (parts.isEmpty()) return
    val colors = LtTheme.colors
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(CAPTION_PART_GAP, align)) {
        parts.forEachIndexed { k, p ->
            Text(
                ExifFormat.camera(p),
                Modifier.revealFade(reveal.item, reveal.partStart(index, k), reveal.duration),
                style = LtTheme.typography.metaSmall,
                color = colors.inkMuted,
                softWrap = false,
                maxLines = 1,
            )
        }
    }
}

/**
 * 日付の区切りの日付（明朝）。allSelected が null でなければ選択中で、右端に丸いチェックを出し、
 * 行を押すとその日の写真をまとめて選ぶ・外す
 */
@Composable
private fun DayRow(date: String, count: String, allSelected: Boolean?, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    // 押せる範囲は行のまま。押したときの影は、丸のまわりの直径 44 の丸にだけ出す（MASTER 4.1）
    val press = remember { MutableInteractionSource() }
    Row(
        modifier
            .fillMaxWidth()
            // 選択中はその日をまとめて選ぶ押せる行なので、高さを 44 以上にする（2026-12-05 に利用者が決めた。前は約 43.4。I-22）
            .heightIn(min = LtTheme.dimens.touchTarget)
            .selectDay(allSelected, press, stringResource(R.string.cd_select_day, date), onToggle),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(date, Modifier.weight(1f).alignByBaseline().semantics { heading() }, style = LtTheme.typography.galleryDate, color = LtTheme.colors.ink)
        // その日の枚数。日付と下の線（ベースライン）でそろえ、日付といっしょにせり上がる
        Text(count, Modifier.alignByBaseline(), style = LtTheme.typography.metaSmall, color = LtTheme.colors.inkMuted)
        AnimatedVisibility(allSelected != null, enter = fadeIn(tween(LtMotion.STANDARD)), exit = fadeOut(tween(LtMotion.EXIT))) {
            CheckMark(allSelected == true, Modifier.pressCircle(press, LtTheme.dimens.touchTarget))
        }
    }
}

/** 題名の大きさの候補（sp）。大きいほうから試す。いちばん小さくても収まらない名前は、その大きさで折る */
private val GALLERY_TITLE_SIZES = listOf(52, 46, 40, 34, 30)

private val UNBREAKABLE = Regex("""[^\s\p{IsHan}\p{IsHiragana}\p{IsKatakana}、。・ー]+""")

/**
 * 題名の中の、途中で折りたくないまとまり（英数字や記号の続き）。
 * かな・漢字はどこで折れても不自然でないので、数えない
 */
internal fun unbreakableWords(title: String): List<String> = UNBREAKABLE.findAll(title).map { it.value }.toList()

/** 下の余白を足す */
@Composable
private fun PaddingValues.plusBottom(extra: Dp): PaddingValues {
    val dir = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(dir),
        top = calculateTopPadding(),
        end = calculateEndPadding(dir),
        bottom = calculateBottomPadding() + extra,
    )
}
