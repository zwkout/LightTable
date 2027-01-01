package io.github.lighttable.ui.importer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.animate
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider
import androidx.compose.foundation.gestures.snapping.snapFlingBehavior
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.github.lighttable.R
import io.github.lighttable.exif.ExifFormat
import io.github.lighttable.exif.ExifReader
import io.github.lighttable.exif.FileKind
import io.github.lighttable.exif.RawPairing
import io.github.lighttable.image.RawPreview
import io.github.lighttable.importer.ImportCatalog
import io.github.lighttable.importer.ImportJudge.Shot
import io.github.lighttable.importer.ImportJudge.ShotStatus
import io.github.lighttable.importer.sd.SdFile
import io.github.lighttable.ui.components.FitText
import io.github.lighttable.ui.components.FocusRing
import io.github.lighttable.ui.components.LtIconButton
import io.github.lighttable.ui.components.PlaceholderColors
import io.github.lighttable.ui.components.RevealCheck
import io.github.lighttable.ui.components.ThumbImage
import io.github.lighttable.ui.components.thumbCacheKey
import io.github.lighttable.ui.components.thumbModel
import io.github.lighttable.ui.components.thumbSource
import io.github.lighttable.ui.components.touchOutset
import io.github.lighttable.ui.format.formatCount
import io.github.lighttable.ui.format.formatSize
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.animatedColor
import io.github.lighttable.ui.theme.animatedFloat
import io.github.lighttable.ui.theme.ltPagerFling
import io.github.lighttable.ui.viewer.FitInsets
import io.github.lighttable.ui.viewer.SHOT_INFO_LINE_GAP
import io.github.lighttable.ui.viewer.ShotInfoColors
import io.github.lighttable.ui.viewer.ShotInfoLines
import io.github.lighttable.ui.viewer.ZoomableImage
import io.github.lighttable.ui.viewer.dismissOffset
import io.github.lighttable.ui.viewer.rememberDismissDragState
import io.github.lighttable.ui.viewer.verticalDismiss
import java.time.LocalDateTime
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * インポートの全画面表示（design/screens/04c、04d、source：ImportViewer。撮影情報はビューアと同じ形）。サムネイルの長押しで、一覧の上に重ねて開く。
 * 黒地に写真を元の比率で。左右のスワイプで前後へ、下に撮影情報と前後の写真の列、右下に選択のトグル。
 * 写真をタップしても選ぶ・外す（ダブルタップは拡大。2026-11-10）。
 * 並びは一覧に出ている写真と同じ（フィルターに従う）。ここで変えた選択は、閉じても一覧に残る。
 * 上下のスワイプでも閉じる。動かすほど黒地が薄くなり、下の一覧が見えてくる。
 */
