package io.github.lighttable.ui.importer

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.roundToInt
import io.github.lighttable.ui.components.ErrorNotice
import io.github.lighttable.ui.components.FitText
import io.github.lighttable.ui.components.RingScrollRoom
import io.github.lighttable.ui.components.SummaryAndButton
import io.github.lighttable.ui.components.ErrorMessage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.foundation.ScrollState
import io.github.lighttable.ui.format.formatDuration
import io.github.lighttable.ui.components.LtMenuItem
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import io.github.lighttable.ui.components.LtTagChip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.width
import io.github.lighttable.ui.components.ChipFlow
import io.github.lighttable.ui.components.SidePanel
import io.github.lighttable.ui.theme.GridColumns
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.stateDescription
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.lighttable.importer.ImportSpace
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.lighttable.BuildConfig
import io.github.lighttable.R
import io.github.lighttable.data.repo.RawJpgMode
import io.github.lighttable.exif.FileKind
import io.github.lighttable.importer.ConflictPolicy
import io.github.lighttable.data.db.AlbumSummary
import io.github.lighttable.importer.ImportCatalog
import io.github.lighttable.importer.ImportDest
import io.github.lighttable.importer.ImportJudge.Shot
import io.github.lighttable.importer.ImportJudge.ShotStatus
import io.github.lighttable.importer.SourceState
import io.github.lighttable.importer.cardId
import io.github.lighttable.importer.sd.SdFile
import io.github.lighttable.ui.appContainer
import io.github.lighttable.ui.components.BottomActionBar
import io.github.lighttable.ui.components.BottomActionBarDefaults
import io.github.lighttable.ui.components.ChipRow
import io.github.lighttable.ui.components.CollapsingHeaderColumn
import io.github.lighttable.ui.components.rememberCollapsingHeaderState
import io.github.lighttable.ui.components.DragSelectStart
import io.github.lighttable.ui.components.FastScroller
import io.github.lighttable.ui.components.GeoSheet
import io.github.lighttable.ui.components.OpenDocumentInDownloads
import io.github.lighttable.ui.components.GeoSheetState
import io.github.lighttable.ui.components.LtAddTagChip
import io.github.lighttable.ui.components.EmptyState
import io.github.lighttable.ui.components.LtButtonSize
import io.github.lighttable.ui.components.LtChoiceDialog
import io.github.lighttable.ui.components.LtDropdownMenu
import io.github.lighttable.ui.components.LtFieldChip
import io.github.lighttable.ui.components.LtIconButton
import io.github.lighttable.ui.components.LtPrimaryButton
import io.github.lighttable.ui.components.LtRemovableTagChip
import io.github.lighttable.ui.components.LtSubHeader
import io.github.lighttable.ui.components.DaySelectHeader
import io.github.lighttable.ui.components.rememberDayHeadings
import io.github.lighttable.ui.components.SelectState
import io.github.lighttable.ui.components.SelectableThumb
import io.github.lighttable.ui.components.TagSheet
import io.github.lighttable.ui.components.dayKey
import io.github.lighttable.ui.components.dragSelect
import io.github.lighttable.ui.components.pinnedDayRoom
import io.github.lighttable.ui.components.withPinnedDay
import io.github.lighttable.ui.components.thumbSource
import io.github.lighttable.ui.format.formatCount
import io.github.lighttable.ui.format.formatSize
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import kotlinx.coroutines.launch
import io.github.lighttable.ui.components.canScroll

/** 取り込みを始めるときに、通知の許可を求めるか。一度求めたら、断られていても二度は求めない（SPEC 4.2） */
internal fun shouldRequestNotifications(granted: Boolean, alreadyAsked: Boolean): Boolean = !granted && !alreadyAsked

/**
 * インポート（design/screens/04_import.png）。SD の写真を撮影日ごとに並べ、選んで、登録済みのフォルダへ取り込む。
 * 初期選択はなし（SPEC 4.2。撮った中から良いものだけを選んで取り込む使い方のため）。取込済は薄くして選べない。コピーは WorkManager で行い、進捗画面へ移る。
 * サムネイルの長押しで全画面表示（ImportViewer）を重ねて開く。
 */
