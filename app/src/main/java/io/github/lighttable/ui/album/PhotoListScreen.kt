package io.github.lighttable.ui.album

import androidx.compose.foundation.layout.widthIn
import io.github.lighttable.ui.components.ErrorNotice
import io.github.lighttable.ui.components.ErrorMessage
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.ui.format.formatDuration
import android.app.Activity
import android.content.res.Configuration
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.lighttable.R
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.data.media.MediaStoreSource
import io.github.lighttable.importer.ConflictPolicy
import io.github.lighttable.manage.PhotoMover
import io.github.lighttable.manage.SelectionActions
import io.github.lighttable.ui.appContainer
import io.github.lighttable.ui.components.AllowRotation
import io.github.lighttable.ui.components.pairBadgeLabel
import io.github.lighttable.ui.components.CenteredRow
import io.github.lighttable.ui.components.CollapsingHeaderColumn
import io.github.lighttable.ui.components.DragSelectStart
import io.github.lighttable.ui.components.EmptyState
import io.github.lighttable.ui.components.PinnedDayTuck
import io.github.lighttable.ui.components.SectionHeaderDefaults
import io.github.lighttable.ui.components.dayKey
import io.github.lighttable.ui.components.pinnedDay
import io.github.lighttable.ui.components.pinnedDayBottom
import io.github.lighttable.ui.components.pinnedDayLine
import io.github.lighttable.ui.components.pinnedDayRoom
import io.github.lighttable.ui.components.withPinnedDay
import io.github.lighttable.ui.components.LtButtonSize
import io.github.lighttable.ui.components.LtPrimaryButton
import io.github.lighttable.ui.components.FastScroller
import io.github.lighttable.ui.components.FitText
import io.github.lighttable.ui.components.FitThumb
import io.github.lighttable.ui.components.HideSystemBars
import io.github.lighttable.ui.components.LtActionBar
import io.github.lighttable.ui.components.LtActionBarHeight
import io.github.lighttable.ui.components.LtActionButton
import io.github.lighttable.ui.components.LtIconButton
import io.github.lighttable.ui.components.LtSubHeader
import io.github.lighttable.ui.components.LtTextFieldDialog
import io.github.lighttable.ui.components.DaySelectHeader
import io.github.lighttable.ui.components.rememberDayHeadings
import io.github.lighttable.ui.components.TagSheet
import io.github.lighttable.ui.components.dragSelect
import io.github.lighttable.ui.components.rememberCollapsingHeaderState
import io.github.lighttable.ui.components.thumbSource
import io.github.lighttable.ui.format.folderTitle
import io.github.lighttable.ui.format.formatCoordinates
import io.github.lighttable.ui.format.formatCount
import io.github.lighttable.ui.format.rememberPhotoLabel
import io.github.lighttable.ui.gallery.GalleryContent
import io.github.lighttable.ui.navigation.SourceKind
import io.github.lighttable.ui.components.GeoSheet
import io.github.lighttable.ui.components.OpenDocumentInDownloads
import io.github.lighttable.ui.components.GeoSheetState
import io.github.lighttable.ui.navigation.sharedPhoto
import io.github.lighttable.ui.theme.GridColumns
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.viewer.shareFiles
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.semantics.heading
import io.github.lighttable.ui.components.LtAccentTextButton
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import io.github.lighttable.ui.navigation.LocalViewerBackdrop
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.lighttable.ui.components.canScroll