@Composable
fun ImportViewer(
    shots: List<Shot<SdFile>>,
    cat: ImportCatalog,
    selected: Set<Uri>,
    selectedCount: Int,
    start: Uri,
    onToggle: (Shot<SdFile>) -> Unit,
    onClose: () -> Unit,
) {
    if (shots.isEmpty()) {
        onClose()
        return
    }
    val colors = LtTheme.colors
    val pager = rememberPagerState(initialPage = shots.indexOfFirst { it.primary.uri == start }.coerceAtLeast(0)) { shots.size }
    val scope = rememberCoroutineScope()
    var zoomed by remember { mutableStateOf(false) }
    val stripStep = with(LocalDensity.current) { STRIP_THUMB.roundToPx() + STRIP_GAP.roundToPx() }
    val strip = remember(pager, scope, stripStep) { StripPosition(pager, scope, stripStep) }
    // 列を指で流しているあいだは、列の真ん中の写真
    val at = strip.page.coerceIn(0, shots.lastIndex)
    val shot = shots[at]
    // 列で移るときは、拡大の印を外す（移った先は等倍。印が残ると、左右のめくりも上下で閉じるのも効かない。F-4）
    val go: (Int) -> Unit = { i ->
        zoomed = false
        strip.goTo(i.coerceIn(0, shots.lastIndex))
    }
    // 今のページが替わったら、拡大の印を外す（前のページは等倍へ戻る。ZoomableImage の active。ビューアと同じ）
    LaunchedEffect(shot.primary.uri) { zoomed = false }
    // 列を流しているあいだは、少しとどまった写真だけを読む（通り過ぎる写真を SD カードから次々に読むと、止まった写真が後回しになる）
    val exifs = rememberShotExifs(shots, at, settled = !strip.scrubbing)
    // 指を離して流れ終わったら（途中で止めたときも）、近い写真に合わせて、上の写真へ引き継ぐ
    LaunchedEffect(strip) {
        snapshotFlow { strip.scroll.isScrollInProgress }.collectLatest { moving -> if (!moving) strip.settle() }
    }
    LaunchedEffect(strip.scrubbing) { if (strip.scrubbing) zoomed = false }

    DarkSystemBars()
    val dismiss = rememberDismissDragState()
    var height by remember { mutableFloatStateOf(0f) }
    // 拡大中に閉じるときは、等倍へ戻しながら閉じる（SPEC 4.8。ビューアと同じ）
    dismiss.zoomed = zoomed
    dismiss.height = height
    // 戻るジェスチャー（予測型）：指の進み具合で、写真が下がって小さくなり、黒地が薄くなる。離すと閉じ、やめれば戻る
    PredictiveBackHandler { events ->
        try {
            events.collect { e -> dismiss.backProgress(e.progress, height) }
            onClose()
        } catch (e: CancellationException) {
            dismiss.cancel()
            throw e
        }
    }
    val progress = dismiss.progress(height)
    // 等倍の写真は、上の行と撮影情報の線から離す（縦長の写真が、撮影情報で切れて見えないように）
    val fit = with(LocalDensity.current) { FitInsets(0f, 0f, top = PHOTO_TOP.toPx(), bottom = PHOTO_BOTTOM.toPx()) }
    val chrome = Modifier.alpha((1f - progress * 2f).coerceAtLeast(0f))

    // 一覧の上に重ねているので、黒地や文字の上のタップを下の一覧（「取り込む」のボタンなど）へ通さない。
    // 中の部品より奥に置く（親で受けると、中のタップが指のわずかな動きで取り消されるため）
    Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitEachGesture { do { val e = awaitPointerEvent(); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed }) } })
    Column(
        Modifier
            .fillMaxSize()
            .onSizeChanged { height = it.height.toFloat() }
            .background(colors.viewerBackground.copy(alpha = 1f - progress))
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // 上：閉じる、位置（ファイル名は下の撮影情報の中）
        // 黒地の上のアイコンボタンは、押したときの影を白にする（黒では見えないため。MASTER 4.1）
        CompositionLocalProvider(LocalContentColor provides colors.onViewer) {
        Row(chrome.padding(start = TOP_BAR_SIDE, top = TOP_BAR_TOP, end = TOP_BAR_SIDE, bottom = TOP_BAR_BOTTOM), verticalAlignment = Alignment.CenterVertically) {
            LtIconButton(R.drawable.ic_close, stringResource(R.string.cd_viewer_close), onClose, tint = colors.onViewer)
            Text(
                stringResource(R.string.viewer_position, formatCount(at + 1), formatCount(shots.size)),
                Modifier.weight(1f),
                style = LtTheme.typography.meta,
                color = colors.onViewer,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.size(LtTheme.dimens.touchTarget))
        }
        }

        // 写真。タップで選ぶ・外す（新規の写真だけ）。前後へは、スワイプか下の列のタップで移る
        Box(Modifier.weight(1f).fillMaxWidth()) {
            HorizontalPager(
                pager,
                // 拡大中も受ける。拡大中の縦の動きは写真が先に受け、もう動かせないときだけここへ渡す（ZoomableImage。F-13）
                // 閉じる動きは、ページャーごと動かす（ページの中で動かすと、ページャーの切り取りで、写真が情報の欄の手前で切れる）
                Modifier.fillMaxSize().verticalDismiss(dismiss, onDismiss = onClose).dismissOffset(dismiss, height),
                key = { shots[it].primary.uri.toString() },
                userScrollEnabled = !zoomed && !strip.scrubbing,
                beyondViewportPageCount = 1,
                flingBehavior = ltPagerFling(pager),
            ) { page ->
                val p = shots[page].primary
                val current = page == pager.currentPage && !strip.scrubbing
                val s = shots[page]
                ZoomableImage(
                    fullModel(p), p.name,
                    onTap = { if (s.status == ShotStatus.New) onToggle(s) },
                    onZoomedChange = { zoomed = it },
                    placeholderKey = thumbCacheKey(thumbModel(p.uri, p.kind, p.lastModified, p.sizeBytes)),
                    collapse = if (current) dismiss::collapse else ({ 0f }),
                    fitInsets = { fit },
                    active = current,
                    placeholder = PlaceholderColors.onDark(),
                )
            }
            if (strip.scrubbing) ScrubPhoto(shot.primary) { scope.launch { strip.scroll.stopScroll(MutatePriority.UserInput) } }
        }

        // 写真と撮影情報の境目の線、撮影情報、前後の写真の列（列は画面の端まで）
        HorizontalDivider(chrome, thickness = LtTheme.dimens.hairline, color = colors.viewerOutline)
        Column(chrome.fillMaxWidth().padding(top = INFO_TOP), verticalArrangement = Arrangement.spacedBy(INFO_TO_STRIP)) {
            // 動画は読むものがないので、待たずに空にする
            Box(Modifier.padding(horizontal = LtTheme.dimens.cardGutter)) {
                ShotInfo(shot, cat, exifs[shot.primary.uri] ?: NoExif.takeIf { shot.primary.kind == FileKind.VIDEO })
            }
            Strip(shots, at, strip, selected, go)
        }

        // 下：選択の数と、選択のトグル（取込済・取り込めない形式ではラベルだけ）
        Row(
            chrome.fillMaxWidth().padding(start = LtTheme.dimens.cardGutter, top = BOTTOM_ROW_TOP, end = LtTheme.dimens.cardGutter, bottom = BOTTOM_ROW_BOTTOM),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BOTTOM_ROW_GAP),
        ) {
            FitText(
                pluralStringResource(R.plurals.import_viewer_selected, selectedCount, formatCount(selectedCount)),
                pluralStringResource(R.plurals.selected_short, selectedCount, formatCount(selectedCount)),
                Modifier.weight(1f),
                style = LtTheme.typography.sectionTitle,
                color = colors.onViewer,
            )
            when (shot.status) {
                ShotStatus.New -> SelectToggle(shot.primary.uri in selected) { onToggle(shot) }
                ShotStatus.Imported -> ImportedMark()
                ShotStatus.Unsupported -> StatusLabel(FileKind.extensionOf(shot.primary.name).uppercase())
            }
        }
    }
    }
}