@Composable
fun ImportScreen(onBack: () -> Unit, onOpenAlbum: (Long) -> Unit) {
    val container = appContainer()
    val appContext = LocalContext.current.applicationContext
    val vm = viewModel { ImportViewModel(container, createSavedStateHandle()) { ImportSpace.available(appContext) } }
    // 空き容量と SD の中身は、画面に戻るたびに読み直す（ほかのアプリで空けたり、SD の写真を消したりしてから戻ることがある）
    LifecycleResumeEffect(vm) {
        vm.refreshFreeSpace()
        vm.recheckSource()
        onPauseOrDispose { }
    }
    val source by vm.source.collectAsStateWithLifecycle()
    val catalog by vm.catalog.collectAsStateWithLifecycle()
    val remembered by vm.remembered.collectAsStateWithLifecycle()
    val choices by vm.choices.collectAsStateWithLifecycle()
    val albums by vm.albums.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val nearTags by vm.nearTags.collectAsStateWithLifecycle()
    val notifyCards by vm.notifyCards.collectAsStateWithLifecycle()
    val geo by vm.geo.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var wrongCard by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<ImportSheet?>(null) }
    var conflictCount by remember { mutableIntStateOf(0) }
    // 長押しで開いた全画面表示の写真（代表のファイルの URI）。null は閉じている
    var viewing by remember { mutableStateOf<Uri?>(null) }

    val pickCard = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val card = (source as? SourceState.NeedsAccess)?.card ?: vm.card ?: return@rememberLauncherForActivityResult
        val uri = r.data?.data ?: return@rememberLauncherForActivityResult
        val ok = vm.onPicked(card, uri)
        // 一覧を出したまま選び直して、違うカードのフォルダだったときは、今のフォルダのまま、一覧の上に知らせる
        wrongCard = !ok
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(vm::useFolder) }
    // タイムラインのファイル（Android の書き出しは JSON。保存のされ方で種類がまちまちなので広めに受ける）
    val pickTimeline = rememberLauncherForActivityResult(OpenDocumentInDownloads()) { uri ->
        if (uri != null) vm.loadTimeline(uri)
    }
    // 選んだファイルが使えなかったら、位置情報のシートを開き直し、手順の下にわけを出す（2026-12-29 に利用者が決めた）。
    // ほかのシートや全画面表示、確認を開いているあいだは割り込まず、閉じてから出す
    val geoError by vm.geoError.collectAsStateWithLifecycle()
    val free = sheet == null && viewing == null && conflictCount == 0 && progress == null
    LaunchedEffect(geoError, free) {
        if (geoError != null && free) sheet = ImportSheet.Geo
    }
    val start: (ConflictPolicy) -> Unit = { policy ->
        scope.launch {
            vm.start(policy)?.let {
                viewing = null
                vm.showProgress(it)
            }
        }
    }
    // 通知の許可は、取り込みを始めるときに一度だけ求める（断られても取り込みは進める）
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        catalog?.let { cat -> if (vm.conflicts(cat, choices) > 0) conflictCount = vm.conflicts(cat, choices) else start(ConflictPolicy.KeepBoth) }
    }
    val onImport: () -> Unit = {
        val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (shouldRequestNotifications(granted, container.settings.current.notificationsAsked)) {
            container.settings.update { it.copy(notificationsAsked = true) }
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            catalog?.let { cat -> if (vm.conflicts(cat, choices) > 0) conflictCount = vm.conflicts(cat, choices) else start(ConflictPolicy.KeepBoth) }
        }
    }

    // 「接続したら通知」：入れるときに通知の許可がなければ求め、許可されたら入れる
    val cardId = source.cardId
    val notifyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) cardId?.let { vm.setNotify(it, true) }
    }
    val onNotify: (Boolean) -> Unit = { on ->
        val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (on && !granted) notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else cardId?.let { vm.setNotify(it, on) }
    }

    val cat = catalog.takeIf { source is SourceState.Ready }
    // 一覧のスクロールは、横長と縦長の並べ方で同じものを使う（回転や分割画面で並べ方が替わっても、先頭へ戻らないように。F-10）。
    // 選んだものと同じく、同じカードの挿し直しなら残し、別のカードなら先頭から（2026-12-03 に利用者が決めた）
    val gridState = rememberSaveable(choices.source, saver = LazyGridState.Saver) { LazyGridState() }
    // 見出し（← インポート / n 枚）の畳み具合も、スクロールの位置と同じくカードごとに持つ。別のカードなら開いた状態から（F-23）。
    // 進捗と入れ替える中身の外で持つので、中止して戻ったときも畳み具合が残る
    val headerState = rememberCollapsingHeaderState(choices.source)
    // カードを抜いた・読めなくなったら、同じ名前の確認を閉じ（抜いたカードの写真で始めないように。F-6）、
    // 全画面表示で開いていた写真を外す（挿し直したときに、勝手に開き直らないように。F-5）
    val sourceReady = source is SourceState.Ready
    LaunchedEffect(sourceReady) {
        if (!sourceReady) {
            wrongCard = false
            conflictCount = 0
            viewing = null
        }
    }
    // 取り込みを始めたら、進捗をこの画面の中で、インポートの中身と入れ替えて出す（別の画面として上に積まない）。
    // 戻るジェスチャーは標準の予測型で、下のライブラリが指に付いて見え、インポートの中身は見えない（2026-12-03 に利用者が決めた。SPEC 4.2）。
    // 中止で取り消したら、押す前の選んだもののインポートの中身に戻る
    AnimatedContent(
        progress,
        transitionSpec = {
            if (targetState != null) {
                (fadeIn(tween(LtMotion.ENTER, easing = LtMotion.enterEasing)) + scaleIn(tween(LtMotion.ENTER, easing = LtMotion.enterEasing), initialScale = 0.96f)) togetherWith
                    fadeOut(tween(LtMotion.EXIT, easing = LtMotion.exitEasing))
            } else {
                fadeIn(tween(LtMotion.ENTER, easing = LtMotion.enterEasing)) togetherWith fadeOut(tween(LtMotion.EXIT, easing = LtMotion.exitEasing))
            }
        },
        contentKey = { it != null },
        label = "importProgress",
    ) { shown ->
        if (shown != null) {
            ImportProgressScreen(shown.jobId, onClose = onBack, onOpenAlbum = onOpenAlbum, onCancelled = vm::clearProgress)
        } else {
            // 写真が少なく一覧がスクロールできないときは、ヘッダーを畳まない（I-17）
            CollapsingHeaderColumn(Modifier.fillMaxSize().statusBarsPadding(), state = headerState, canScroll = { gridState.canScroll() }, header = {
                LtSubHeader(
                    stringResource(R.string.import_title),
                    onBack = onBack,
                    // 「〈機種〉 · 36 枚」。枚数は、いま並んでいる写真の数（機種と「新規のみ」で変わる。チップに数を入れると、桁が変わったとき
                    // 右のチップが横にずれるので、ここに出す。2026-12-29 に利用者が決めた）。機種が 2 つ以上なら、機種は下のチップで分かるので枚数だけ。
                    // 機種は撮影情報を読み終えてから出す（2 つ以上のカードで、最初の機種だけ読めた一瞬に出て、すぐ消えないように）。
                    // 一覧ができるまでは高さだけ空けておく（題名が動かないように）
                    subtitle = when {
                        source !is SourceState.Scanning && source !is SourceState.Ready -> null
                        cat == null -> ""
                        else -> {
                            val count = if (choices.newOnly) cat.shots.count { it.status == ShotStatus.New } else cat.shots.size
                            listOfNotNull(cat.cameraKey.takeIf { cat.metaDone && cat.cameras.size < 2 }, pluralStringResource(R.plurals.photo_count, count, formatCount(count))).joinToString(" · ")
                        }
                    },
                ) {
                    // 新規をまとめて選ぶ・外す（I-6 の試し。前は絞り込みの行の右端）。「新規のみ」で絞っていても機種の新規の全部
                    val allNew = remember(cat) { cat?.shots.orEmpty().filter { it.status == ShotStatus.New }.map { it.primary.uri }.toSet() }
                    ImportMenu(
                        enabled = cat != null,
                        allNewSelected = if (cat == null || allNew.isEmpty()) null else choices.selected.containsAll(allNew),
                        onToggleAllNew = { cat?.let(vm::toggleAllNew) },
                        newOnly = choices.newOnly,
                        onNewOnly = vm::setNewOnly,
                        mode = choices.mode,
                        onMode = vm::setMode,
                        notify = cardId?.let { it in notifyCards },
                        onNotify = onNotify,
                        // 読むフォルダを選び直す（DCIM の中のフォルダを選んで、ほかの機種のフォルダが読めないときなど）。初めての選択は画面のボタンで
                        onPickFolder = if (cardId != null && source !is SourceState.NeedsAccess) ({ vm.card?.let { pickCard.launch(vm.pickIntent(it)) } }) else null,
                        onDebugFolder = if (BuildConfig.DEBUG) ({ pickFolder.launch(null) }) else null,
                    )
                }
                // 絞り込みと機種のチップもヘッダーに入れ、題名と一緒に避けて、一緒に戻す（前は一覧の先頭にあり、
                // 上へ戻すと題名・日付・チップが別々に出た。2026-12-31 に利用者の指摘で直した）
                if (cat != null) ImportFilters(cat, vm, choices)
            }) {
                ErrorNotice(
                    if (wrongCard && sourceReady) ErrorMessage(stringResource(R.string.import_pick_again), stringResource(R.string.import_close)) { wrongCard = false } else null,
                )
                when (val s = source) {
                    SourceState.None -> Message(stringResource(R.string.import_no_card)) {
                        if (BuildConfig.DEBUG) LtPrimaryButton(stringResource(R.string.import_debug_folder), { pickFolder.launch(null) }, size = LtButtonSize.Small)
                    }
                    is SourceState.NeedsAccess -> Message(stringResource(if (wrongCard) R.string.import_pick_again else R.string.import_pick_card)) {
                        LtPrimaryButton(stringResource(R.string.import_pick), { pickCard.launch(vm.pickIntent(s.card)) }, size = LtButtonSize.Small)
                    }
                    is SourceState.Scanning -> Loading(s.found)
                    // 読めなかったときは、0 枚の一覧ではなく「読み直す」だけ（文は出さない。SPEC 11 章）
                    is SourceState.Failed -> EmptyState {
                        LtPrimaryButton(stringResource(R.string.sd_rescan), vm::retry, size = LtButtonSize.Small)
                    }
                    is SourceState.Ready -> if (cat == null) Loading(s.files.size) else {
                        val dest = remember(choices, remembered, s.cameraKeys) { importDest(choices, remembered, s.cameraKeys) }
                        val folders = remember(cat, choices.selected, dest, albums) { cameraFolders(cat, choices.selected, dest, albums) }
                        val bar: @Composable (Boolean) -> Unit = { side ->
                            ImportBar(
                                s, cat, vm, choices, dest,
                                if (dest is ImportDest.One) albums.firstOrNull { it.id == dest.albumId }?.title else destinationLabel(folders),
                                tags, geo,
                                onDestination = { sheet = if (cat.allCameras) ImportSheet.CameraDestination else ImportSheet.Destination }, onGeo = { sheet = ImportSheet.Geo }, onTags = { sheet = ImportSheet.Tags }, onImport = onImport,
                                side = side,
                            )
                        }
                        // 大画面の横長の窓では、写真を左、取り込み先・タグ・枚数・インポートを右の列（幅 360）に置く（SPEC 4.10）
                        if (LtTheme.window.isLargeLandscape) {
                            Row(Modifier.weight(1f)) {
                                ImportGrid(cat, vm, choices, gridState, onView = { viewing = it }, dragEnabled = viewing == null, modifier = Modifier.weight(1f).fillMaxHeight(), bottomBars = true)
                                bar(true)
                            }
                        } else {
                            ImportGrid(cat, vm, choices, gridState, onView = { viewing = it }, dragEnabled = viewing == null, modifier = Modifier.weight(1f))
                            bar(false)
                        }
                    }
                }
            }

            // 全画面表示は、少し小さいところから広がって現れ、薄くなって消える。消えるあいだは最後に開いていた写真のまま描く
            var lastViewing by remember { mutableStateOf<Uri?>(null) }
            viewing?.let { lastViewing = it }
            AnimatedVisibility(
                visible = viewing != null && cat != null,
                enter = fadeIn(tween(LtMotion.ENTER, easing = LtMotion.enterEasing)) + scaleIn(tween(LtMotion.ENTER, easing = LtMotion.enterEasing), initialScale = 0.92f),
                exit = fadeOut(tween(LtMotion.EXIT, easing = LtMotion.exitEasing)),
            ) {
                val open = lastViewing
                if (open != null && cat != null) {
                    val shots = remember(cat, choices.newOnly) { vm.sections(cat, choices.newOnly).flatMap { it.shots } }
                    ImportViewer(
                        shots = shots,
                        cat = cat,
                        selected = choices.selected,
                        selectedCount = remember(cat, choices) { vm.selectedShots(cat, choices).size },
                        start = open,
                        onToggle = vm::toggle,
                        onClose = { viewing = null },
                    )
                }
            }

            // 選んで閉じるときは、シートの閉じる動き（背景の暗さも一緒に薄くなる）を待ってから外す（Material 3 の標準。F-21）。
            // 下へ払う・外を押して閉じたときも、閉じ終えてから onDismiss が来る
            when (sheet) {
                ImportSheet.CameraDestination -> if (cat != null) CameraDestinationSheet(
                    albums,
                    folders = remember(cat, choices, remembered, albums) { cameraFolders(cat, choices.selected, ImportDest.PerCamera(remembered + choices.cameraDests), albums) },
                    onPickFor = vm::setCameraDestination,
                    onCreateFor = vm::createCameraFolder,
                    oneAlbum = choices.oneAlbum,
                    onOneAlbum = vm::setOneAlbum,
                    selected = choices.destAlbumId,
                    onPick = vm::setDestination,
                    onCreate = vm::createFolder,
                    onDismiss = { sheet = null; vm.closeDestination() },
                )
                ImportSheet.Destination -> DestinationSheet(
                    albums, choices.destAlbumId,
                    onPick = vm::setDestination,
                    onCreate = vm::createFolder,
                    onDismiss = { sheet = null },
                )
                ImportSheet.Tags -> TagSheet(tags, nearTags, choices.tagIds, onToggle = vm::toggleTag, onCreate = vm::createTag, onDismiss = { sheet = null })
                ImportSheet.Geo -> GeoSheet(
                    title = stringResource(R.string.geo_add),
                    state = GeoSheetState.Choose(geoError),
                    // 閉じる動きを待ってから呼ばれる
                    onPickFile = { sheet = null; vm.clearGeoError(); pickTimeline.launch(TIMELINE_TYPES) },
                    onDismiss = { sheet = null; vm.clearGeoError() },
                    hideOnPick = true,
                )
                null -> Unit
            }
            if (conflictCount > 0) {
                LtChoiceDialog(
                    title = pluralStringResource(R.plurals.import_conflict_title, conflictCount, formatCount(conflictCount)),
                    confirmLabel = stringResource(R.string.import_conflict_keep),
                    onConfirm = { conflictCount = 0; start(ConflictPolicy.KeepBoth) },
                    dismissLabel = stringResource(R.string.import_conflict_skip),
                    onDismissChoice = { conflictCount = 0; start(ConflictPolicy.Skip) },
                    onDismissRequest = { conflictCount = 0 },
                )
            }
        }
    }
}