/**
 * 写真一覧（design/screens/05_album_grid.png）。アルバム・タグ・カメラ共通。
 * - グリッド／ギャラリー（ギャラリーは M7）、比率そのまま／正方形、列数はスマホ 2〜6、大画面は窓の大きさから（ピンチ。SPEC 4.10）
 * - 長押しで選択モード（グリッドとギャラリー）。選んだ写真を共有・タグ・アルバムに移す・削除（SPEC 4.3.5）
 * - カメラの一覧の選択中は、位置ログ（タイムライン）から位置を付けられる（SPEC 8）
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoListScreen(
    kind: SourceKind,
    id: String,
    onBack: () -> Unit,
    /** 写真を開く。stillsOnly はギャラリーから開いたとき（ビューアも静止画だけにする） */
    onOpen: (photoId: Long, stillsOnly: Boolean) -> Unit,
    /** ビューアで最後に見ていた写真。グリッドをその写真が見える位置にする */
    returnTo: Long? = null,
    /** アルバムが空のときのボタン：インポートを開く */
    onImport: () -> Unit = {},
    /** タグに写真がないときのボタン：タグを付ける写真を選ぶ */
    onPickPhotos: () -> Unit = {},
) {
    val container = appContainer()
    val vm = viewModel(key = "$kind/$id") { PhotoListViewModel(container, kind, id) }
    val title by vm.title.collectAsStateWithLifecycle()
    val cameraNames by vm.cameraNames.collectAsStateWithLifecycle()
    val placeResolved by vm.placeResolved.collectAsStateWithLifecycle()
    // 地図から開いた場所で、地名が引けなかったときは、緯度・経度を等幅で出す（SPEC 8.7）
    val coordinates = vm.placeCenter?.takeIf { title == null && placeResolved }?.let { (lat, lon) -> formatCoordinates(lat, lon) }
    // 読み込み中は空。カメラで機種が本当に分からないときだけ「不明なカメラ」
    val name = title?.let { if (kind == SourceKind.Album) folderTitle(it) else it } ?: coordinates ?: if (vm.unknownCamera) stringResource(R.string.camera_unknown) else ""
    val photos by vm.photos.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var view by rememberSaveable { mutableIntStateOf(0) }
    // ビューアで最後に見ていた写真へのスクロールは 1 回だけ。戻ったときに出ているグリッドかギャラリーが使う（G-3）
    val returnScroll = remember { ReturnScroll(returnTo) }
    var tagSheet by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<SelectSheet?>(null) }
    val moving by vm.moving.collectAsStateWithLifecycle()
    val selectionFiles by vm.selectionFiles.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val moveFailed = stringResource(R.string.move_failed)
    val invalidFolder = stringResource(R.string.destination_invalid)

    // アルバムに移す：名前が重なれば先に聞き、ほかのアプリのファイルは端末の確認を 1 回通してから移す
    var conflict by remember { mutableStateOf<PhotoMover.Prepared?>(null) }
    var waitingWrite by remember { mutableStateOf<Pair<PhotoMover.Prepared, ConflictPolicy>?>(null) }
    // 移すのは画面を閉じても最後まで走る（G-2）。移せなかった写真は一覧の下に知らせる。
    // 画面をもう閉じていて出す所がないときだけ、アプリの context で短い知らせ（Toast）を出す
    val appContext = context.applicationContext
    val runMove: (PhotoMover.Prepared, ConflictPolicy) -> Unit = { prepared, policy ->
        val expected = if (policy == ConflictPolicy.Skip) prepared.groups.size - prepared.clashes else prepared.groups.size
        vm.move(prepared, policy) { moved ->
            if (moved < expected && !vm.showMoveFailed()) Toast.makeText(appContext, moveFailed, Toast.LENGTH_SHORT).show()
        }
    }
    val writeRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val w = waitingWrite
        waitingWrite = null
        if (r.resultCode == Activity.RESULT_OK && w != null) runMove(w.first, w.second)
    }
    val proceedMove: (PhotoMover.Prepared, ConflictPolicy) -> Unit = { prepared, policy ->
        if (prepared.foreign.isEmpty()) {
            runMove(prepared, policy)
        } else if (prepared.foreign.size <= REQUEST_MAX_FILES) {
            // 端末の確認は 1 回に 2,000 ファイルまで（超えると落ちる。G-5）。確認はメインのスレッドの外で作る
            waitingWrite = prepared to policy
            scope.launch {
                val request = withContext(Dispatchers.IO) { MediaStore.createWriteRequest(context.contentResolver, prepared.foreign) }
                writeRequest.launch(IntentSenderRequest.Builder(request.intentSender).build())
            }
        }
    }
    val startMove: (suspend () -> PhotoMover.Prepared?) -> Unit = { prepare ->
        sheet = null
        scope.launch {
            val prepared = prepare() ?: return@launch
            if (prepared.groups.isEmpty()) return@launch
            if (prepared.clashes > 0) conflict = prepared else proceedMove(prepared, ConflictPolicy.KeepBoth)
        }
    }

    // ゴミ箱に移す：組を含むときは先にシートで選び、端末の確認ダイアログは 1 回にまとめる
    val trash = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) vm.afterTrash()
    }
    val moveToTrash: (List<PhotoEntity>) -> Unit = { files ->
        sheet = null
        // ファイルが 1 つもなければ何もしない（空の一覧では端末の確認を作れずに落ちる。G-1）。
        // 端末の確認は 1 回に 2,000 ファイルまで（超えると落ちる。G-5）。確認はメインのスレッドの外で作る
        if (files.isNotEmpty() && files.size <= REQUEST_MAX_FILES) {
            scope.launch {
                val request = withContext(Dispatchers.IO) {
                    MediaStore.createTrashRequest(context.contentResolver, files.map { MediaStoreSource.contentUri(it.mediaKind, it.mediaStoreId) }, true)
                }
                trash.launch(IntentSenderRequest.Builder(request.intentSender).build())
            }
        }
    }
    val onDelete: () -> Unit = {
        scope.launch {
            // 選んだ写真がすべてよそで消されていると、組のファイルは空になる
            val groups = vm.selectedGroups().filter { it.isNotEmpty() }
            if (groups.isEmpty() || groups.sumOf { it.size } > REQUEST_MAX_FILES) return@launch
            val choices = SelectionActions.deleteChoices(groups) { it.fileKind }
            if (choices.isEmpty()) moveToTrash(groups.flatten()) else sheet = SelectSheet.Delete(groups.size, choices)
        }
    }

    // 位置を付ける：タイムラインを読んで照合し、ほかのアプリのファイルは端末の確認を 1 回通してから書く
    val geoSheet by vm.geoSheet.collectAsStateWithLifecycle()
    val geoWritten by vm.geoWritten.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val geoWriteRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val plan = vm.waitingGeo
        vm.waitingGeo = null
        if (r.resultCode == Activity.RESULT_OK && plan != null) vm.runGeo(plan) else vm.geoSheet.value = GeoSheetState.Choose()
    }
    val pickTimeline = rememberLauncherForActivityResult(OpenDocumentInDownloads()) { uri ->
        if (uri != null) vm.startGeo(uri)
    }
    // 照合を終えたら書く。照合している間の「中止」は vm が取り消し、知らせは来ない（E-2）
    val geoPrep by vm.geoPrep.collectAsStateWithLifecycle()
    LaunchedEffect(geoPrep) {
        val prep = geoPrep ?: return@LaunchedEffect
        val plan = prep.plan
        // 端末の確認はメインのスレッドの外で作る（K-15）。作っている間の「中止」や画面の作り直しでは、ここが取り消されて確認は出ない
        // （作り直しなら知らせが残っているので、新しい画面が作り直す）。知らせを消すのは作り終えてから
        val request = plan.foreign.takeIf { it.isNotEmpty() && it.size <= REQUEST_MAX_FILES }?.let { foreign ->
            withContext(Dispatchers.IO) { MediaStore.createWriteRequest(context.contentResolver, foreign) }
        }
        // 作り終えたのと同時に「中止」を押したとき（取り消しが届く前）も出さない
        if (vm.geoPrep.value !== prep) return@LaunchedEffect
        vm.geoPrepHandled()
        when {
            plan.foreign.isEmpty() -> vm.runGeo(plan)
            // 端末の確認は 1 回に 2,000 ファイルまで（超えると落ちる）。ショットの版が多くて押したあとに超えたときは書かない（G-19）
            request == null -> vm.geoSheet.value = GeoSheetState.Choose()
            else -> {
                vm.waitingGeo = plan
                geoWriteRequest.launch(IntentSenderRequest.Builder(request.intentSender).build())
            }
        }
    }

    BackHandler(selection != null) { vm.clearSelection() }
    // 選択中に一覧から外れた写真は、選択から外す（見えない写真に操作が効かないように。G-1）
    LaunchedEffect(photos) { photos?.let(vm::pruneSelection) }

    // 静止画が 1 枚もなければ（動画だけのアルバムなど）、ギャラリーには並べるものがないので、切り替えを出さずグリッドにする（K-12）
    val galleryAvailable = remember(photos) { photos?.let { galleryPhotos(it).isNotEmpty() } }
    LaunchedEffect(galleryAvailable) { if (galleryAvailable == false) view = 0 }

    // ギャラリーのあいだは、スマートフォンでも縦横を切り替える。横では写真集を横に並べる（SPEC 4.4・4.9）
    AllowRotation(view == 1)
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val spread = landscape && view == 1
    // スマホの横のギャラリーは全画面。大画面の横では、横が普段の持ち方なので、ヘッダーとシステムのバーを出したままにし、
    // 横のままグリッドへ切り替えられるようにする（SPEC 4.10）
    val immersive = spread && !LtTheme.window.isLarge
    val density = LocalDensity.current
    // 横のギャラリーで、写真の上に重ねる選択中のヘッダーの高さ（px）と、消えていくあいだに出す選択
    var selectionHeaderPx by remember { mutableIntStateOf(0) }
    var lastSelection by remember { mutableStateOf<Set<Long>?>(null) }
    selection?.let { lastSelection = it }
    // スマホの横のギャラリーは全画面：ヘッダー（戻る・表示の切り替え・選択）を出さず、システムのバーも隠す。
    // 戻るのは端からの戻るジェスチャー、グリッドへは縦に戻してから（2026-11-19 に利用者が決めた）
    HideSystemBars(immersive)

    // ヘッダー（グリッド ⇄ ギャラリーの切り替えを含む）は、どちらの表示でも同じ場所に置く（切り替えても動かない）。
    // 入れ替わるのは下の中身だけ（クロスフェード）。ギャラリーでは名前を冒頭に大きく出すので、ヘッダーの名前は薄くして消す
    val titleAlpha by animateFloatAsState(if (view == 0) 1f else 0f, tween(LtMotion.STANDARD), label = "title")
    val sel = selection
    val list = photos
    val header = rememberCollapsingHeaderState()
    // 選択していないときのヘッダーの高さ（px）。選択中のヘッダーをこの高さにそろえる
    var headerHeight by remember { mutableIntStateOf(0) }
    val gridState = rememberLazyGridState()
    val galleryState = rememberLazyListState()
    // 選び始めたら、ヘッダー（選んだ枚数と操作）を出し、選んでいるあいだは避けずに上に留める。
    // ヘッダーが出るぶんだけ一覧を進め、写真が画面の上で動かないようにする（長押しした写真がずれないように）
    // 横のギャラリーでは、写真の大きさを画面の高さから決めるので、ヘッダーは避けずに出したままにする
    // （避けると高さが変わり、スクロールのたびに写真の大きさが変わる）
    LaunchedEffect(spread) {
        if (spread) header.expand()
    }
    LaunchedEffect(sel != null) {
        if (sel != null) header.expand { d -> if (view == 0) gridState.dispatchRawDelta(d) else galleryState.dispatchRawDelta(d) }
    }
    // 画面の見た目を写しておき、写真を開くときに絵にしてビューアの下に敷く（上下のスワイプで閉じるとき、うっすら見せる）
    val backdrop = LocalViewerBackdrop.current
    // 一覧がいちばん上の画面に戻ったら（閉じる動きが終わって RESUMED になったら）、写した絵は捨てる。
    // 時間で捨てると、閉じてすぐに次の写真を開いたとき、新しく写した絵まで捨ててしまっていた（2026-11-14）。
    // 戻るジェスチャーを途中でやめたときも、一覧は RESUMED にならないので捨てない
    LifecycleResumeEffect(backdrop) {
        backdrop.image = null
        onPauseOrDispose {}
    }
    val shot = rememberGraphicsLayer()
    val open: (Long, Boolean) -> Unit = { photoId, stills ->
        scope.launch { runCatching { backdrop.image = shot.toImageBitmap() } }
        onOpen(photoId, stills)
    }
    val selectionHeader: @Composable (Set<Long>?) -> Unit = { s ->
        // 選択中：左に「すべて選択」（すべて選んでいれば「選択解除」）、中央に枚数、右に選択をやめる ×。
        // ヘッダーの高さは、選択していないときに測った高さ（px）にぴったりそろえる。
        // 1px でも違うと、選び始めたときに一覧が上下に動く（端末の画面の密度によっては、もっと大きくずれる）
        val shownIds = list.orEmpty().let { l -> if (view == 1) galleryPhotos(l) else l }.map { it.id }
        val all = shownIds.isNotEmpty() && s != null && s.containsAll(shownIds)
        Box(
            Modifier.fillMaxWidth().layout { measurable, constraints ->
                val h = headerHeight.takeIf { it > 0 }
                val p = measurable.measure(if (h == null) constraints else constraints.copy(minHeight = h, maxHeight = h))
                layout(p.width, h ?: p.height) { p.place(0, 0) }
            },
        ) {
            // 文字を大きくしたときは、左右のボタンを切らずに、中央の枚数を短い言い方にし、それでも入らなければ「…」で縮める（CenteredRow・FitText）
            CenteredRow(
                Modifier.fillMaxWidth().padding(start = SELECTION_HEADER_START, top = SELECTION_HEADER_TOP, end = SELECTION_HEADER_END, bottom = SELECTION_HEADER_BOTTOM).align(Alignment.Center),
                start = {
                    LtAccentTextButton(
                        stringResource(if (all) R.string.import_deselect_all else R.string.import_select_all),
                        { if (all) vm.setSelection(emptySet()) else vm.selectAll(shownIds) },
                    )
                },
                end = { LtIconButton(R.drawable.ic_close, stringResource(R.string.cd_close_selection), vm::clearSelection) },
            ) {
                FitText(
                    pluralStringResource(R.plurals.album_selected, s?.size ?: 0, formatCount(s?.size ?: 0)),
                    pluralStringResource(R.plurals.selected_short, s?.size ?: 0, formatCount(s?.size ?: 0)),
                    Modifier.semantics(mergeDescendants = true) { heading() },
                    style = LtTheme.typography.listTitle,
                    color = LtTheme.colors.ink,
                )
            }
        }
    }
    Column(
        Modifier.fillMaxSize().drawWithContent {
            shot.record { this@drawWithContent.drawContent() }
            drawLayer(shot)
        },
    ) {
    // グリッドでは、ステータスバーの下を地の色のまま残し、そのすぐ下に日付を留める（2026-12-29 に利用者が決めた）。
    // ビューアがバーを隠しているあいだも空けておく（閉じるときに一覧がずれないように）。
    // ギャラリーでは、バーの分はヘッダーの中に置く。ヘッダーが避けると、写真がステータスバーの下を流れる
    val solidStatusBar = view == 0
    if (solidStatusBar) Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBarsIgnoringVisibility))
    CollapsingHeaderColumn(
        Modifier.weight(1f),
        header, collapsible = sel == null && !spread,
        // 写真が少なく一覧がスクロールできないときは、ヘッダーを畳まない（I-17）
        canScroll = { if (view == 0) gridState.canScroll() else galleryState.canScroll() },
        header = {
        // スマホの横のギャラリーでは、ここにはヘッダーを置かない（選択中のヘッダーは写真の上に重ねる。下の selectionOverlay）。
        // 大画面の横では、縦と同じくヘッダーを出し、選択中はヘッダーと入れ替える
        if (immersive) return@CollapsingHeaderColumn
        if (!solidStatusBar) Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
        // 横向きでは、カメラの穴や横のナビゲーションバーにボタンが重ならないようにする（縦では 0）
        Crossfade(sel == null, Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)), animationSpec = tween(LtMotion.STANDARD), label = "header") { normal ->
        if (normal) {
            LtSubHeader(
                name,
                modifier = Modifier.onSizeChanged { headerHeight = it.height },
                titleStyle = if (coordinates != null) LtTheme.typography.titleMono else LtTheme.typography.screenTitle,
                onBack = onBack,
                subtitle = photos?.let { pluralStringResource(R.plurals.photo_count, it.size, formatCount(it.size)) } ?: "",
                titleAlpha = titleAlpha,
            ) {
                // 写真が 1 枚もなければ、押しても何も起きない操作は出さない
                if (photos?.isEmpty() == true) return@LtSubHeader
                // 表示の操作はヘッダーの右に 1 列で並べる：比率（グリッドだけ）、グリッド ⇄ ギャラリー、選択。
                // 比率は左端に置き、ギャラリーで消えても、ほかの 2 つの場所は変わらない
                AnimatedVisibility(view == 0, enter = fadeIn(tween(LtMotion.STANDARD)) + expandHorizontally(), exit = fadeOut(tween(LtMotion.EXIT)) + shrinkHorizontally()) {
                    // 比率そのまま／正方形（文字は出さず、アイコンで今の表示を示す）
                    LtIconButton(
                        if (settings.fitThumbnails) R.drawable.ic_aspect else R.drawable.ic_aspect_square,
                        stringResource(if (settings.fitThumbnails) R.string.album_aspect_fit else R.string.album_aspect_square),
                        vm::toggleFit,
                    )
                }
                // 押すと切り替わる先の形のアイコン。選択中はヘッダーが選択のものに替わるので出ない（選んだまま切り替えることはない。SPEC 4.3.5）
                if (galleryAvailable != false) {
                    LtIconButton(
                        if (view == 0) R.drawable.ic_view_gallery else R.drawable.ic_view_grid,
                        stringResource(if (view == 0) R.string.cd_view_gallery else R.string.cd_view_grid),
                        { view = 1 - view },
                    )
                }
                LtIconButton(R.drawable.ic_select, stringResource(R.string.cd_select_mode), vm::enterSelection)
            }
        } else {
            // 選択をやめて消えていくあいだも、選んでいた枚数のまま出す（0 枚に変わらないように）
            selectionHeader(sel ?: lastSelection)
        }
        }
        Spacer(Modifier.height(HEADER_GAP))
    }) {
        // 選択中の操作バーは、一覧の上に重ねる（一覧の高さを変えない）。一覧が短くなると、長押しした下の端の写真を
        // 見せるために一覧が勝手に流れていたため（2026-11-14）。重なる分は、一覧の下の余白で空ける
        // エラーの帯も同じく重ねる（一覧の写真を動かさない）
        var noticeHeight by remember { mutableIntStateOf(0) }
        val barSpace = (if (sel != null) LtActionBarHeight else 0.dp) + with(density) { noticeHeight.toDp() }
        Box(Modifier.weight(1f)) {
        Crossfade(view, Modifier.fillMaxSize(), animationSpec = tween(LtMotion.STANDARD, easing = LtMotion.standardEasing), label = "view") { shown ->
            if (list != null && list.isEmpty() && kind == SourceKind.Album) {
                // 空のアルバム：文は出さず、インポートへ進むボタンだけ（カメラ・場所は、写真があるときだけ開けるので何も出さない）
                EmptyState {
                    LtPrimaryButton(stringResource(R.string.sd_card_import), onImport, size = LtButtonSize.Small)
                }
            } else if (list != null && list.isEmpty() && kind == SourceKind.Tag) {
                // まだ写真のないタグ：写真を選んでタグを付ける（2026-12-29 に利用者が決めた。前は真っ白だった）
                EmptyState {
                    LtPrimaryButton(stringResource(R.string.tag_pick_photos), { vm.awaitFirstPhotos(); onPickPhotos() }, size = LtButtonSize.Small)
                }
            } else if (shown == 1) {
                if (list != null) {
                    GalleryContent(
                        name, list,
                        cameraNames = cameraNames,
                        listState = galleryState,
                        bottomSpace = barSpace,
                        topSpace = if (immersive && sel != null) with(density) { selectionHeaderPx.toDp() } else 0.dp,
                        onOpen = { open(it.id, true) },
                        modifier = Modifier.fillMaxSize(),
                        selection = selection,
                        onLongPress = { p -> if (selection == null) vm.startSelection(p.id) else vm.toggleSelection(p.id) },
                        onToggle = { p -> vm.toggleSelection(p.id) },
                        onToggleDay = vm::toggleDay,
                        horizontal = landscape,
                        fullscreen = immersive,
                        returnScroll = returnScroll,
                        lastVisible = { vm.galleryVisibleItems },
                        onVisible = { vm.galleryVisibleItems = it },
                    )
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    if (list != null) {
                        PhotoGrid(
                            vm = vm,
                            gridState = gridState,
                            bottomSpace = barSpace,
                            photos = list,
                            step = settings.gridStep,
                            fit = settings.fitThumbnails,
                            selection = selection,
                            onOpen = { open(it, false) },
                            returnScroll = returnScroll,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        // 横のギャラリーでは、写真が上下を空ける動き（GalleryContent）と同じ動きで、下からすべり込ませる
        val barEnter = if (spread) fadeIn(tween(LtMotion.STANDARD)) + slideInVertically(tween(LtMotion.STANDARD, easing = LtMotion.standardEasing)) { it } else fadeIn(tween(LtMotion.STANDARD)) + expandVertically()
        val barExit = if (spread) fadeOut(tween(LtMotion.STANDARD)) + slideOutVertically(tween(LtMotion.STANDARD, easing = LtMotion.standardEasing)) { it } else fadeOut(tween(LtMotion.EXIT)) + shrinkVertically()
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        // 移せなかった写真などの知らせ。「閉じる」を押すまで残す。選択中は操作バーのすぐ上に出す
        Box(
            Modifier
                .then(if (LtTheme.window.isLarge) Modifier.widthIn(max = LtTheme.window.actionBarMaxWidth) else Modifier)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .onSizeChanged { noticeHeight = it.height },
        ) {
            ErrorNotice(notice?.let { n -> ErrorMessage(stringResource(n.text), stringResource(R.string.import_close)) { vm.notice.value = null } })
        }
        // 操作バーがないあいだは、帯をナビゲーションバーの上に置く
        androidx.compose.animation.AnimatedVisibility(sel == null, enter = barEnter, exit = barExit) { Spacer(Modifier.navigationBarsPadding()) }
        androidx.compose.animation.AnimatedVisibility(sel != null, enter = barEnter, exit = barExit) {
            // 移しているあいだは押せない（同じ写真をもう一度移したり、削除したりしないように。G-2）
            val any = !sel.isNullOrEmpty() && !moving
            // 一度に渡せる数を超えたら、共有・削除・移す・位置を付けるを灰色にする（G-5・G-19）。
            // 押すと、端末の標準の短い知らせ（Toast）で上限を伝える（2026-12-29 に利用者が決めた。前は何も出さなかった）
            val n = sel?.size ?: 0
            val shareOk = any && canShare(n)
            val sendOk = any && canSendAtOnce(n, selectionFiles)
            val shareLimit = stringResource(R.string.share_limit, formatCount(SHARE_MAX_PHOTOS))
            val photoLimit = stringResource(R.string.bulk_limit_photos, formatCount(BULK_MAX_PHOTOS))
            val fileLimit = stringResource(R.string.bulk_limit_files, formatCount(REQUEST_MAX_FILES))
            // 続けて押したときに、前の知らせの後ろに並ばないよう差し替える
            var limitToast by remember { mutableStateOf<Toast?>(null) }
            val sayLimit: (String) -> Unit = { text ->
                limitToast?.cancel()
                limitToast = Toast.makeText(appContext, text, Toast.LENGTH_SHORT).also { it.show() }
            }
            val shareBlocked = if (any && !shareOk) ({ sayLimit(shareLimit) }) else null
            val sendBlocked = if (any && !sendOk) ({ sayLimit(if (n > BULK_MAX_PHOTOS) photoLimit else fileLimit) }) else null
            LtActionBar(Modifier.background(LtTheme.colors.background).navigationBarsPadding().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
                LtActionButton(R.drawable.ic_share, stringResource(R.string.cd_share), { scope.launch { shareFiles(context, vm.selectedShareTargets()) } }, enabled = shareOk, onBlocked = shareBlocked)
                LtActionButton(R.drawable.ic_tag, stringResource(R.string.cd_tag), { tagSheet = true }, enabled = any)
                LtActionButton(
                    R.drawable.ic_move,
                    stringResource(R.string.cd_move),
                    {
                        scope.launch {
                            val groups = vm.selectedGroups()
                            if (groups.sumOf { it.size } <= REQUEST_MAX_FILES) sheet = SelectSheet.Move(groups.size, groups.sumOf { it.size })
                        }
                    },
                    enabled = sendOk,
                    onBlocked = sendBlocked,
                )
                // 位置を付けるのは、カメラの一覧だけ（GPS のないカメラの写真に付ける。SPEC 8）
                if (kind == SourceKind.Camera) LtActionButton(R.drawable.ic_pin, stringResource(R.string.cd_geo), vm::openGeo, enabled = any && canAddLocation(n, selectionFiles), onBlocked = sendBlocked)
                LtActionButton(R.drawable.ic_trash, stringResource(R.string.cd_delete), onDelete, enabled = sendOk, onBlocked = sendBlocked)
            }
        }
        }
        // selectionOverlay：横のギャラリーの選択中のヘッダーは、写真の上に重ねて上からすべり込ませる。
        // 写真は同じ動きで上を空ける（GalleryContent の topSpace）。前はヘッダーで一覧の高さを変えていたので、
        // 選び始めたとき・やめたときに、写真が 1 コマで跳んで大きさが変わっていた
        androidx.compose.animation.AnimatedVisibility(
            immersive && sel != null,
            Modifier.align(Alignment.TopCenter),
            enter = fadeIn(tween(LtMotion.STANDARD)) + slideInVertically(tween(LtMotion.STANDARD, easing = LtMotion.standardEasing)) { -it },
            exit = fadeOut(tween(LtMotion.STANDARD)) + slideOutVertically(tween(LtMotion.STANDARD, easing = LtMotion.standardEasing)) { -it },
        ) {
            Column(
                Modifier.fillMaxWidth().background(LtTheme.colors.background)
                    .onSizeChanged { selectionHeaderPx = it.height }
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            ) {
                // 消えていくあいだも、選んでいた枚数のまま出す（0 枚に変わらないように）
                selectionHeader(lastSelection)
                Spacer(Modifier.height(HEADER_GAP))
            }
        }
        }
    }
    }

    if (tagSheet && selection != null) {
        // シートの中身は、開いているあいだだけ購読する（選択が変わるたびに問い合わせを作り直さない。G-7）
        val allTags by vm.allTags.collectAsStateWithLifecycle()
        val nearTags by vm.nearTags.collectAsStateWithLifecycle()
        val onSelection by vm.tagsOnSelection.collectAsStateWithLifecycle()
        TagSheet(allTags, nearTags, onSelection, onToggle = vm::toggleTag, onCreate = vm::createTag, onDismiss = { tagSheet = false })
    }
    when (val s = sheet) {
        is SelectSheet.Move -> {
            // 移す先の候補を読み終えてからシートを出す（読み込み中は null。I-36）。
            // 閉じるまで購読を続ける（ほかのアプリから戻ったときに、null に戻ってシートが出直さないように）
            val moveTargets by vm.moveTargets.collectAsState()
            moveTargets?.let { targets ->
                MoveSheet(
                    targets, s.photos, s.files, vm::albumHead,
                    onPick = { a -> startMove { vm.prepareMove(a.id) } },
                    onNewFolder = { sheet = SelectSheet.NewFolder },
                    onDismiss = { sheet = null },
                )
            }
        }
        is SelectSheet.Delete -> MultiDeleteSheet(s.photos, s.choices, onChoose = moveToTrash, onDismiss = { sheet = null })
        SelectSheet.NewFolder -> LtTextFieldDialog(
            title = stringResource(R.string.move_new_folder),
            confirmLabel = stringResource(R.string.action_create),
            initial = "",
            label = stringResource(R.string.move_new_folder_label),
            onConfirm = { name -> vm.moveFolder(name)?.let { dest -> startMove { vm.prepareMove(dest) }; null } ?: invalidFolder },
            onDismiss = { if (sheet == SelectSheet.NewFolder) sheet = null },
        )
        null -> Unit
    }
    geoSheet?.let { state ->
        val n = selection?.size ?: 0
        GeoSheet(
            title = if (state == GeoSheetState.Done) pluralStringResource(R.plurals.geo_done, geoWritten, formatCount(geoWritten))
            else pluralStringResource(R.plurals.geo_sheet_title, n, formatCount(n)),
            state = state,
            onPickFile = { pickTimeline.launch(arrayOf("application/json", "text/*", "application/octet-stream")) },
            onDismiss = vm::closeGeo,
        )
    }
    conflict?.let { prepared ->
        MoveConflictDialog(prepared.clashes, onPolicy = { policy -> conflict = null; proceedMove(prepared, policy) }, onDismiss = { conflict = null })
    }
}

// ヘッダーの寸法（役割の合うトークンがないので、画面の中の値。G-11）
/**
 * 選択中のヘッダーの余白。左は「すべて選択」の文字の見た目の左端を、日付の見出しの文字の左端（16.4）にそろえる。
 * ボタンの左右の余白 8 と、かなの字の左の空き（約 0.75）を引いて 7.25（2026-11-14）
 */
private val SELECTION_HEADER_START = 7.25.dp
private val SELECTION_HEADER_TOP = 12.dp
private val SELECTION_HEADER_END = 4.dp
private val SELECTION_HEADER_BOTTOM = 4.dp

/** ヘッダーと一覧の間（横のギャラリーで写真に重ねる選択中のヘッダーも同じ） */
private val HEADER_GAP = 4.dp

/** 選択中に開くシート */
private sealed interface SelectSheet {
    data class Move(val photos: Int, val files: Int) : SelectSheet
    data class Delete(val photos: Int, val choices: List<SelectionActions.DeleteChoice<PhotoEntity>>) : SelectSheet
    data object NewFolder : SelectSheet
}

@Composable
private fun PhotoGrid(
    vm: PhotoListViewModel,
    gridState: LazyGridState,
    /** 下に重なる操作バーの分の余白 */
    bottomSpace: Dp,
    photos: List<PhotoEntity>,
    /** 列数の、標準からの段の差（設定） */
    step: Int,
    fit: Boolean,
    selection: Set<Long>?,
    onOpen: (Long) -> Unit,
    returnScroll: ReturnScroll,
    modifier: Modifier,
) {
    val sections = remember(photos) { vm.sections(photos) }
    val counts = remember(sections) { IntArray(sections.size) { sections[it].photos.size } }
    // 標準の列数は窓の大きさで決まる（スマホは 3 列。大画面は 1 枚が約 140dp になる列数。SPEC 4.10）。覚えるのは標準からの段の差
    val base = GridColumns.base(LtTheme.window, LtTheme.dimens.gridCellMax)
    val range = GridColumns.range(base)
    val columns = GridColumns.columns(base, step)
    // 表示中の列数。ピンチで変わり、ピンチが終わってから保存する。ピンチ以外で変わったとき（設定の読み直し、窓の大きさ）は、そのまま切り替える
    var cols by remember { mutableIntStateOf(columns) }
    LaunchedEffect(columns) { cols = columns }
    val order = remember(sections) { sections.flatMap { s -> s.photos.map { it.id } } }
    val selectLabel = stringResource(R.string.cd_viewer_select)
    // 読み上げの名前は撮影日時とファイル名（MASTER 8。G-12）
    val photoLabel = rememberPhotoLabel()
    // ビューアから戻ったとき、最後に見ていた写真が画面の外なら、その行が上から 2 行目に来るよう動かす（上に留まる日付の下から数えて）。
    // 最初の描画より前に動かすので、写真がビューアから一覧の位置へ戻る動きにも間に合う
    // （副作用を remember の中に置くのは、LaunchedEffect では 1 コマ遅れるため）
    // 戻り先は 1 回だけ使う（あとで一覧の中身が変わっても、前に見ていた写真の位置へ飛んで戻らない。G-3）
    @Suppress("RememberReturnType")
    remember(sections) {
        returnScroll.take(sections, vm.visibleItems)?.let { gridState.requestScrollToItem((it - cols).coerceAtLeast(0), -vm.pinnedDayHeight) }
    }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val gap = if (fit) LtTheme.dimens.gridGapFit else LtTheme.dimens.gridGapSquare
    val gapPx = with(density) { gap.toPx() }
    val rows = remember(counts) { GridRows(counts) }
    val tuckPx = with(density) { PinnedDayTuck.roundToPx() }
    // 上に留まった日付の、線までの高さ。列数が変わる動きでは、ここを拡大・縮小せずに、いつもの位置に出す
    val pinnedLine: () -> Float = { gridState.layoutInfo.visibleItemsInfo.pinnedDayLine(tuckPx.toFloat(), with(density) { SectionHeaderDefaults.LineBottom.toPx() }) }
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo }
            .collect { items ->
                if (items.isEmpty()) return@collect
                // 上に留まった日付の裏に隠れた写真は、見えていないと数える
                val top = items.pinnedDayBottom()
                val first = items.firstOrNull { it.offset.y + it.size.height > top } ?: items.first()
                vm.visibleItems = first.index..items.last().index
                items.pinnedDay()?.takeIf { it.size.height > tuckPx }?.let { vm.pinnedDayHeight = it.size.height - tuckPx }
            }
    }
    // 列数が変わるときは、直前の見た目を写した画像を上に重ね、指の下の写真を中心に拡大・縮小しながら薄くして消す。
    // 新しい列数のグリッドは、同じ倍率から等倍へ収まる（指の下の写真は、動きのあいだずっと重なったまま）。
    // グリッドは 1 つのまま列数だけを変えるので、作り直す手間がかからず、読み込んだ写真もそのまま残る
    val screen = rememberGraphicsLayer()
    var zoom by remember { mutableStateOf<ColumnZoom?>(null) }
    val stepLock = remember { Mutex() }
    // ピンチの中心の下にあった写真と、そのコマの中の縦の位置（このピンチのあいだ同じ写真を追いかける）
    var anchorIndex by remember { mutableIntStateOf(-1) }
    var anchorFy by remember { mutableFloatStateOf(0f) }
    // 1 本目の指で始まっていたスクロールの勢いを止める（残ると、列数を変えたあとに一気に流れる）
    val stopFling: () -> Unit = { scope.launch { gridState.stopScroll() } }
    val showColumns: (Int, Offset, IntSize, Boolean) -> Unit = { next, c, size, first ->
        if (first) {
            val hit = gridState.layoutInfo.visibleItemsInfo.filter { it.key is Long }.minByOrNull { distanceToItem(c, it) }
            anchorIndex = hit?.index ?: -1
            anchorFy = hit?.let { ((c.y - it.offset.y) / it.size.height).coerceIn(0f, 1f) } ?: 0f
        }
        scope.launch {
            stepLock.withLock {
                // 今の見た目（前の段の動きの途中なら、その途中の見た目）を写してから、列数を変える
                val image = screen.toImageBitmap()
                // 写した画像の中での、指の下の写真の四角（前の段の動きの途中なら、そのときの倍率がかかっている）
                val prev = zoom
                val from = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == anchorIndex }
                    ?.let { Rect(it.offset.toOffset(), it.size.toSize()) }
                    ?.let { r -> prev?.let { r.scaledAbout(it.gridScale(), it.pivot) } ?: r }
                val z = ColumnZoom(image, pinnedLine())
                zoom = z
                val before = cols
                cols = next
                gridState.stopScroll()
                // 指の下にあった写真の行の上端が、新しい列数でも同じ高さに来るよう、その行の先頭へスクロールする。
                // 先頭や末尾を越える分は、グリッドが端で止める
                if (anchorIndex >= 0) {
                    val cell = (size.width - (next - 1) * gapPx) / next
                    gridState.requestScrollToItem(rows.rowStart(next, anchorIndex), -(c.y - anchorFy * cell).roundToInt())
                }
                // 新しい列数で並べ直すコマは重いので、描き終わってから動かし始める（動きの始めが飛ばないように）。
                // 次の段もそれまで待たせる（次の段が写すのは、変わったあとの見た目）。待つあいだは、写した画像がそのまま全体を覆っている
                withFrameNanos {}
                withFrameNanos {}
                // 並べ直したあとの、同じ写真の四角。from を k 倍すると to に重なる中心で、拡大・縮小する
                val to = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == anchorIndex }
                    ?.let { Rect(it.offset.toOffset(), it.size.toSize()) }
                if (from != null && to != null && abs(to.width / from.width - 1f) > 0.01f) {
                    val k = to.width / from.width
                    z.aim(k, Offset((to.left - k * from.left) / (1 - k), (to.top - k * from.top) / (1 - k)))
                } else {
                    z.aim(before.toFloat() / next, c)
                }
                // 次の段が来たら、そちらに差し替わる（この動きは見えなくなる）
                launch {
                    z.progress.animateTo(1f, tween(GRID_ZOOM, easing = LtMotion.standardEasing))
                    if (zoom === z) zoom = null
                }
            }
        }
    }
    val headings = rememberDayHeadings(remember(sections) { sections.map { it.date } })
    // 早送りのつまみの横に出す日付（その位置の見出し）。撮影日の分からないまとまりでは出さない
    val starts = remember(sections, headings) {
        var index = 0
        sections.map { s -> (index to s.date?.let { headings.getValue(it).full }).also { index += 1 + s.photos.size } }
    }
    val labelAt: (Int) -> String? = { i -> starts.lastOrNull { it.first <= i }?.second }
    val background = LtTheme.colors.background
    Box(
        modifier
            // 列数はピンチが終わってから保存する
            .pinchSteps(cols, range.first, range.last, stopFling, showColumns, onEnd = { vm.setColumns(it, base) })
            // 拡大した画像が、上の見出しまではみ出さないように
            .clipToBounds()
            .drawWithContent {
                val z = zoom
                screen.record {
                    // 縮めたグリッドのまわりや、写す画像に透けるところが出ないよう、地を塗る
                    drawRect(background)
                    if (z == null) {
                        this@drawWithContent.drawContent()
                    } else {
                        val line = pinnedLine()
                        withTransform({ scale(z.gridScale(), z.gridScale(), z.pivot) }) { clipRect(top = line) { this@drawWithContent.drawContent() } }
                        withTransform({ scale(z.coverScale(), z.coverScale(), z.pivot) }) { clipRect(top = z.top) { drawImage(z.image, alpha = 1f - z.progress.value) } }
                        if (line > 0f) clipRect(bottom = line) { this@drawWithContent.drawContent() }
                    }
                }
                drawLayer(screen)
            },
    ) {
        LazyVerticalGrid(
            GridCells.Fixed(cols),
            Modifier
                .fillMaxSize()
                // 長押しで選び始め、そのままなぞると範囲を選ぶ
                .dragSelect(gridState, DragSelectStart.LongPress, itemOf = { it as? Long }, order = order, selected = selection.orEmpty(), onSelection = vm::setSelection)
                .pinnedDayRoom(),
            state = gridState,
            contentPadding = WindowInsets.navigationBars.asPaddingValues().withPinnedDay(bottomSpace),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            sections.forEach { s ->
                stickyHeader(key = dayKey(s.date)) {
                    // 撮影日の分からない写真（最後のまとまり）は、見出しを出さない。前の日の写真と同じ行に並ばないよう、行だけを改める
                    val date = s.date ?: return@stickyHeader
                    // 選択中は、日付の行の右端に、その日の写真をまとめて選ぶ・外すチェック（行のどこを押してもよい）
                    val ids = remember(s) { s.photos.map { it.id } }
                    DaySelectHeader(
                        day = headings.getValue(date),
                        allSelected = selection?.let { sel -> ids.all { it in sel } },
                        onToggle = { vm.toggleDay(ids) },
                        modifier = Modifier.animateItem(fadeInSpec = tween(LtMotion.STANDARD), placementSpec = null, fadeOutSpec = tween(LtMotion.EXIT)),
                    )
                }
                items(s.photos, key = { it.id }) { p ->
                    FitThumb(
                        modifier = Modifier
                            .animateItem(fadeInSpec = tween(LtMotion.STANDARD), placementSpec = null, fadeOutSpec = tween(LtMotion.EXIT))
                            .semantics {
                                onLongClick(selectLabel) {
                                    if (selection == null) vm.startSelection(p.id) else vm.toggleSelection(p.id)
                                    true
                                }
                            },
                        source = p.thumbSource(),
                        stack = if (p.pairKey != null) pairBadgeLabel(p.fileName) else null,
                        videoDuration = p.durationMs?.takeIf { p.mediaKind == MediaKind.Video }?.let { formatDuration(it) },
                        fit = fit,
                        label = photoLabel(p),
                        selected = selection?.let { p.id in it },
                        onClick = { if (selection != null) vm.toggleSelection(p.id) else onOpen(p.id) },
                        // 長押し（となぞり）はグリッドの dragSelect が受ける。読み上げでは「選択」の操作で同じことができる
                        imageModifier = Modifier.sharedPhoto(p.id),
                    )
                }
            }
        }
        FastScroller(gridState, labelAt)
    }
}