/**
 * 列を指で流しているあいだ、写真の代わりに出す軽い絵（サムネイル）。通り過ぎる写真の原寸を SD カードから読まないように、ページャーの上に重ねる。
 * 位置と大きさは、等倍の写真と同じ。触れると、列が止まる（onTouch）
 */
@Composable
private fun ScrubPhoto(f: SdFile, onTouch: () -> Unit) {
    val touched by rememberUpdatedState(onTouch)
    val context = LocalContext.current
    val model = remember(f) { thumbModel(f.uri, f.kind, f.lastModified, f.sizeBytes) }
    val key = thumbCacheKey(model)
    val drawn = remember { LastDrawn(key) }
    val request = remember(key) {
        // 読めるまでは、列の小さい絵が記憶にあればそれを、なければ最後に出せた写真を残す（強く払ったとき、黒くちらつくため）
        val ready = SingletonImageLoader.get(context).memoryCache?.get(MemoryCache.Key(key)) != null
        val held = if (ready) key else drawn.key
        // 記憶から出した写真も「出せた写真」に数える（読み終わる前に次へ流れるので、onSuccess は来ない）
        drawn.key = held
        ImageRequest.Builder(context).data(model).memoryCacheKey(key).placeholderMemoryCacheKey(held).crossfade(false).build()
    }
    Box(
        Modifier.fillMaxSize().background(LtTheme.colors.viewerBackground)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    touched()
                    do { val e = awaitPointerEvent(); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed })
                }
            }
            .padding(top = PHOTO_TOP, bottom = PHOTO_BOTTOM),
    ) {
        AsyncImage(request, f.name, Modifier.fillMaxSize(), onSuccess = { drawn.key = key }, contentScale = ContentScale.Fit)
    }
}

/** ScrubPhoto で最後に出せた写真のキー（描き直すきっかけにはしない） */
private class LastDrawn(var key: String)