/**
 * 機種ごとの取り込み先。選んだ写真のある機種だけ（まだ選んでいなければ、並んでいる写真の機種すべて）を、カードの機種の順に並べる。
 * 機種の分からない写真（null）は最後
 */
internal fun cameraFolders(cat: ImportCatalog, selected: Set<Uri>, dest: ImportDest, albums: List<AlbumSummary>): List<CameraFolder> {
    val counts = selectedShots(cat, selected).groupingBy { cat.shotCameras[it.primary] }.eachCount()
    val shown = counts.keys.ifEmpty { cat.shots.mapTo(HashSet()) { cat.shotCameras[it.primary] } }
    return (cat.cameras + null).filter { it in shown }.map { camera ->
        CameraFolder(camera, counts[camera] ?: 0, dest.albumFor(camera)?.let { id -> albums.firstOrNull { it.id == id } })
    }
}

/** 取り込み先のチップの名前（「M262」「M262 ほか」）。まだ写真を選んでいないか、決まっていない機種があれば null（2027-01-01 に利用者が決めた） */
@Composable
private fun destinationLabel(folders: List<CameraFolder>): String? {
    if (folders.none { it.count > 0 } || folders.any { it.album == null }) return null
    val names = folders.mapNotNull { it.album }.distinctBy { it.id }.map { it.title }
    return if (names.size == 1) names.single() else stringResource(R.string.camera_more, names.first(), names.size - 1)
}

