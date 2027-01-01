package io.github.lighttable.ui.library

import io.github.lighttable.ui.components.LtMenuItem
import android.app.Activity
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceAtMost
import io.github.lighttable.ui.album.REQUEST_MAX_FILES
import io.github.lighttable.ui.components.LtDropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.lighttable.AppContainer
import io.github.lighttable.R
import io.github.lighttable.data.db.AlbumSummary
import io.github.lighttable.data.db.TagSummary
import io.github.lighttable.data.media.IndexState
import io.github.lighttable.data.media.MediaAccess
import io.github.lighttable.data.media.MediaPermission
import io.github.lighttable.data.repo.CameraSort
import io.github.lighttable.data.repo.TagRepository
import io.github.lighttable.ui.appContainer
import io.github.lighttable.ui.components.CollapsingHeaderColumn
import io.github.lighttable.ui.components.DelayedProgressBar
import io.github.lighttable.ui.components.EmptyState
import io.github.lighttable.ui.components.LtButtonSize
import io.github.lighttable.ui.components.LtConfirmDialog
import io.github.lighttable.ui.components.LtHomeHeader
import io.github.lighttable.ui.components.LtPrimaryButton
import io.github.lighttable.ui.components.LtTabRow
import io.github.lighttable.ui.components.LtIconButton
import io.github.lighttable.ui.components.LtTextFieldDialog
import io.github.lighttable.ui.components.NoticeCard
import io.github.lighttable.ui.components.SdNoticeCard
import io.github.lighttable.ui.components.ThumbStripRow
import io.github.lighttable.ui.format.folderLocation
import io.github.lighttable.ui.format.folderTitle
import io.github.lighttable.ui.format.formatCount
import io.github.lighttable.ui.format.photoCount
import io.github.lighttable.ui.map.MapTab
import io.github.lighttable.ui.navigation.SourceKind
import io.github.lighttable.ui.preview.SampleData
import io.github.lighttable.ui.theme.LightTableTheme
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.onboarding.mediaDeniedForGood
import io.github.lighttable.ui.onboarding.openAppSettings
import io.github.lighttable.ui.theme.ltPagerFling
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 画面の状態（ViewModel から作る。プレビューでは見本データから作る） */
data class LibraryState(
    val albums: List<AlbumRow>?,
    val tags: List<TagRow>?,
    val cameras: List<CameraRow>?,
    val cameraSort: CameraSort,
    val sd: SdSummary?,
    val access: MediaAccess,
    val indexState: IndexState,
    /** 位置を書きかけたまま、書く許可がなくて元に戻せない写真があるか（E-1） */
    val geoRestore: Boolean = false,
    /** 書く許可がなくて位置を書けなかった写真があるか（E-19）。あればお知らせのボタンは「続ける」 */
    val geoResume: Boolean = false,
    /** 利用者が付けた機種の表示名（機種 → 表示名）。カメラのタブの見出しに使う */
    val cameraNames: Map<String, String> = emptyMap(),
)

/** ダイアログ */
private sealed interface LibraryDialog {
    data object CreateTag : LibraryDialog
    data class RenameAlbum(val album: AlbumSummary) : LibraryDialog
    data class UnregisterAlbum(val album: AlbumSummary) : LibraryDialog
    data class RenameTag(val tag: TagSummary) : LibraryDialog
    data class DeleteTag(val tag: TagSummary) : LibraryDialog
    data class RenameCamera(val cameraKey: String, val name: String?) : LibraryDialog
}