/** 大きく表示するときに Coil に渡すもの。RAW は埋め込みのプレビュー、動画は先頭のコマ */
private fun fullModel(f: SdFile): Any = when (f.kind) {
    FileKind.RAW -> RawPreview(f.uri, f.lastModified)
    FileKind.VIDEO -> thumbModel(f.uri, f.kind, f.lastModified, f.sizeBytes)
    else -> f.uri
}

/** ファイルから読んだ撮影情報。動画と、読めないファイルは空 */
private class ShotExif(val slots: List<ExifFormat.Slot>, val camera: String)

private val NoExif = ShotExif(emptyList(), "")

/**
 * 写真ごとの撮影情報（読めたものから入る）。今の写真に続けて前後の 1 枚ずつも先に読み、開いているあいだ覚えておく。
 * めくるたびに読むと、読み終えるまでの一瞬、4 マスと機種の行が消え、撮影情報のない写真では日付が下へ跳ねる
 */
@Composable
private fun rememberShotExifs(shots: List<Shot<SdFile>>, page: Int, settled: Boolean): Map<Uri, ShotExif> {
    val context = LocalContext.current
    val reader = remember { ExifReader(context.contentResolver) }
    val exifs = remember { mutableStateMapOf<Uri, ShotExif>() }
    LaunchedEffect(shots, page, settled) {
        if (!settled) delay(EXIF_WAIT_MS)
        for (i in intArrayOf(page, page + 1, page - 1)) {
            val p = shots.getOrNull(i)?.primary ?: continue
            if (p.kind == FileKind.VIDEO || p.uri in exifs) continue
            exifs[p.uri] = withContext(Dispatchers.IO) {
                reader.read(p.uri)?.let { ShotExif(ExifFormat.slots(it.focalLength, it.fNumber, it.exposureTime, it.iso), listOfNotNull(it.cameraKey, it.lens).joinToString(" · ")) }
            } ?: NoExif
        }
    }
    return exifs
}

/**
 * ビューアと同じ並びの撮影情報：撮影日と時刻、4 マス、機種とレンズ、ファイル（名前 · 形式 · 容量）。2026-12-31 に利用者が決めた。
 * exif が null（まだ読み終えていない）なら、4 マスと機種の場所を空けておく。
 * 欄の高さは、全部の行がそろったときの高さにいつもそろえ、足りない行は上を空ける（動画などへめくっても、写真の位置と大きさが変わらないように）
 */
@Composable
private fun ShotInfo(shot: Shot<SdFile>, cat: ImportCatalog, exif: ShotExif?) {
    val p = shot.primary
    val at = cat.shotLocalTime(p)
    val colors = ShotInfoColors.onDark()
    val lines: @Composable (LocalDateTime?, ShotExif?) -> Unit = { time, e ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(SHOT_INFO_LINE_GAP)) {
            ShotInfoLines(time, e?.slots ?: ExifFormat.blankSlots, e?.camera ?: BLANK_LINE, colors, exifShown = e != null, cameraMaxLines = 1)
            FileLine(shot, colors.muted)
        }
    }
    // 左の余白は、ビューアの撮影情報と同じ listGutter（親の cardGutter に足す）
    Box(Modifier.fillMaxWidth().padding(start = LtTheme.dimens.listGutter - LtTheme.dimens.cardGutter), contentAlignment = Alignment.BottomStart) {
        Box(Modifier.alpha(0f).clearAndSetSemantics { }) { lines(FULL_LINES_DATE, null) }
        lines(at, exif)
    }
}