private enum class ImportSheet { Destination, CameraDestination, Geo, Tags }

/** タイムラインのファイルとして選べる種類 */
private val TIMELINE_TYPES = arrayOf("application/json", "text/*", "application/octet-stream")

@Composable
private fun ImportMenu(
    enabled: Boolean,
    /** 新規をすべて選んでいるか。新規の写真がなければ null（項目を出さない） */
    allNewSelected: Boolean?,
    onToggleAllNew: () -> Unit,
    /** 「新規のみ」で絞っているか */
    newOnly: Boolean,
    onNewOnly: (Boolean) -> Unit,
    mode: RawJpgMode,
    onMode: (RawJpgMode) -> Unit,
    /** 「接続したら通知」の状態。SD カードがなければ null（出さない） */
    notify: Boolean?,
    onNotify: (Boolean) -> Unit,
    /** SD カードの読むフォルダを選び直す。SD を読んでいなければ null（出さない） */
    onPickFolder: (() -> Unit)?,
    onDebugFolder: (() -> Unit)?,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        LtIconButton(R.drawable.ic_more, stringResource(R.string.cd_more), { open = true })
        LtDropdownMenu(open, { open = false }) {
            if (allNewSelected != null) {
                LtMenuItem(stringResource(if (allNewSelected) R.string.import_deselect_all else R.string.import_select_all)) { onToggleAllNew(); open = false }
            }
            if (enabled) {
                CheckMenuItem(stringResource(R.string.import_filter_new_only), newOnly) { onNewOnly(!newOnly); open = false }
                HorizontalDivider(color = LtTheme.colors.divider)
                listOf(
                    RawJpgMode.Both to R.string.import_mode_both,
                    RawJpgMode.JpgOnly to R.string.import_mode_jpg,
                    RawJpgMode.RawOnly to R.string.import_mode_raw,
                ).forEach { (m, label) -> LtMenuItem(stringResource(label), selected = m == mode) { onMode(m); open = false } }
            }
            if (notify != null) {
                if (enabled) HorizontalDivider(color = LtTheme.colors.divider)
                CheckMenuItem(stringResource(R.string.import_menu_notify), notify) { onNotify(!notify); open = false }
            }
            if (onPickFolder != null) {
                // カードの項目（接続したら通知）と同じまとまりに置く
                if (notify == null && enabled) HorizontalDivider(color = LtTheme.colors.divider)
                LtMenuItem(stringResource(R.string.import_pick)) { onPickFolder(); open = false }
            }
            if (onDebugFolder != null) {
                if (enabled || notify != null || onPickFolder != null) HorizontalDivider(color = LtTheme.colors.divider)
                LtMenuItem(stringResource(R.string.import_debug_folder)) { onDebugFolder(); open = false }
            }
        }
    }
}