/** ライブラリ（ホーム）：アルバム／タグ／カメラ／地図の 4 タブ。SD が接続されているときは通知カードを出す */
@Composable
fun LibraryScreen(
    onOpen: (SourceKind, String) -> Unit,
    /** 地図のしるしが 1 枚のとき、その写真をビューアで開く（SPEC 8.7） */
    onOpenPhoto: (SourceKind, String, photoId: Long) -> Unit,
    onImport: () -> Unit,
    onShowFolder: () -> Unit,
    onSettings: () -> Unit,
) {
    val container = appContainer()
    val vm = viewModel { LibraryViewModel(container) }
    val context = LocalContext.current
    var access by remember { mutableStateOf(MediaPermission.access(context)) }
    LifecycleResumeEffect(Unit) {
        access = MediaPermission.access(context)
        vm.onResume()
        onPauseOrDispose { }
    }
    // このお知らせから写真の許可を求めて、返ってきた回数（初回の説明と同じ判断で、設定へ案内するかを決める。J-6）
    var asked by remember { mutableIntStateOf(0) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = MediaPermission.access(context)
        asked++
        // 断られた印を覚える（すべて許可されたら消す）
        mediaDeniedForGood(context, container.settings, asked)
        if (access == MediaAccess.Full) vm.onResume()
    }
    // 位置を書きかけたまま、書く許可が消えて元に戻せない写真（強制停止・再起動のあと）。お知らせを押すと端末の確認を出し、
    // 許可されたら書き戻す。戻せたらお知らせは消える（2026-12-08 に利用者が決めた。棚卸し E-1）
    val geoPending by container.geoWriter.needsPermission.collectAsStateWithLifecycle()
    // 同じときに、許可がなくて位置を書けずに残った写真。同じお知らせの「続ける」で、許可を取り直して残りを書く
    // （2026-12-09 に利用者が決めた。棚卸し E-19）
    val geoResume by container.geoResume.task.collectAsStateWithLifecycle()
    val geoRestoreRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) container.appScope.launch(Dispatchers.IO) { resumeGeo(container) }
    }
    val scope = rememberCoroutineScope()
    val state = LibraryState(
        albums = vm.albums.collectAsStateWithLifecycle().value,
        tags = vm.tags.collectAsStateWithLifecycle().value,
        cameras = vm.cameras.collectAsStateWithLifecycle().value,
        cameraSort = vm.cameraSort.collectAsStateWithLifecycle().value,
        sd = vm.sdSummary.collectAsStateWithLifecycle().value,
        access = access,
        indexState = vm.indexState.collectAsStateWithLifecycle().value,
        geoRestore = geoPending.isNotEmpty() || geoResume != null,
        geoResume = geoResume != null,
        cameraNames = vm.cameraNames.collectAsStateWithLifecycle().value,
    )
    var dialog by remember { mutableStateOf<LibraryDialog?>(null) }

    LibraryContent(
        state = state,
        onOpen = onOpen,
        onOpenPhoto = onOpenPhoto,
        onImport = onImport,
        onShowFolder = onShowFolder,
        onSettings = onSettings,
        onCreateTag = { dialog = LibraryDialog.CreateTag },
        onCameraSort = vm::setCameraSort,
        onAlbumAction = { album, rename -> dialog = if (rename) LibraryDialog.RenameAlbum(album) else LibraryDialog.UnregisterAlbum(album) },
        onTagAction = { tag, rename -> dialog = if (rename) LibraryDialog.RenameTag(tag) else LibraryDialog.DeleteTag(tag) },
        onRenameCamera = { key -> dialog = LibraryDialog.RenameCamera(key, state.cameraNames[key]) },
        onRetrySd = vm::retrySd,
        onFixPermission = {
            // 求める。Android がもうダイアログを出さないとき（2 回断られたあと）は、端末の設定を開く
            if (mediaDeniedForGood(context, container.settings, asked)) {
                openAppSettings(context)
            } else {
                permissionLauncher.launch(MediaPermission.request)
            }
        },
        onRestoreGeo = {
            val resume = geoResume?.items.orEmpty().flatMap { it.files }.map { Uri.parse(it.uri) }
            val uris = (geoPending + resume).distinct().take(REQUEST_MAX_FILES)
            scope.launch {
                val request = withContext(Dispatchers.IO) { runCatching { MediaStore.createWriteRequest(context.contentResolver, uris) }.getOrNull() }
                // 作れなければ（写真が消えていたなど）、もう一度書き戻して続きを書き、お知らせを決め直す
                // （書けない写真は、また許可のない写真として残る）
                if (request == null) container.appScope.launch(Dispatchers.IO) { resumeGeo(container) }
                else geoRestoreRequest.launch(IntentSenderRequest.Builder(request.intentSender).build())
            }
        },
    )

    val tagExists = stringResource(R.string.tag_name_exists)
    when (val d = dialog) {
        null -> Unit
        LibraryDialog.CreateTag -> LtTextFieldDialog(
            title = stringResource(R.string.tag_create_title),
            confirmLabel = stringResource(R.string.action_create),
            initial = "",
            onConfirm = { if (vm.createTag(it) is TagRepository.CreateResult.Exists) tagExists else null },
            onDismiss = { dialog = null },
        )
        is LibraryDialog.RenameAlbum -> LtTextFieldDialog(
            title = stringResource(R.string.album_rename_title),
            confirmLabel = stringResource(R.string.action_save),
            initial = folderTitle(d.album.title),
            onConfirm = { vm.renameAlbum(d.album.id, it); null },
            onDismiss = { dialog = null },
            label = d.album.relativePath,
            allowEmpty = true,
        )
        is LibraryDialog.UnregisterAlbum -> LtConfirmDialog(
            title = stringResource(R.string.album_unregister_title, folderTitle(d.album.title)),
            body = null,
            confirmLabel = stringResource(R.string.album_menu_unregister),
            onConfirm = { vm.unregisterAlbum(d.album.id) },
            onDismiss = { dialog = null },
        )
        is LibraryDialog.RenameTag -> LtTextFieldDialog(
            title = stringResource(R.string.tag_rename_title),
            confirmLabel = stringResource(R.string.action_save),
            initial = d.tag.name,
            onConfirm = { if (vm.renameTag(d.tag.id, it)) null else tagExists },
            onDismiss = { dialog = null },
        )
        is LibraryDialog.DeleteTag -> LtConfirmDialog(
            title = stringResource(R.string.tag_delete_title, d.tag.name),
            // 題名と 2 つのボタンだけ（2026-12-05 に利用者が決めた。I-13）
            body = null,
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = { vm.deleteTag(d.tag.id) },
            onDismiss = { dialog = null },
        )
        // 欄の上の名前は Exif の機種名。空にして保存すると機種名に戻る（アルバムの表示名と同じ）
        is LibraryDialog.RenameCamera -> LtTextFieldDialog(
            title = stringResource(R.string.action_rename),
            confirmLabel = stringResource(R.string.action_save),
            initial = d.name ?: d.cameraKey,
            onConfirm = { vm.renameCamera(d.cameraKey, it); null },
            onDismiss = { dialog = null },
            label = d.cameraKey,
            allowEmpty = true,
        )
    }
}