/** ファイルの行：名前 · 形式（RAW+JPG は「DNG+JPG」）· 組の合計の容量（分かるときだけ）。入りきらなければ、名前を「…」で縮める */
@Composable
private fun FileLine(shot: Shot<SdFile>, color: Color) {
    val size = if (shot.files.all { it.sizeBytes > 0 }) formatSize(shot.files.sumOf { it.sizeBytes }) else null
    val rest = listOfNotNull(RawPairing.formatLabel(shot.files.map { it.name }), size).joinToString("") { " · $it" }
    Row(Modifier.semantics(mergeDescendants = true) { }) {
        Text(shot.primary.name.substringBeforeLast('.'), Modifier.weight(1f, fill = false), style = LtTheme.typography.meta, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(rest, style = LtTheme.typography.meta, color = color, maxLines = 1)
    }
}

/** 欄の高さを決めるのに並べる日時（見せない）と、機種の行の場所を取っておくための文字 */
private val FULL_LINES_DATE: LocalDateTime = LocalDateTime.of(2000, 1, 1, 0, 0)
private const val BLANK_LINE = "\u00A0"

/**
 * 前後の写真の列（1 枚 38dp、画面の端まで）。表示中の写真はいつも真ん中の白い枠の中、選択中は右下に朱の丸と白いチェック、
 * 取込済は写真を暗くして中央に白いチェック、取り込めない形式は薄く。
 * 選ぶ写真だけが明るく残る。形も違うので、色の見分けにくい人にも伝わる（2026-12-29 に利用者が 3 つの案から決めた。前は朱と緑の点）。
 * 列は写真をめくる指に付いて流れ、列そのものも指で流せる（払うと勢いのまま流れ、写真の位置で止まる。2027-01-01 に利用者が決めた）。
 * 白い枠は動かさず、列のほうを動かす。画面の外にも少し先まで置いておき、入ってくるときに絵が遅れないようにする
 */
@Composable
private fun Strip(shots: List<Shot<SdFile>>, current: Int, strip: StripPosition, selected: Set<Uri>, go: (Int) -> Unit) {
    val colors = LtTheme.colors
    // 表示中の白い枠の太さ（ビューアのフィルムストリップの枠と同じ）
    val frameWidth = LtTheme.dimens.filmstripFrame
    // 押せる範囲（上下）は 44 に広げる
    val touchExtra = PaddingValues(vertical = (LtTheme.dimens.touchTarget - STRIP_THUMB) / 2)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 真ん中の写真の片側に見える枚数（端で切れる 1 枚を含む）
        val side = ceil((maxWidth - STRIP_THUMB) / 2 / (STRIP_THUMB + STRIP_GAP)).toInt().coerceAtLeast(0)
        val center by remember(strip) { derivedStateOf { strip.value().roundToInt() } }
        // Android 標準の減速で流し、最後の 1 枚ぶんは pageSettle で寄せる（既定のやわらかいばねだと、強く払ったとき行き過ぎて戻る）
        val decay = rememberSplineBasedDecay<Float>()
        val fling = remember(strip, decay) { snapFlingBehavior(strip.snap, decay, LtMotion.pageSettle) }
        val range = (center - side - STRIP_AHEAD).coerceAtLeast(0)..(center + side + STRIP_AHEAD).coerceAtMost(shots.lastIndex)
        Layout(
            content = {
                for (i in range) key(i) {
                    Box { StripThumb(shots[i], i, i == current, abs(i - center) <= side, shots[i].primary.uri in selected, strip, go) }
                }
            },
            Modifier
                .fillMaxWidth()
                .touchOutset(touchExtra)
                .scrollable(
                    strip.scroll, Orientation.Horizontal,
                    reverseDirection = ScrollableDefaults.reverseDirection(LocalLayoutDirection.current, Orientation.Horizontal, reverseScrolling = false),
                    flingBehavior = fling,
                )
                .padding(touchExtra)
                .drawWithContent {
                    drawContent()
                    val w = frameWidth.toPx()
                    val thumb = STRIP_THUMB.roundToPx()
                    drawRoundRect(
                        colors.onViewer, Offset((size.width.toInt() - thumb) / 2 + w / 2, w / 2), Size(thumb - w, thumb - w),
                        CornerRadius(STRIP_CORNER.toPx() - w / 2), Stroke(w),
                    )
                },
        ) { measurables, constraints ->
            val placeables = measurables.map { it.measure(Constraints()) }
            val start = (constraints.maxWidth - STRIP_THUMB.roundToPx()) / 2
            layout(constraints.maxWidth, STRIP_THUMB.roundToPx()) {
                placeables.forEachIndexed { k, placeable ->
                    // 位置は置くときに読むので、流れているあいだ作り直さない
                    placeable.placeRelativeWithLayer(0, 0) {
                        val x = (start + (range.first + k - strip.value()) * strip.step).roundToInt().toFloat()
                        translationX = if (layoutDirection == LayoutDirection.Rtl) -x else x
                    }
                }
            }
        }
    }
}