/** 入・切のある項目。右にチェックの箱を出し、読み上げでも入・切を伝える（F-12） */
@Composable
private fun CheckMenuItem(text: String, checked: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, style = LtTheme.typography.label, color = LtTheme.colors.ink) },
        onClick = onClick,
        trailingIcon = {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(
                    checkedColor = LtTheme.colors.accent,
                    uncheckedColor = LtTheme.colors.inkMuted,
                    checkmarkColor = LtTheme.colors.background,
                ),
            )
        },
        modifier = Modifier.semantics(mergeDescendants = true) {
            role = Role.Checkbox
            toggleableState = ToggleableState(checked)
        },
    )
}

/** 1 行の案内と、次の操作（SD がない、フォルダを選ぶ） */
@Composable
private fun Message(text: String, action: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = LtTheme.dimens.listGutter, vertical = MESSAGE_VERTICAL), verticalArrangement = Arrangement.spacedBy(MESSAGE_GAP)) {
        Text(text, style = LtTheme.typography.body, color = LtTheme.colors.ink)
        action()
    }
}

@Composable
private fun Loading(found: Int) {
    Column(Modifier.fillMaxWidth().padding(horizontal = LtTheme.dimens.listGutter, vertical = MESSAGE_VERTICAL), verticalArrangement = Arrangement.spacedBy(LOADING_GAP)) {
        LinearProgressIndicator(Modifier.fillMaxWidth(), color = LtTheme.colors.accent, trackColor = LtTheme.colors.surfaceVariant)
        if (found > 0) Text(formatCount(found), style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted)
    }
}