@Composable
fun LibraryContent(
    state: LibraryState,
    onOpen: (SourceKind, String) -> Unit,
    onImport: () -> Unit,
    onShowFolder: () -> Unit,
    onSettings: () -> Unit,
    onCreateTag: () -> Unit,
    onCameraSort: (CameraSort) -> Unit,
    onAlbumAction: (AlbumSummary, rename: Boolean) -> Unit,
    onTagAction: (TagSummary, rename: Boolean) -> Unit,
    onFixPermission: () -> Unit,
    /** 位置を書きかけた写真を、書く許可を取り直して元に戻す（E-1） */
    onRestoreGeo: () -> Unit = {},
    /** SD が読めなかったとき、もう一度読む */
    onRetrySd: () -> Unit = {},
    /** 地図のしるしが 1 枚のとき（SPEC 8.7） */
    onOpenPhoto: (SourceKind, String, Long) -> Unit = { _, _, _ -> },
    /** 地図のタブを描くか（プレビューでは描かない） */
    showMap: Boolean = true,
    /** カメラの行の長押しの「名前を変更」（機種名を渡す） */
    onRenameCamera: (String) -> Unit = {},
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // タブはタップのほか、横のスワイプでも移れる（SPEC 4.1）。一覧が指に付いて横に動き、下線もいっしょに動く。
    // タブごとのスクロール位置は覚えておく（ページが画面の外に出ても一覧の状態を持つ）
    val pager = rememberPagerState(initialPage = tab) { TAB_COUNT }
    LaunchedEffect(pager.settledPage) { tab = pager.settledPage }
    // 地図のタブを一度開いたら、ほかのタブへ移っても地図を作り直さない（そのつど地図を読み直さない）。
    // 開くまでは作らない（地図のタブを使わない人の起動で、地図を読まない）
    var mapOpened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(pager.currentPage) { if (pager.currentPage == MAP_TAB) mapOpened = true }
    val lists = listOf(rememberLazyListState(), rememberLazyListState(), rememberLazyListState())
    // 大画面では、行を幅 360 以上の列に並べる（SPEC 4.10）。列にするときは格子の状態を使い、
    // 折りたたみの開閉などで切り替わったときは、見ていた行の位置を引き継ぐ
    val window = LtTheme.window
    val wide = window.isLarge
    val grids = listOf(rememberLazyGridState(), rememberLazyGridState(), rememberLazyGridState())
    val wasWide = remember { booleanArrayOf(wide) }
    // 最初の描画より前に動かすため、副作用を remember の中に置く
    @Suppress("RememberReturnType")
    remember(wide) {
        if (wide != wasWide[0]) {
            for (i in lists.indices) {
                if (wide) grids[i].requestScrollToItem(lists[i].firstVisibleItemIndex)
                else lists[i].requestScrollToItem(grids[i].firstVisibleItemIndex)
            }
            wasWide[0] = wide
        }
    }
    val scope = rememberCoroutineScope()
    // 並び替えたときは、スクロールの位置をそのままにする（一覧は、いちばん上に見えていた行を追いかけてしまうので、
    // 並び替える前の位置を覚えておき、並び替えた一覧が届いたら、その位置へ戻す）
    val keepCameras = remember { arrayOfNulls<Pair<Int, Int>>(1) }
    // 最初の描画より前に動かすため、副作用を remember の中に置く（LaunchedEffect では 1 コマ遅れて、一覧が動いて見える）
    @Suppress("RememberReturnType")
    remember(state.cameras) {
        keepCameras[0]?.let { (index, offset) ->
            keepCameras[0] = null
            if (wide) grids[2].requestScrollToItem(index, offset) else lists[2].requestScrollToItem(index, offset)
        }
    }
    val sortCameras: (CameraSort) -> Unit = { s ->
        if (s != state.cameraSort) {
            keepCameras[0] = if (wide) grids[2].firstVisibleItemIndex to grids[2].firstVisibleItemScrollOffset
            else lists[2].firstVisibleItemIndex to lists[2].firstVisibleItemScrollOffset
            onCameraSort(s)
        }
    }
    CollapsingHeaderColumn(Modifier.fillMaxSize().statusBarsPadding(), collapsible = false, header = {
        // 大画面では、ヘッダー・カード・タブの左右を、行の名前と同じ余白（24・32）にそろえる。スマホは 0（SPEC 4.10）
        Column(Modifier.padding(horizontal = window.extraGutter)) {
        // 索引を作っているあいだ（初回の登録の直後、写真の多い端末など）は、ヘッダーの下端に細い進捗バーを重ねる。
        // 文字は出さず、短い索引では出さない。重ねるので、出入りで下の行は動かない（SPEC 4.1）
        Box {
            LtHomeHeader(onSettings = onSettings) {
                // タブごとの操作（アルバム：フォルダを表示、タグ：新しいタグ、カメラ：並び替え）。タブが変わると入れ替わる
                Crossfade(pager.currentPage, animationSpec = tween(LtMotion.QUICK), label = "tabAction") { page ->
                    when (page) {
                        0 -> LtIconButton(R.drawable.ic_plus, stringResource(R.string.library_action_show_folder), onShowFolder)
                        1 -> LtIconButton(R.drawable.ic_plus, stringResource(R.string.library_action_create_tag), onCreateTag)
                        2 -> CameraSortMenu(state.cameraSort, sortCameras)
                        // 地図のタブの操作は出さない（SPEC 8.7）
                        else -> Unit
                    }
                }
            }
            DelayedProgressBar(state.indexState != IndexState.Idle, Modifier.align(Alignment.BottomCenter))
        }
        AnimatedVisibility(state.access != MediaAccess.Full, enter = cardEnter, exit = cardExit) {
            when (state.access) {
                MediaAccess.Denied -> NoticeCard(
                    stringResource(R.string.onboarding_title), stringResource(R.string.onboarding_allow), onFixPermission,
                )
                else -> NoticeCard(
                    stringResource(R.string.permission_partial_title), stringResource(R.string.permission_allow_all), onFixPermission,
                )
            }
        }
        AnimatedVisibility(state.geoRestore, enter = cardEnter, exit = cardExit) {
            NoticeCard(
                stringResource(R.string.geo_restore_title),
                stringResource(if (state.geoResume) R.string.geo_resume_action else R.string.geo_restore_action),
                onRestoreGeo,
            )
        }
        // SD を抜いたあとも、消える動きのあいだは最後の中身を出す
        var lastSd by remember { mutableStateOf(state.sd) }
        state.sd?.let { lastSd = it }
        AnimatedVisibility(state.sd != null, enter = cardEnter, exit = cardExit) {
            val sd = lastSd ?: return@AnimatedVisibility
            // 読み終えたら「〈機種〉」（2 つ以上なら「〈機種〉 ほか」、英語は「〈機種〉 +1」）と「新規 24 枚」。それまではカードの名前だけ。
            // 読めなかったときは、枚数を出さず、右のボタンを「読み直す」に替える（文は足さない。SPEC 11 章）
            val newShots = sd.newShots
            SdNoticeCard(
                title = sd.camera?.let { if (sd.moreCameras > 0) stringResource(R.string.camera_more, it, sd.moreCameras) else it }
                    ?: stringResource(R.string.sd_card_connected),
                meta = when {
                    sd.failed -> ""
                    newShots == null -> sd.label
                    // 「新規 24」と「枚」に分かれて折れないように、改行しない空白でつなぐ（SdNoticeCard が 1 つの言葉として幅を測る）
                    else -> pluralStringResource(R.plurals.sd_card_new_photos, newShots, formatCount(newShots)).replace(' ', '\u00A0')
                },
                actionLabel = stringResource(if (sd.failed) R.string.sd_rescan else R.string.sd_card_import),
                onAction = if (sd.failed) onRetrySd else onImport,
                photos = sd.newest,
            )
        }
        LtTabRow(
            tabs = listOf(
                stringResource(R.string.library_tab_albums),
                stringResource(R.string.library_tab_tags),
                stringResource(R.string.library_tab_cameras),
                stringResource(R.string.library_tab_map),
            ),
            selectedIndex = pager.currentPage,
            onSelect = { scope.launch { pager.animateScrollToPage(it, animationSpec = LtMotion.pageSettle) } },
            position = { pager.currentPage + pager.currentPageOffsetFraction },
            // 大画面では、タブだけを窓の真ん中に置く（写真の行は左詰めのまま。SPEC 4.10）
            centered = wide,
        )
        }
    }) {
        Box(Modifier.fillMaxSize()) {
        // 地図のタブにいるあいだは、横の指を地図に渡す（ページを送らない）。地図のタブからは、タブを押して移る。
        // カメラのタブから地図へは、スワイプでも移れる（止まったページで決めるので、移る途中では切らない。SPEC 8.7）
        HorizontalPager(
            pager,
            Modifier.fillMaxSize(),
            key = { it },
            flingBehavior = ltPagerFling(pager),
            verticalAlignment = Alignment.Top,
            userScrollEnabled = pager.settledPage != MAP_TAB,
            beyondViewportPageCount = if (mapOpened) TAB_COUNT - 1 else 0,
        ) { page ->
            if (page == MAP_TAB) {
                if (showMap) MapTab(active = pager.settledPage == MAP_TAB, onOpen = onOpen, onOpenPhoto = onOpenPhoto)
                return@HorizontalPager
            }
            val rows: RowSink.() -> Unit = {
                when (page) {
                    0 -> albumRows(state.albums, onOpen, onShowFolder, onAlbumAction)
                    1 -> tagRows(state.tags, onOpen, onCreateTag, onTagAction)
                    else -> cameraRows(state.cameras, state.cameraNames, onOpen, onShowFolder, onRenameCamera)
                }
            }
            val nav = WindowInsets.navigationBars.asPaddingValues()
            if (wide) {
                // 行の部品はスマホと同じまま、幅 360 以上の列に並べる（タブレット横 3 列、縦 2 列、折りたたみ 1 列）。
                // 行の中の余白（20）と合わせて、名前の左端が窓の余白（24・32）に来るようにし、列の間も同じだけ空ける
                LazyVerticalGrid(
                    GridCells.Adaptive(LtTheme.dimens.libraryColumnMin),
                    Modifier.fillMaxSize(),
                    grids[page],
                    contentPadding = PaddingValues(start = window.extraGutter, end = window.extraGutter, bottom = nav.calculateBottomPadding()),
                    horizontalArrangement = Arrangement.spacedBy(window.gutter),
                ) {
                    RowSink { key, animate, content ->
                        if (animate) {
                            item(key = key) { content(Modifier.animateItem(fadeInSpec = rowFadeIn, placementSpec = rowPlacement, fadeOutSpec = rowFadeOut)) }
                        } else {
                            item(key = key, span = { GridItemSpan(maxLineSpan) }) { content(Modifier) }
                        }
                    }.rows()
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(), lists[page], contentPadding = PaddingValues(bottom = nav.calculateBottomPadding())) {
                    RowSink { key, animate, content ->
                        item(key = key) {
                            content(if (animate) Modifier.animateItem(fadeInSpec = rowFadeIn, placementSpec = rowPlacement, fadeOutSpec = rowFadeOut) else Modifier)
                        }
                    }.rows()
                }
            }
        }
        // タブの下に、窓の幅いっぱいの線を 1 本引く。いちばん上の行の区切り線（ThumbStripRow）と重なり、一覧を流してもタブの下に残る（SPEC 4.1）
        HorizontalDivider(Modifier.fillMaxWidth().align(Alignment.TopStart), thickness = LtTheme.dimens.hairline, color = LtTheme.colors.divider)
        }
    }
}