/** 列の 1 枚。shown は、いま画面に見える範囲にあるか */
@Composable
private fun StripThumb(s: Shot<SdFile>, index: Int, current: Boolean, shown: Boolean, picked: Boolean, strip: StripPosition, go: (Int) -> Unit) {
    val colors = LtTheme.colors
    val shape = RoundedCornerShape(STRIP_CORNER)
    val frameWidth = LtTheme.dimens.filmstripFrame
    // 押せる範囲は 1 枚ごとに 44dp（見た目の 38 と並びはそのまま、周りに 3 ずつはみ出す。隣とは 2dp 重なる）
    val touchExtra = PaddingValues((LtTheme.dimens.touchTarget - STRIP_THUMB) / 2)
    // フォーカスの枠は黒地なので白
    val ring = FocusRing(shape, colors.onViewer, frameWidth)
    val f = s.primary
    val marked = picked && s.status == ShotStatus.New
    // 読み上げは、ファイル名と状態（表示中・選択中・取込済。F-12）
    val showing = stringResource(R.string.cd_strip_current)
    val status = when {
        s.status == ShotStatus.Imported -> stringResource(R.string.import_badge_imported)
        marked -> stringResource(R.string.cd_selected)
        else -> null
    }
    val join = stringResource(R.string.cd_state_join)
    val stateText = listOfNotNull(showing.takeIf { current }, status).reduceOrNull { a, b -> join.format(a, b) }
    // 写真の上なので、押したときの影は出さない（押した写真が白い枠まで流れるので反応は伝わる。MASTER 4.1）
    Box(
        Modifier
            .touchOutset(touchExtra)
            // 画面の外で待っている写真は、押せず、読み上げない
            .then(
                if (shown) {
                    Modifier
                        .clickable(interactionSource = null, indication = ring, role = Role.Button) { go(index) }
                        .semantics {
                            contentDescription = f.name
                            if (stateText != null) stateDescription = stateText
                        }
                } else {
                    Modifier.clearAndSetSemantics { }
                },
            )
            .padding(touchExtra),
        contentAlignment = Alignment.Center,
    ) {
        // 白い枠に近いほど、写真は枠の内側へ縮む。描くときに読むので、流れているあいだ作り直さない
        val inFrame = Modifier.graphicsLayer {
            val near = (1f - abs(index - strip.value())).coerceIn(0f, 1f)
            val scale = 1f - frameWidth.toPx() * 2 * near / size.width
            scaleX = scale
            scaleY = scale
            this.shape = shape
            clip = true
        }
        Box(Modifier.size(STRIP_THUMB).alpha(if (s.status == ShotStatus.Unsupported) 0.35f else 1f)) {
            ThumbImage(f.thumbSource(), Modifier.fillMaxSize().then(inFrame), PlaceholderColors.onDark())
            if (s.status == ShotStatus.Imported) {
                Box(Modifier.fillMaxSize().then(inFrame).background(colors.viewerBackground.copy(alpha = STRIP_IMPORTED_DIM)), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_check), null, Modifier.size(STRIP_IMPORTED_CHECK), tint = colors.onViewer)
                }
            }
            // 選択中の丸は、一覧の選択の印と同じく少し小さいところから出す（F-14。MASTER 3.7）
            val mark = animatedFloat(if (marked) 1f else 0f, LtMotion.QUICK, "stripMarkShown")
            if (mark > 0f) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(STRIP_MARK_INSET).size(STRIP_MARK)
                        .graphicsLayer {
                            alpha = mark
                            scaleX = 0.6f + 0.4f * mark
                            scaleY = 0.6f + 0.4f * mark
                        }
                        .clip(CircleShape).background(colors.accent).border(STRIP_MARK_RING, colors.onViewer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_check), null, Modifier.size(STRIP_MARK_CHECK), tint = colors.onAccent)
                }
            }
        }
    }
}

/**
 * 列の位置（真ん中に来る写真の番号。流れている途中は 3.4 のような小数）。step は 1 枚ぶんの幅（px）。
 * - ふだんは、写真のめくりにそのまま付く
 * - 離れた写真を押したとき、ページャーは途中を飛ばして行き先の近くまで跳ぶので、列だけは今の位置から行き先まで続けて流す
 * - 列を指で流しているあいだ（scrubbing）は、列が先に動き、写真は列に従う
 */
@Stable
private class StripPosition(private val pager: PagerState, private val scope: CoroutineScope, val step: Int) {
    private enum class Lead { Pager, Tap, Finger }