/**
 * 列数が変わるときの動き 1 回分。前の見た目を写した画像を、pivot を中心に 1 倍から scale 倍へ拡大・縮小しながら薄くする。
 * グリッドはその 1 / scale 倍から始めて等倍へ。倍率は progress に合わせて掛け算で進むので、2 つはいつも重なったまま動く
 * top は、写したときに上に留まっていた日付の線の高さ（ここより上は重ねない）
 */
@Stable
private class ColumnZoom(val image: ImageBitmap, val top: Float) {
    val progress = Animatable(0f)
    var scale = 1f
        private set
    var pivot = Offset.Zero
        private set

    /** 新しい列数で並べ直したあと、動かし始める前に決める */
    fun aim(scale: Float, pivot: Offset) {
        this.scale = scale
        this.pivot = pivot
    }

    fun coverScale(): Float = scale.pow(progress.value)
    fun gridScale(): Float = coverScale() / scale
}

/** 点 p を中心に s 倍した四角 */
private fun Rect.scaledAbout(s: Float, p: Offset) = Rect(p + (topLeft - p) * s, size * s)

/** 列数が変わるときの動きの長さ（ミリ秒） */
private const val GRID_ZOOM = 300

/** 点からコマの四角までの距離の 2 乗（中にあれば 0） */
private fun distanceToItem(p: Offset, item: LazyGridItemInfo): Float {
    val dx = maxOf(item.offset.x - p.x, 0f, p.x - (item.offset.x + item.size.width))
    val dy = maxOf(item.offset.y - p.y, 0f, p.y - (item.offset.y + item.size.height))
    return dx * dx + dy * dy
}