@Composable
private fun CameraSortMenu(sort: CameraSort, onSort: (CameraSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val labels = mapOf(CameraSort.Newest to stringResource(R.string.sort_newest), CameraSort.Count to stringResource(R.string.sort_count))
    Box {
        LtIconButton(R.drawable.ic_sort, stringResource(R.string.sort_action), { open = true })
        LtDropdownMenu(open, { open = false }) {
            labels.forEach { (s, label) ->
                LtMenuItem(label, selected = s == sort) { onSort(s); open = false }
            }
        }
    }
}

/**
 * 長押しで出すメニュー付きの行。メニューは、押した場所を真ん中にしてすぐ下に出す（行の左端に張り付いて名前を隠さないように）。
 * heading は、項目の上に出すその行の情報（フォルダの場所など。押せない）。空なら出さない
 */
@Composable
private fun MenuRow(
    heading: String,
    menu: List<Pair<String, () -> Unit>>,
    row: @Composable (onLongClick: (() -> Unit)?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var press by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    Box(
        Modifier
            .onSizeChanged { size = it }
            // 押した場所を覚えるだけ（行のタップ・長押しはそのまま下へ渡す）
            .pointerInput(Unit) {
                awaitEachGesture { press = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position }
            },
    ) {
        row(if (menu.isEmpty()) null else ({ open = true }))
        // メニューの基準は行の左下。そこから、押した場所が上の辺の真ん中に来るようにずらす
        // （左上の角を合わせると、右下に続く手の下にメニューが隠れる）。
        // 項目は短く、メニューの幅は下限の menuMinWidth のままなので、その半分だけ左へずらす。
        // 端の近くでは、行の左右の余白の内側に収める（はみ出すと Material 3 がメニューを行の反対の端へ寄せてしまう）
        val menuWidth = LtTheme.dimens.menuMinWidth
        val gutter = LtTheme.dimens.listGutter
        val offset = with(density) {
            val x = (press.x.toDp() - menuWidth / 2)
                .coerceAtMost(size.width.toDp() - menuWidth - gutter)
                .coerceAtLeast(gutter)
            DpOffset(x, (press.y - size.height).toDp())
        }
        LtDropdownMenu(open, { open = false }, offset = offset) {
            if (heading.isNotEmpty()) {
                // 幅はメニューの下限まで。長いときは折り返す（メニューが広がると、押した場所を真ん中に置けない）
                Text(
                    heading,
                    Modifier.widthIn(max = menuWidth).padding(MENU_HEADING_PADDING),
                    style = LtTheme.typography.meta,
                    color = LtTheme.colors.inkMuted,
                    maxLines = MENU_HEADING_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
                HorizontalDivider(color = LtTheme.colors.divider)
            }
            menu.forEach { (label, action) ->
                DropdownMenuItem(text = { Text(label, style = LtTheme.typography.label, color = LtTheme.colors.ink) }, onClick = { open = false; action() })
            }
        }
    }
}

/**
 * 一覧の行を足す先。スマホは LazyColumn、大画面は列に並べる LazyVerticalGrid（SPEC 4.10）。
 * animate の行は、追加・削除・タブの切り替えで薄く出入りし、並びが変われば動く（content に渡す Modifier で）。
 * animate でない行（空のときのボタン）は、列に並べるときも全幅に置く
 */
private fun interface RowSink {
    fun add(key: String, animate: Boolean, content: @Composable (Modifier) -> Unit)
}

private val rowFadeIn = tween<Float>(LtMotion.STANDARD)
private val rowPlacement = tween<IntOffset>(LtMotion.ENTER, easing = LtMotion.standardEasing)
private val rowFadeOut = tween<Float>(LtMotion.EXIT)

private fun RowSink.albumRows(
    rows: List<AlbumRow>?,
    onOpen: (SourceKind, String) -> Unit,
    onShowFolder: () -> Unit,
    onAction: (AlbumSummary, Boolean) -> Unit,
) {
    if (rows == null) return
    if (rows.isEmpty()) {
        add("empty-albums", animate = false) {
            EmptyState {
                LtPrimaryButton(stringResource(R.string.library_action_show_folder), onShowFolder, size = LtButtonSize.Small)
            }
        }
        return
    }
    rows.forEach { r ->
        add("album-${r.summary.id}", animate = true) { m ->
            Box(m) {
                val rename = stringResource(R.string.album_menu_rename)
                val unregister = stringResource(R.string.album_menu_unregister)
                // 行には名前だけを出し、フォルダの場所はメニューの上に出す（2026-12-27 に利用者が決めた）
                MenuRow(heading = folderLocation(r.summary.relativePath), listOf(rename to { onAction(r.summary, true) }, unregister to { onAction(r.summary, false) })) { longClick ->
                    ThumbStripRow(
                        title = folderTitle(r.summary.title),
                        count = photoCount(r.summary.count),
                        thumbs = r.thumbs,
                        onClick = { onOpen(SourceKind.Album, r.summary.id.toString()) },
                        onLongClick = longClick,
                    )
                }
            }
        }
    }
}

private fun RowSink.tagRows(
    rows: List<TagRow>?,
    onOpen: (SourceKind, String) -> Unit,
    onCreate: () -> Unit,
    onAction: (TagSummary, Boolean) -> Unit,
) {
    if (rows == null) return
    if (rows.isEmpty()) {
        add("empty-tags", animate = false) {
            EmptyState {
                LtPrimaryButton(stringResource(R.string.library_action_create_tag), onCreate, size = LtButtonSize.Small)
            }
        }
        return
    }
    rows.forEach { r ->
        add("tag-${r.summary.id}", animate = true) { m ->
            Box(m) {
                val rename = stringResource(R.string.action_rename)
                val delete = stringResource(R.string.action_delete)
                // そのタグの写真が入っているアルバムは、メニューの上に出す（アルバムの行の場所と同じ）
                MenuRow(heading = r.albums.map { folderTitle(it) }.joinToString(" · "), listOf(rename to { onAction(r.summary, true) }, delete to { onAction(r.summary, false) })) { longClick ->
                    ThumbStripRow(
                        title = r.summary.name,
                        count = photoCount(r.summary.count),
                        thumbs = r.thumbs,
                        onClick = { onOpen(SourceKind.Tag, r.summary.id.toString()) },
                        onLongClick = longClick,
                    )
                }
            }
        }
    }
}

private fun RowSink.cameraRows(
    rows: List<CameraRow>?,
    names: Map<String, String>,
    onOpen: (SourceKind, String) -> Unit,
    onShowFolder: () -> Unit,
    onRename: (String) -> Unit,
) {
    if (rows == null) return
    // 写真がない（フォルダを表示していない）ときは、アルバムのタブと同じボタンだけ
    if (rows.isEmpty()) {
        add("empty-cameras", animate = false) {
            EmptyState {
                LtPrimaryButton(stringResource(R.string.library_action_show_folder), onShowFolder, size = LtButtonSize.Small)
            }
        }
        return
    }
    rows.forEach { r ->
        add("camera-${r.summary.cameraKey}", animate = true) { m ->
            Box(m) {
                val key = r.summary.cameraKey
                // 長押しで「名前を変更」。見出しだけを利用者の付けた名前にする（2026-12-10 に利用者が決めた）。
                // 不明なカメラには付けない
                val rename = stringResource(R.string.action_rename)
                MenuRow(heading = "", if (key == null) emptyList() else listOf(rename to { onRename(key) })) { longClick ->
                    ThumbStripRow(
                        title = key?.let { names[it] ?: it } ?: stringResource(R.string.camera_unknown),
                        count = photoCount(r.summary.count),
                        thumbs = r.thumbs,
                        // カメラの id は機種名。不明なカメラは空文字
                        onClick = { onOpen(SourceKind.Camera, key.orEmpty()) },
                        onLongClick = longClick,
                    )
                }
            }
        }
    }
}

// プレビュー：design/source の Main.dc.html と同じ見本データ

private fun sampleState(): LibraryState = LibraryState(
    albums = SampleData.folders.mapIndexed { i, f ->
        AlbumRow(AlbumSummary(i.toLong(), f.path + "/", if (f.name != f.path.substringAfterLast('/')) f.name else null, i, f.count, null), f.thumbs)
    },
    tags = emptyList(),
    cameras = emptyList(),
    cameraSort = CameraSort.Count,
    sd = null,
    access = MediaAccess.Full,
    indexState = IndexState.Idle,
)

@Preview(widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun LibraryScreenPreview() = LightTableTheme {
    LibraryContent(sampleState(), { _, _ -> }, {}, {}, {}, {}, {}, { _, _ -> }, { _, _ -> }, {}, showMap = false)
}

@Preview(widthDp = 412, heightDp = 400, showBackground = true)
@Composable
private fun LibraryEmptyPreview() = LightTableTheme {
    LibraryContent(sampleState().copy(albums = emptyList(), access = MediaAccess.Partial), { _, _ -> }, {}, {}, {}, {}, {}, { _, _ -> }, { _, _ -> }, {}, showMap = false)
}

/** タブの数と、地図のタブの位置（アルバム／タグ／カメラ／地図） */
private const val TAB_COUNT = 4
private const val MAP_TAB = 3

/** 長押しのメニューの上に出す情報の余白（左右はメニューの項目と同じ 12。上はメニューの余白 8 に足す）と、折り返しの限り */
private val MENU_HEADING_PADDING = PaddingValues(start = 12.dp, top = 4.dp, end = 12.dp, bottom = 10.dp)
private const val MENU_HEADING_LINES = 3

/** カード（お知らせ、SD）が現れる・消える動き。高さごとなめらかに */
private val cardEnter = fadeIn(tween(LtMotion.ENTER, easing = LtMotion.enterEasing)) + expandVertically(tween(LtMotion.ENTER, easing = LtMotion.standardEasing))
private val cardExit = fadeOut(tween(LtMotion.EXIT, easing = LtMotion.exitEasing)) + shrinkVertically(tween(LtMotion.ENTER, easing = LtMotion.standardEasing))

/**
 * 書く許可を取り直したあと：書きかけの写真を元に戻し（E-1）、許可がなくて書けなかった写真があれば、続きを書く仕事を始める（E-19）。
 * 元に戻すのを先にする（仕事も始める前に戻すが、書きかけの写真に重ねて書かないよう、ここでも先に済ませる）。裏のスレッドで呼ぶ
 */
private suspend fun resumeGeo(container: AppContainer) {
    container.geoWriter.recover()
    container.geoResume.take()?.let { container.geoTasks.enqueue(it) }
}