    private var lead by mutableStateOf(Lead.Pager)

    /** 列が先に動いているあいだの位置 */
    private var own by mutableFloatStateOf(0f)

    /** 流し終えたとき（写真を指で止めたときも）に残った、写真のめくりの位置とのずれ。すぐ 0 に戻す */
    private var lag by mutableFloatStateOf(0f)
    private var job: Job? = null
    private val last get() = (pager.pageCount - 1).coerceAtLeast(0)
    private val paged get() = pager.currentPage + pager.currentPageOffsetFraction

    val scrubbing by derivedStateOf { lead == Lead.Finger }

    /** いま見せる写真の番号 */
    val page by derivedStateOf { if (lead == Lead.Finger) own.roundToInt() else pager.currentPage }

    fun value(): Float = if (lead == Lead.Pager) paged + lag else own

    /** 列のスクロール（正で先の写真へ）。先頭と末尾で止まる */
    val scroll = ScrollableState { delta ->
        if (lead != Lead.Finger) {
            own = value()
            job?.cancel()
            lead = Lead.Finger
        }
        val from = own
        own = (from + delta / step).coerceIn(0f, last.toFloat())
        // 端に着いていなければ、丸めの差が出ないように全部使ったことにする
        if (own > 0f && own < last) delta else (own - from) * step
    }

    /**
     * 払ったあと、写真の位置でちょうど止まるようにする。止まる写真は払った時点で決め、最後の 1 枚ぶんをばねで寄せる
     * （残りが短いところで決めると、速さが余って行き過ぎ、戻って見える）
     */
    val snap = object : SnapLayoutInfoProvider {
        private var aim = 0

        override fun calculateApproachOffset(velocity: Float, decayOffset: Float): Float {
            val end = (own + decayOffset / step).roundToInt()
            aim = when {
                abs(velocity) < STRIP_FLICK * step -> own.roundToInt()
                velocity > 0 -> maxOf(end, ceil(own).toInt())
                else -> minOf(end, floor(own).toInt())
            }.coerceIn(0, last)
            val reach = (aim - own) * step
            return (abs(reach) - step).coerceAtLeast(0f) * sign(reach)
        }

        // 行き先は払った時点で決めてあるので、残りの速さ（velocity）では選び直さない
        override fun calculateSnapOffset(velocity: Float): Float = (aim - own) * step
    }

    /** 列が止まったら、近い写真に合わせ、上の写真をその写真にしてから、写真のめくりに戻す */
    suspend fun settle() {
        if (lead != Lead.Finger) return
        val to = own.roundToInt().coerceIn(0, last)
        animate(own, to.toFloat(), animationSpec = LtMotion.stripGlide) { v, _ -> own = v }
        pager.scrollToPage(to)
        // 写真が描かれるまで、軽い絵を残す（先に消すと 1 コマ黒くなる）
        repeat(2) { withFrameNanos { } }
        if (lead == Lead.Finger) {
            lag = 0f
            lead = Lead.Pager
        }
    }

    fun goTo(page: Int) {
        val from = value()
        job?.cancel()
        own = from
        lead = Lead.Tap
        job = scope.launch {
            val turn = launch { pager.animateScrollToPage(page, animationSpec = LtMotion.pageSettle) }
            val flow = launch { animate(from, page.toFloat(), animationSpec = LtMotion.stripGlide) { v, _ -> own = v } }
            // めくりが終わるか、指で止められたら、今の位置から写真のめくりへ引き継ぐ
            turn.join()
            flow.cancel()
            lag = own - paged
            lead = Lead.Pager
            animate(lag, 0f, animationSpec = LtMotion.stripGlide) { v, _ -> lag = v }
        }
    }
}

/** 列を流しているあいだ、写真がこれだけ真ん中にとどまったら、撮影情報を読む（ms） */
private const val EXIF_WAIT_MS = 150L

/** 列で、見える範囲の先に置いておく枚数（片側）。絵を先に読む */
private const val STRIP_AHEAD = 5

/** これより速く払ったら（1 秒に流れる枚数）、動きの向きの隣の写真で止める。遅ければ、いちばん近い写真で止める */
private const val STRIP_FLICK = 10

/** 列の 1 枚の見た目の大きさ */
private val STRIP_THUMB = 38.dp