@Composable
private fun ImportGrid(
    cat: ImportCatalog,
    vm: ImportViewModel,
    choices: ImportChoices,
    gridState: LazyGridState,
    onView: (Uri) -> Unit,
    dragEnabled: Boolean,
    modifier: Modifier,
    /** 下に操作バーがなく、一覧がナビゲーションバーの上まで流れる（大画面の横長の窓） */
    bottomBars: Boolean = false,
) {
    val sections = remember(cat, choices.newOnly) { vm.sections(cat, choices.newOnly) }
    val headings = rememberDayHeadings(remember(sections) { sections.map { it.date } })
    val shots = remember(sections) { sections.flatMap { it.shots } }
    val byKey = remember(shots) { shots.associateBy { it.primary.uri.toString() } }
    val order = remember(shots) { shots.map { it.primary.uri } }
    val newOnes = remember(shots) { shots.filter { it.status == ShotStatus.New }.map { it.primary.uri }.toSet() }
    // 早送りのつまみの横に出す日付（その位置の見出し）
    val starts = remember(sections, headings) {
        var index = 0
        sections.map { s -> (index to headings.getValue(s.date).full).also { index += 1 + s.shots.size } }
    }
    val labelAt: (Int) -> String? = { i -> starts.lastOrNull { it.first <= i }?.second }
    // 並べているもの（機種と「新規のみ」）。切り替わったコマだけ、前に並べ終えたもの（placed）と違う
    val listed = Listed(cat.chosenCamera, choices.newOnly)
    var placed by remember { mutableStateOf(listed) }
    // 一覧の先頭で「新規のみ」を切り替えたコマだけ、残る写真と見出しを新しい場所へ滑らせる。
    // 機種を切り替えたときは滑らせず、その場で入れ替える（両方の機種にある日の見出しだけが、写真の上を縦に横切っていた。
    // 2026-12-31 に利用者の指摘で直した）。ふだん見出しに動きを付けないのは、上に留まった位置からずれて動くため
    val slide = placed.newOnly != listed.newOnly && placed.camera == listed.camera && !gridState.canScrollBackward
    if (listed != placed) {
        // チップは一覧の途中でも押せるので、切り替えたら先頭から見せる
        SideEffect { gridState.requestScrollToItem(0) }
    }
    LaunchedEffect(listed) {
        withFrameNanos { }
        placed = listed
    }
    BoxWithConstraints(modifier) {
        // スマホは 4 列。大画面と幅の広い窓は 1 枚の大きさ（160 まで）から列を決める（タブレットで 6 列ほど。SPEC 4.10）
        val columns = GridColumns.forImport(LtTheme.window, maxWidth, LtTheme.dimens.gridCellMax)
        LazyVerticalGrid(
            GridCells.Fixed(columns),
            // 横になぞると範囲を選ぶ（縦はスクロール、長押しは全画面表示）
            Modifier.fillMaxSize().dragSelect(
                gridState,
                DragSelectStart.Horizontal,
                itemOf = { byKey[it]?.primary?.uri },
                order = order,
                selected = choices.selected,
                onSelection = vm::setSelected,
                selectable = { it in newOnes },
                enabled = dragEnabled,
            ).pinnedDayRoom(),
            state = gridState,
            contentPadding = (if (bottomBars) WindowInsets.navigationBars.asPaddingValues() else PaddingValues()).withPinnedDay(),
            horizontalArrangement = Arrangement.spacedBy(LtTheme.dimens.importGridGap),
            verticalArrangement = Arrangement.spacedBy(LtTheme.dimens.importGridGap),
        ) {
            sections.forEach { section ->
                stickyHeader(key = dayKey(section.date)) {
                    val newKeys = remember(section) { section.shots.filter { it.status == ShotStatus.New }.map { it.primary.uri } }
                    // 新規がある日だけ、右端に丸いチェック（写真一覧の選択中と同じ。行のどこを押してもよい。2026-11-17）。
                    // 日ごとの枚数は出さない（2026-11-10）
                    DaySelectHeader(
                        headings.getValue(section.date),
                        allSelected = if (newKeys.isEmpty()) null else newKeys.all { it in choices.selected },
                        onToggle = { vm.toggleSection(section) },
                        // 丸を押したときの影は、下の写真の行に少し重なる。写真の下に隠れないよう、前に置く
                        modifier = Modifier.zIndex(1f).animateItem(fadeInSpec = tween(LtMotion.STANDARD), placementSpec = if (slide) tween(LtMotion.ENTER, easing = LtMotion.standardEasing) else null, fadeOutSpec = tween(LtMotion.EXIT)),
                    )
                }
                items(section.shots, key = { it.primary.uri.toString() }) { shot ->
                    ShotThumb(shot, cat, shot.primary.uri in choices.selected, onLongClick = { onView(shot.primary.uri) }, modifier = Modifier.animateItem(fadeInSpec = tween(LtMotion.STANDARD), placementSpec = if (slide) tween(LtMotion.ENTER, easing = LtMotion.standardEasing) else null, fadeOutSpec = tween(LtMotion.EXIT))) { vm.toggle(shot) }
                }
            }
        }
        FastScroller(gridState, labelAt)
    }
}

/** 一覧に並べているもの。camera は絞っている機種（全部なら null） */
internal data class Listed(val camera: String?, val newOnly: Boolean)

/**
 * 絞り込みのチップの行：「新規のみ ×」（絞っているあいだだけ）と、機種のチップ（カードに 2 つ以上あるとき）。どちらもなければ行ごと出さない。
 * 「新規のみ」の入・切はその他メニューに置く。入れたままなのを忘れないよう、入れているあいだはここに出し、押すと外せる
 * （2026-12-31 に利用者が決めた。前は「すべて／新規のみ」をいつも出していた）
 */
@Composable
private fun ImportFilters(cat: ImportCatalog, vm: ImportViewModel, choices: ImportChoices) {
    AnimatedVisibility(
        choices.newOnly || cat.cameras.size > 1,
        enter = expandVertically(tween(LtMotion.STANDARD, easing = LtMotion.standardEasing)) + fadeIn(tween(LtMotion.STANDARD)),
        exit = shrinkVertically(tween(LtMotion.STANDARD, easing = LtMotion.standardEasing)) + fadeOut(tween(LtMotion.EXIT)),
    ) {
        FilterRow(cat, vm, choices)
    }
}

@Composable
private fun FilterRow(cat: ImportCatalog, vm: ImportViewModel, choices: ImportChoices) {
    // チップは画面の右端まで流れる横スクロール（機種が多い・名前が長いとき）。
    // 左右の 12 はスクロールの中に置き、ピルの左端を日付と同じ 16 に、スクロールしきったときの右端も 16 にそろえる
    Row(Modifier.fillMaxWidth().padding(vertical = FILTER_ROW_VERTICAL), verticalAlignment = Alignment.CenterVertically) {
        // 機種を切り替えたら、選んだチップが全部見えるところまで横に流す（2026-12-29 に利用者が決めた）
        val chipScroll = rememberScrollState()
        val placed = remember(cat.cameras) { mutableStateMapOf<String, IntRange>() }
        ShowCameraChip(cat, chipScroll, placed)
        // 機種のチップを流しても隠れないよう、スクロールの外に置く
        AnimatedVisibility(
            choices.newOnly,
            enter = expandHorizontally(tween(LtMotion.STANDARD, easing = LtMotion.standardEasing)) + fadeIn(tween(LtMotion.STANDARD)),
            exit = shrinkHorizontally(tween(LtMotion.STANDARD, easing = LtMotion.standardEasing)) + fadeOut(tween(LtMotion.EXIT)),
        ) {
            LtRemovableTagChip(
                stringResource(R.string.import_filter_new_only),
                onRemove = { vm.setNewOnly(false) },
                modifier = Modifier.padding(start = FILTER_ROW_START),
                description = stringResource(R.string.cd_new_only_clear),
            )
        }
        RingScrollRoom {
            Row(Modifier.weight(1f).horizontalScroll(chipScroll).padding(start = FILTER_ROW_START, end = FILTER_ROW_END), verticalAlignment = Alignment.CenterVertically) {
                // カードに 2 つ以上の機種があれば、機種を切り替える（一覧・取り込み先・取り込みは、選んだ機種の分だけ。SPEC 4.2）
                // 初めはどれも選ばず、全部の写真を並べる。読み込み中も、見つかった機種から出す。
                // 選んである機種をもう一度押すと、選択を外して全部の写真に戻す（2026-12-31 に利用者が決めた）
                if (cat.cameras.size > 1) {
                    cat.cameras.forEach { cam ->
                        LtTagChip(cam, cam == cat.cameraKey, { if (cam == cat.cameraKey) vm.showAllCameras() else vm.setCamera(cam) }, Modifier.onPlaced {
                            val x = it.positionInParent().x.roundToInt()
                            placed[cam] = x..x + it.size.width
                        })
                    }
                }
            }
        }
    }
}

/**
 * 選んだ機種のチップを、見えるところへ流す。開いたときに選んであった機種が先頭なら流さない。
 * 流す動きは、端末の「アニメーションを削除」では、動かずに移る
 */
@Composable
private fun ShowCameraChip(cat: ImportCatalog, scroll: ScrollState, placed: Map<String, IntRange>) {
    val density = LocalDensity.current
    val key = cat.chosenCamera
    var opened by remember { mutableStateOf(false) }
    LaunchedEffect(key, cat.cameras) {
        val first = !opened
        opened = true
        if (key == null) return@LaunchedEffect
        if (first && key == cat.cameras.first()) return@LaunchedEffect
        val chip = snapshotFlow { placed[key]?.takeIf { scroll.viewportSize > 0 } }.filterNotNull().first()
        val start = with(density) { FILTER_ROW_START.roundToPx() }
        val target = chipScrollTarget(scroll.value, scroll.viewportSize, chip.first + start, chip.last + start, with(density) { CHIP_PEEK.roundToPx() })
        if (target == scroll.value) return@LaunchedEffect
        if (first) scroll.scrollTo(target) else scroll.animateScrollTo(target, tween(LtMotion.ENTER, easing = LtMotion.standardEasing))
    }
}

/**
 * 横に流れる行で、start〜end のチップが全部見えるようにする位置（px）。もう見えていれば今のまま。
 * peek はチップの外に空ける幅（隣のチップが続いていると分かるように）。行の端を越える分は、スクロールの側で止まる
 */
internal fun chipScrollTarget(current: Int, viewport: Int, start: Int, end: Int, peek: Int): Int = when {
    // 行より長いチップは、先頭をそろえる
    start < current || end - start > viewport -> (start - peek).coerceAtLeast(0)
    end > current + viewport -> (end + peek - viewport).coerceAtMost(start)
    else -> current
}

/** 選んだチップを見えるところへ流したときに、隣のチップをのぞかせる幅 */
private val CHIP_PEEK = 24.dp

// 並べ方の空き（役割の合うトークンがないので、画面の中の値。F-15）
/** 案内の 1 行（SD がない、フォルダを選ぶ）と読み込み中の、上下の空き */
private val MESSAGE_VERTICAL = 24.dp
/** 案内の文と次の操作の間 */
private val MESSAGE_GAP = 16.dp
/** 読み込み中の進捗バーと見つけた数の間 */
private val LOADING_GAP = 10.dp
/** フィルターの行の上下の空き */
private val FILTER_ROW_VERTICAL = 4.dp
/** チップの左右の空き（スクロールの中。チップの透明な余白 4 と足して、ピルの端を画面の端から 16 にそろえる） */
private val FILTER_ROW_START = 12.dp
private val FILTER_ROW_END = 12.dp
/** 下部バーの「n 枚を選択」と容量の行の間 */
private val SUMMARY_LINE_GAP = 2.dp
/** 下部バーの枚数と「インポート」の間 */
private val SUMMARY_TO_BUTTON = 12.dp

@Composable
private fun ShotThumb(shot: Shot<SdFile>, cat: ImportCatalog, selected: Boolean, onLongClick: () -> Unit, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    val p = shot.primary
    val state = when {
        shot.status == ShotStatus.Imported -> SelectState.Imported
        shot.status == ShotStatus.Unsupported -> SelectState.Unavailable
        selected -> SelectState.Selected
        else -> SelectState.Unselected
    }
    SelectableThumb(
        source = p.thumbSource(),
        state = state,
        label = p.name,
        onToggle = onToggle,
        modifier = modifier,
        videoDuration = cat.durations[p]?.let { formatDuration(it) },
        badge = FileKind.extensionOf(p.name).uppercase(),
        onLongClick = onLongClick,
    )
}