// 全画面表示の寸法（役割の合うトークンがないので、画面の中の値。F-15）
/** 上の行（閉じる・位置）の左右・上・下の空き（ビューアの上の行と同じ） */
private val TOP_BAR_SIDE = 4.dp
private val TOP_BAR_TOP = 12.dp
private val TOP_BAR_BOTTOM = 4.dp
/** 等倍の写真の上（上の行との間）と下（撮影情報の線との間）の空き */
private val PHOTO_TOP = 12.dp
private val PHOTO_BOTTOM = 16.dp
/** 撮影情報の線と撮影情報の間、撮影情報と列の間 */
private val INFO_TOP = 14.dp
private val INFO_TO_STRIP = 12.dp
/** 下の行（選択の数とトグル）の上・下の空き、選択の数とトグルの間 */
private val BOTTOM_ROW_TOP = 16.dp
private val BOTTOM_ROW_BOTTOM = 24.dp
private val BOTTOM_ROW_GAP = 12.dp
/** 列の 1 枚の角丸と、1 枚どうしの間 */
private val STRIP_CORNER = 3.dp
private val STRIP_GAP = 4.dp
/** 列の選択中の丸：写真の角からの空き、直径、白い縁の太さ、中のチェックの大きさ */
private val STRIP_MARK_INSET = 3.dp
private val STRIP_MARK = 16.dp
private val STRIP_MARK_RING = 1.5.dp
private val STRIP_MARK_CHECK = 9.dp
/** 列の取込済：写真にかぶせる黒の濃さと、中央のチェックの大きさ */
private const val STRIP_IMPORTED_DIM = 0.6f
private val STRIP_IMPORTED_CHECK = 20.dp
/** 右下の選択のトグル・取込済の印の直径、トグルの白い縁の太さ、中のチェックの大きさ */
private val TOGGLE = 56.dp
private val TOGGLE_RING = 2.5.dp
private val TOGGLE_CHECK = 26.dp

/**
 * 選択のトグル（56dp の丸）。未選択は白の枠、選択中はアクセントの丸に白のチェック。文字は付けない。
 * 一覧の選択の印と同じく、丸の色を動かし、チェックは少し小さいところから出す（F-14。MASTER 3.7）
 */
@Composable
private fun SelectToggle(checked: Boolean, onToggle: () -> Unit) {
    val colors = LtTheme.colors
    val description = stringResource(R.string.cd_viewer_select)
    val fill = animatedColor(if (checked) colors.accent else colors.viewerToggleIdle, "toggleFill")
    // 選択中は縁も丸と同じ色にして、縁のない丸に見せる
    val ring = animatedColor(if (checked) colors.accent else colors.onViewer, "toggleRing")
    Box(
        Modifier
            .size(TOGGLE)
            .clip(CircleShape)
            .background(fill)
            .border(TOGGLE_RING, ring, CircleShape)
            .toggleable(checked, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        RevealCheck(checked, TOGGLE_CHECK)
    }
}

/** 取込済の印（56dp の緑の丸に白のチェック）。押せない。読み上げは「取込済」 */
@Composable
private fun ImportedMark() {
    val description = stringResource(R.string.import_badge_imported)
    Box(
        Modifier.size(TOGGLE).clip(CircleShape).background(LtTheme.colors.importedMark).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_check), null, Modifier.size(TOGGLE_CHECK), tint = LtTheme.colors.onAccent)
    }
}

@Composable
private fun StatusLabel(text: String) {
    Box(Modifier.heightIn(min = TOGGLE), contentAlignment = Alignment.Center) {
        Text(text, style = LtTheme.typography.label, color = LtTheme.colors.onViewerMuted)
    }
}

/** 黒地のあいだは、ステータスバーとナビゲーションバーのアイコンを白にする（閉じたら戻す） */
@Composable
private fun DarkSystemBars() {
    val view = LocalView.current
    val window = remember(view) { view.context.findActivity()?.window } ?: return
    DisposableEffect(window) {
        val controller = WindowCompat.getInsetsController(window, view)
        val status = controller.isAppearanceLightStatusBars
        val nav = controller.isAppearanceLightNavigationBars
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        onDispose {
            controller.isAppearanceLightStatusBars = status
            controller.isAppearanceLightNavigationBars = nav
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