@Composable
private fun ImportBar(
    source: SourceState,
    cat: ImportCatalog,
    vm: ImportViewModel,
    choices: ImportChoices,
    dest: ImportDest,
    /** 取り込み先のチップの名前。まだ決まっていなければ null */
    destination: String?,
    tags: List<io.github.lighttable.data.db.TagEntity>,
    geo: GeoState,
    onDestination: () -> Unit,
    onGeo: () -> Unit,
    onTags: () -> Unit,
    onImport: () -> Unit,
    /** 右の列に縦に並べる（大画面の横長の窓。SPEC 4.10） */
    side: Boolean = false,
) {
    val plan = remember(cat, choices) { vm.plan(cat, choices) }
    val shots = remember(cat, choices) { vm.selectedShots(cat, choices).size }
    // 空き容量が足りないあいだは、サイズの代わりに「空き容量があと n 必要です」を出し、インポートを無効にする（SPEC 4.2。2026-12-29 に利用者が決めた。前は「必要な容量 / 空き」）
    val free by vm.freeSpace.collectAsStateWithLifecycle()
    val starting by vm.starting.collectAsStateWithLifecycle()
    val shortage = remember(plan, free) { vm.shortage(plan, free) }
    val chips: @Composable () -> Unit = {
        LtFieldChip(
            R.drawable.ic_folder,
            // 決まっていないときに赤で促すのは、写真を選んでから（何も選んでいないうちは「取り込み先」とだけ出す。2027-01-01 に利用者が決めた）
            destination ?: stringResource(if (shots > 0) R.string.import_destination_choose else R.string.destination_title),
            onClick = onDestination,
            attention = destination == null && shots > 0,
        )
        when (geo) {
            GeoState.Off -> LtFieldChip(R.drawable.ic_pin, stringResource(R.string.geo_add), onClick = onGeo)
            GeoState.Loading -> LtFieldChip(R.drawable.ic_pin, stringResource(R.string.geo_timeline), onClick = onGeo, loading = true)
            is GeoState.Ready -> LtFieldChip(R.drawable.ic_pin, geo.name, onClick = vm::clearGeo, set = true, clearDescription = stringResource(R.string.cd_geo_clear))
        }
        tags.filter { it.id in choices.tagIds }.forEach { t -> LtRemovableTagChip(t.name, onRemove = { vm.toggleTag(t.id) }) }
        LtAddTagChip(stringResource(R.string.import_tag_add), onClick = onTags)
    }
    val summary: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(SUMMARY_LINE_GAP)) {
            FitText(
                pluralStringResource(R.plurals.import_selected_count, shots, formatCount(shots)),
                pluralStringResource(R.plurals.selected_short, shots, formatCount(shots)),
                style = LtTheme.typography.emphasis,
                color = LtTheme.colors.ink,
            )
            if (shortage != null) {
                Text(
                    stringResource(R.string.import_space_short, formatSize(shortage.missingBytes)),
                    style = LtTheme.typography.meta,
                    color = LtTheme.colors.ink,
                )
            } else if (plan.copies.isNotEmpty()) {
                val size = stringResource(R.string.size_approx, formatSize(plan.copies.sumOf { it.file.sizeBytes }))
                Text(stringResource(R.string.meta_join, size, io.github.lighttable.importer.ImportPlanner.formatLabel(plan.copies)), style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted)
            }
        }
    }
    // 無効の理由を読み上げでも伝える（ボタンは「無効」と読まれる）
    val spaceShort = stringResource(R.string.cd_import_space_short)
    val button: @Composable (Modifier, PaddingValues) -> Unit = { modifier, touch ->
        LtPrimaryButton(
            stringResource(R.string.import_button),
            onImport,
            modifier = modifier.then(if (shortage != null) Modifier.semantics { stateDescription = spaceShort } else Modifier),
            icon = R.drawable.ic_download,
            enabled = plan.copies.isNotEmpty() && shortage == null && canStart(source, cat, dest, geo, starting, selectedCameras(cat, choices.selected), hasUnread(cat, choices.selected)),
            touchExtra = touch,
        )
    }
    if (side) {
        // 右の列：上に取り込み先・位置・タグ（入るだけ並べて折り返す）、下に枚数・容量と、幅いっぱいの「インポート」
        SidePanel(Modifier.width(LtTheme.dimens.importPanelLarge).fillMaxHeight()) {
            ChipFlow(content = chips)
            Spacer(Modifier.weight(1f))
            summary(Modifier.fillMaxWidth())
            button(Modifier.fillMaxWidth(), BottomActionBarDefaults.FullWidthButtonTouch)
        }
        return
    }
    BottomActionBar {
        // 取り込み先・位置・タグを 1 行のチップにまとめる（写真の見える範囲を広げるため。2026-11-13）
        ChipRow(content = chips)
        SummaryAndButton(
            shortCount = pluralStringResource(R.plurals.selected_short, shots, formatCount(shots)),
            gap = SUMMARY_TO_BUTTON,
            summary = { summary(Modifier) },
            // バーの右と下の余白も押せるようにする（親指で押す場所なので、押し外しを減らす）
            button = { button(Modifier, BottomActionBarDefaults.EndButtonTouch) },
        )
    }
}
