package io.github.lighttable.ui.navigation

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptionsBuilder
import io.github.lighttable.ui.appContainer
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import io.github.lighttable.BuildConfig
import io.github.lighttable.data.media.MediaAccess
import io.github.lighttable.data.media.MediaPermission
import io.github.lighttable.ui.album.PhotoListScreen
import io.github.lighttable.ui.album.TagPhotosScreen
import io.github.lighttable.ui.catalog.CatalogScreen
import io.github.lighttable.ui.edit.EditScreen
import io.github.lighttable.ui.folders.FolderPickerScreen
import io.github.lighttable.ui.importer.ImportProgressScreen
import io.github.lighttable.ui.importer.ImportScreen
import io.github.lighttable.ui.library.LibraryScreen
import io.github.lighttable.ui.onboarding.OnboardingScreen
import io.github.lighttable.ui.settings.CameraDestinationsScreen
import io.github.lighttable.ui.settings.LicenseTextScreen
import io.github.lighttable.ui.settings.LicensesScreen
import io.github.lighttable.ui.settings.SdCardsScreen
import io.github.lighttable.ui.settings.SettingsScreen
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.viewer.ViewerScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * アプリ全体の画面遷移（SPEC 4.8）。
 * - 下の階層へ進む：横に少しずれながら入れ替わる（共有軸）
 * - 戻る：今の画面が縮んでカードになり、指に付いて動く。離すと右の外へ飛んでいく。前の画面は、はじめから
 *   後ろにそのまま見える（BackPreview.kt）。戻るジェスチャーは、すべての画面で NavHost の予測型が受ける（戻り先を先に組み立てる）
 * - 写真一覧 → ビューア：押した写真がそのまま広がる（共有要素）。一覧は薄くなる。閉じると、今見ていた写真の位置へ戻る
 * - 取り込みの進捗：インポートの画面の中で、中身と入れ替わる（少し小さいところから現れる。ImportScreen）。
 *   取り込み中にライブラリの「取り込む」や SD の通知から開いたときは、ライブラリの上に進捗の画面を開く（同じく少し小さいところから現れる）
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun LtNavHost(openRequest: OpenRequest? = null, onOpened: () -> Unit = {}) {
    val nav = rememberNavController()
    // 画面上の戻る矢印など：ジェスチャーと同じ予測型の経路で戻る（SPEC 4.8）
    val gestureBack = rememberGestureBack()
    // 押した画面がいちばん上にあるときだけ戻る。閉じていく途中の画面（200ms の動きのあいだも押せる）で続けて押しても、
    // さらに前の画面まで戻らない（写真一覧で 2 回押すと、2 回目がライブラリからアプリの外へ出ていた。J-4）
    fun back(entry: NavBackStackEntry): () -> Unit = { if (nav.currentBackStackEntry?.id == entry.id) gestureBack() }
    // 確認のあとに閉じる、閉じる処理が画面の中にあるときなど、画面の都合で戻る（予測型の戻るを通さない）。
    // その画面がいちばん上にあるときだけ戻る。閉じていく途中の画面がもう一度呼んでも（ビューアを続けて上下にスワイプしたなど）、
    // さらに前の画面まで戻らない（ライブラリより前まで戻ると、画面が真っ白になる）
    fun pop(entry: NavBackStackEntry): () -> Unit = { if (nav.currentBackStackEntry?.id == entry.id) nav.popBackStack() }
    // 押した画面がいちばん上にあるときだけ進む。行やボタンを素早く 2 回押しても、同じ画面を 2 枚積まない（J-5）。
    // 戻る動きのあいだ（戻り先がもういちばん上）は今までどおり押せる
    fun go(entry: NavBackStackEntry, navigate: () -> Unit) {
        if (nav.currentBackStackEntry?.id == entry.id) navigate()
    }
    // 写真の共有要素は、ビューアが見えている（開く・閉じる途中を含む）ときだけつなぐ。
    // 写真一覧からライブラリへ戻るときにもつないだままだと、戻るジェスチャーを離した瞬間に一覧がぱっと消える
    val visible by nav.visibleEntries.collectAsState()
    val viewerInvolved = visible.any { it.isViewer() }
    val context = LocalContext.current
    // 写真の権限がまったくないときは、初回の説明から始める（一部だけ許可のときはライブラリで案内する）
    val start: Any = remember { if (MediaPermission.access(context) == MediaAccess.Denied) OnboardingRoute else LibraryRoute }
    // 写真一覧やビューアを開いたまま端末の設定で写真の許可を取り消すと、プロセスが終わり、履歴から戻ると画面の並びがそのまま戻る。
    // 許可のないまま写真の画面が出ないように、前に出たときに許可がなければライブラリまで戻す（ライブラリのお知らせで許可を求める。J-7）
    LifecycleResumeEffect(Unit) {
        val top = nav.currentBackStackEntry?.destination
        if (top != null && returnsToLibrary(MediaPermission.access(context), top.hasRoute<LibraryRoute>() || top.hasRoute<OnboardingRoute>())) {
            nav.popBackStack<LibraryRoute>(inclusive = false)
        }
        onPauseOrDispose { }
    }
    // インポートを開く。取り込みが待っているか動いているあいだは、インポートの代わりにその進捗の画面を開く
    // （取り込みは 1 つずつ。同じ写真を二重にコピーしないため。ImportRunner）
    val container = appContainer()
    val importRunner = container.importRunner
    suspend fun openImport(builder: NavOptionsBuilder.() -> Unit = {}) {
        nav.navigate(importRouteFor(importRunner.activeJob())) { builder(); launchSingleTop = true }
    }
    // 通知から開くインポート。インポートの画面がもう開いていて取り込みが動いていなければ、作り直さずにその画面へ戻す。
    // ライブラリまで下ろしてから開き直すと、新しい画面になって選んだ写真と取り込み先が初めに戻っていた（J-19）
    suspend fun openImportFromNotification() {
        val importStacked = runCatching { nav.getBackStackEntry<ImportRoute>() }.isSuccess
        if (reusesImport(importRunner.activeJob(), importStacked)) {
            nav.popBackStack<ImportRoute>(inclusive = false)
        } else {
            openImport { popUpTo<LibraryRoute>() }
        }
    }
    // 取り込み中の通知から開く進み具合（K-16）。もう終わっていれば、アプリを開くだけにする
    suspend fun openProgressFromNotification() {
        val job = importRunner.activeJob()
        when (progressOpening(job, runCatching { nav.getBackStackEntry<ImportRoute>() }.isSuccess)) {
            ProgressOpening.Nothing -> Unit
            ProgressOpening.BackToImport -> nav.popBackStack<ImportRoute>(inclusive = false)
            ProgressOpening.Open -> nav.navigate(importRouteFor(job)) { popUpTo<LibraryRoute>(); launchSingleTop = true }
        }
    }
    val navScope = rememberCoroutineScope()
    val onImport: () -> Unit = remember(navScope) { { navScope.launch { openImport() } } }
    // 編集を開いているときに通知から開くもの。編集が破棄の確認を出し、「破棄」なら開く（J-1）
    var afterEdit by remember { mutableStateOf<(() -> Unit)?>(null) }
    // 通知（SD の接続）から開いたら、ライブラリの上にインポートを開く。初回の説明の途中なら、そちらを先に済ませてもらう。
    // 編集を開いているときは、変更があれば編集の破棄の確認を出してから開く（黙って編集を捨てない。J-1）
    LaunchedEffect(openRequest) {
        val request = openRequest ?: return@LaunchedEffect
        // ライブラリが下に積まれているか（積まれていなければ例外になる）
        val hasLibrary = runCatching { nav.getBackStackEntry<LibraryRoute>() }.isSuccess
        val open: suspend () -> Unit = {
            when (request) {
                OpenRequest.Import -> openImportFromNotification()
                OpenRequest.ImportProgress -> openProgressFromNotification()
            }
        }
        // 取り込みがもう終わっていれば、開くものがないので、編集に破棄の確認も出さない
        val nothing = request == OpenRequest.ImportProgress && importRunner.activeJob() == null
        if (hasLibrary && !nothing) {
            if (nav.currentBackStackEntry?.destination?.hasRoute<EditRoute>() == true) {
                afterEdit = { navScope.launch { open() } }
            } else {
                open()
            }
        }
        onOpened()
    }

    val backdrop = remember { ViewerBackdrop() }
    // 戻るときの動き（BackPreview.kt）：戻ることで退いている画面と、指の位置
    val graphics = LocalGraphicsContext.current
    val backGesture = remember(graphics) { BackGesture(navScope, graphics) }
    DisposableEffect(nav, backGesture) {
        // バックスタックが替わったその場で呼ばれる（組み立てを待たない）
        val listener = NavController.OnDestinationChangedListener { c, _, _ -> c.currentBackStackEntry?.let { backGesture.onTop(it.id, c.previousBackStackEntry?.id) } }
        nav.addOnDestinationChangedListener(listener)
        onDispose { nav.removeOnDestinationChangedListener(listener) }
    }
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    LaunchedEffect(dispatcher, backGesture) {
        dispatcher?.transitionState?.collect { state ->
            if (state is NavigationEventTransitionState.InProgress) backGesture.onMove(state.latestEvent) else backGesture.onRelease()
        }
    }
    SharedTransitionLayout(Modifier.backCards(backGesture, LocalView.current, LtTheme.colors.backScrim)) {
        CompositionLocalProvider(
            LocalSharedTransition provides this,
            LocalViewerBackdrop provides backdrop,
            LocalBackGesture provides backGesture,
        ) {
            NavHost(
                nav,
                startDestination = start,
                modifier = Modifier.fillMaxSize().background(LtTheme.colors.background),
                enterTransition = { axisIn(forward = true) },
                exitTransition = { axisOut(forward = true) },
                // 戻る：前の画面ははじめからそのまま見え、今の画面がカードになって退く（BackPreview.kt の backCards が動かす）
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { ExitTransition.None },
                // 戻るジェスチャー（予測型）の動き。ビューアから戻るときは、写真が一覧へ縮んで戻る（共有要素）。
                // 各画面の中の戻る（選択の解除、インポートの全画面表示を閉じるなど）は、各画面の BackHandler が先に受ける
                // ビューアから戻るときは、下の一覧ははじめから濃いまま（上下のスワイプで閉じるときと同じ）
                predictivePopEnterTransition = { _ -> if (initialState.isEdit()) fadeIn(tween(LtMotion.ENTER)) else EnterTransition.None },
                predictivePopExitTransition = { _ ->
                    if (initialState.isViewer() || initialState.isEdit()) fadeOut(tween(LtMotion.ENTER)) else ExitTransition.None
                },
            ) {
                screen<OnboardingRoute> { entry ->
                    OnboardingScreen(
                        onGranted = { all ->
                            go(entry) {
                                nav.navigate(LibraryRoute) { popUpTo<OnboardingRoute> { inclusive = true } }
                                // 初めてなら、続けて表示するフォルダを選んでもらう。選んだ写真だけの許可なら、ライブラリのお知らせで
                                // 「すべて許可」を求める（フォルダの一覧が選んだ写真のあるものだけになるので、まだ選ばせない。J-17）
                                if (all) nav.navigate(FolderPickerRoute)
                            }
                        },
                    )
                }
                screen<LibraryRoute> { entry ->
                    LibraryScreen(
                        onOpen = { kind, id -> go(entry) { nav.navigate(PhotoListRoute(kind, id)) } },
                        onOpenPhoto = { kind, id, photoId -> go(entry) { nav.navigate(ViewerRoute(kind, id, photoId = photoId)) } },
                        onImport = onImport,
                        onShowFolder = { go(entry) { nav.navigate(FolderPickerRoute) } },
                        onSettings = { go(entry) { nav.navigate(SettingsRoute) } },
                    )
                }
                screen<FolderPickerRoute> { entry ->
                    FolderPickerScreen(onBack = back(entry), onDone = pop(entry))
                }
                screen<ImportRoute> { entry ->
                    // 取り込みを始めたあとの進捗は、インポートの画面の中に出す（上に積まない。戻るジェスチャーで下のライブラリが見えるように。SPEC 4.2）
                    ImportScreen(
                        onBack = back(entry),
                        onOpenAlbum = { id -> go(entry) { nav.navigate(PhotoListRoute(SourceKind.Album, id.toString())) { popUpTo<LibraryRoute>() } } },
                    )
                }
                screen<ImportProgressRoute>(
                    enterTransition = { fadeIn(tween(LtMotion.ENTER, easing = LtMotion.enterEasing)) + scaleIn(tween(LtMotion.ENTER, easing = LtMotion.enterEasing), initialScale = 0.96f) },
                ) { entry ->
                    val r = entry.toRoute<ImportProgressRoute>()
                    ImportProgressScreen(
                        r.jobId,
                        // 閉じる：すぐ下のライブラリへ戻る（進捗の画面はいつもライブラリの上に開く）
                        onClose = { if (!nav.popBackStack<LibraryRoute>(inclusive = false)) back(entry)() },
                        onOpenAlbum = { id -> go(entry) { nav.navigate(PhotoListRoute(SourceKind.Album, id.toString())) { popUpTo<LibraryRoute>() } } },
                        // 中止で取り消したら、進捗の画面をインポートの画面に替える（下にインポートの画面は積まれていない。J-9）
                        onCancelled = { nav.navigate(ImportRoute) { popUpTo<LibraryRoute>(); launchSingleTop = true } },
                    )
                }
                screen<PhotoListRoute>(
                    // ビューアへ行くときは、一覧はその場で薄くなる（写真は共有要素で動く）。
                    // ビューアから戻るときは、一覧ははじめから濃いまま下に置き、上のビューアだけが薄く消える（2026-11-18）。
                    // 一覧も薄いところから濃くすると、閉じかけのビューアにうっすら見せていた一覧（ViewerBackdrop）が、
                    // 離した直後に一度薄くなってから濃くなっていた（薄い一覧の上に薄くなりかけのビューアが重なり、足すとへこむ）
                    exitTransition = {
                        if (targetState.isViewer()) fadeOut(tween(LtMotion.ENTER)) else axisOut(forward = true)
                    },
                ) { entry ->
                    val route = entry.toRoute<PhotoListRoute>()
                    // ビューアで最後に見ていた写真（戻ったとき、一覧をその写真の位置へ）
                    val returnTo = remember(entry) { entry.savedStateHandle.remove<Long>(RETURN_PHOTO) }
                    CompositionLocalProvider(LocalNavAnimation provides if (viewerInvolved) this else null) {
                        PhotoListScreen(
                            kind = route.kind,
                            id = route.id,
                            returnTo = returnTo,
                            onBack = back(entry),
                            onOpen = { photoId, stills -> go(entry) { nav.navigate(ViewerRoute(route.kind, route.id, photoId, stills)) } },
                            onImport = onImport,
                            onPickPhotos = { go(entry) { nav.navigate(TagPhotosRoute(route.id.toLong())) } },
                        )
                    }
                }
                screen<TagPhotosRoute> { entry ->
                    TagPhotosScreen(entry.toRoute<TagPhotosRoute>().tagId, onBack = back(entry), onDone = pop(entry))
                }
                screen<ViewerRoute>(
                    backPreview = false,
                    enterTransition = { fadeIn(tween(LtMotion.ENTER)) },
                    exitTransition = { fadeOut(tween(LtMotion.EXIT)) },
                    popEnterTransition = { fadeIn(tween(LtMotion.ENTER)) },
                    popExitTransition = { fadeOut(tween(LtMotion.ENTER)) },
                ) { entry ->
                    val r = entry.toRoute<ViewerRoute>()
                    // 編集から戻ったときに表示する写真（編集の書き出しが表紙になった写真）
                    val edited by entry.savedStateHandle.getStateFlow<Long?>(EDITED_PHOTO, null).collectAsState()
                    CompositionLocalProvider(LocalNavAnimation provides this) {
                        ViewerScreen(
                            r.kind, r.id, r.photoId,
                            stillsOnly = r.stillsOnly,
                            onBack = back(entry),
                            // 上下のスワイプで閉じるときは、予測型を通さずにすぐ戻る。予測型を通すと、離してから写真が一瞬止まり、
                            // 戻り先とは逆へ少し動いてから一覧へ向かう（引いていた戻るを確定させるときに、共有要素の動きが始め直される）
                            onDismiss = pop(entry),
                            onCurrent = { id -> nav.previousBackStackEntry?.savedStateHandle?.set(RETURN_PHOTO, id) },
                            onEdit = { id, aspect, key -> go(entry) { nav.navigate(EditRoute(id, aspect, key)) } },
                            edited = edited,
                            onEditedShown = { entry.savedStateHandle[EDITED_PHOTO] = null },
                        )
                    }
                }
                // 編集はビューアの上で薄く出入りする。戻るときは、写真が切り抜き枠の位置からビューアの位置へ動く（共有要素）
                screen<EditRoute>(
                    backPreview = false,
                    enterTransition = { fadeIn(tween(LtMotion.ENTER)) },
                    exitTransition = { fadeOut(tween(LtMotion.EXIT)) },
                    popEnterTransition = { fadeIn(tween(LtMotion.ENTER)) },
                    popExitTransition = { fadeOut(tween(LtMotion.ENTER)) },
                ) { entry ->
                    val r = entry.toRoute<EditRoute>()
                    CompositionLocalProvider(LocalNavAnimation provides this) {
                        EditScreen(
                            r.photoId,
                            leadAspect = r.aspect,
                            leadKey = r.previewKey,
                            onClose = pop(entry),
                            onSaved = { id ->
                                if (nav.currentBackStackEntry?.id == entry.id) {
                                    nav.previousBackStackEntry?.savedStateHandle?.set(EDITED_PHOTO, id)
                                    nav.popBackStack()
                                }
                            },
                            leaveRequested = afterEdit != null,
                            onLeave = { go ->
                                val open = afterEdit
                                afterEdit = null
                                if (go) open?.invoke()
                            },
                        )
                    }
                }
                screen<SettingsRoute> { entry ->
                    SettingsScreen(
                        onBack = back(entry),
                        onDestinations = { go(entry) { nav.navigate(CameraDestinationsRoute) } },
                        onSdCards = { go(entry) { nav.navigate(SdCardsRoute) } },
                        onLicenses = { go(entry) { nav.navigate(LicensesRoute) } },
                        onCatalog = if (BuildConfig.DEBUG) ({ go(entry) { nav.navigate(CatalogRoute) } }) else null,
                    )
                }
                screen<CameraDestinationsRoute> { entry -> CameraDestinationsScreen(onBack = back(entry)) }
                screen<SdCardsRoute> { entry -> SdCardsScreen(onBack = back(entry)) }
                screen<LicensesRoute> { entry ->
                    LicensesScreen(onBack = back(entry), onOpen = { title, file -> go(entry) { nav.navigate(LicenseTextRoute(title, file)) } })
                }
                screen<LicenseTextRoute> { entry ->
                    val r = entry.toRoute<LicenseTextRoute>()
                    LicenseTextScreen(r.title, r.file, onBack = back(entry))
                }
                if (BuildConfig.DEBUG) {
                    screen<CatalogRoute> { entry -> CatalogScreen(back(entry)) }
                }
            }
        }
    }
}

/**
 * 画面上の戻る矢印から、戻るジェスチャーと同じ経路（NavHost の予測型）で戻る関数。
 * 引き始め（started）から離す（completed）までに数コマ置く。この間に戻り先の画面が組み立てられるので、
 * 動きの最初の重いコマが 200ms の動きにかぶらない。popBackStack() を直接呼ぶと、そのコマが動きにかぶる
 */
@Composable
private fun rememberGestureBack(): () -> Unit {
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    val input = remember { DirectNavigationEventInput() }
    DisposableEffect(dispatcher, input) {
        dispatcher?.addInput(input)
        onDispose { dispatcher?.removeInput(input) }
    }
    val scope = rememberCoroutineScope()
    val running = remember { booleanArrayOf(false) }
    return remember(scope, input) {
        {
            if (!running[0]) {
                running[0] = true
                scope.launch {
                    try {
                        input.backStarted(NavigationEvent())
                        repeat(BACK_PREPARE_FRAMES) { withFrameNanos { } }
                        input.backCompleted()
                    } catch (e: CancellationException) {
                        input.backCancelled()
                        throw e
                    } finally {
                        running[0] = false
                    }
                }
            }
        }
    }
}

/** 戻るの引き始めから離すまでに置くコマ数（実際のジェスチャーは約 50ms） */
private const val BACK_PREPARE_FRAMES = 3

private const val RETURN_PHOTO = "viewer_photo"
private const val EDITED_PHOTO = "edited_photo"

/** インポートを開くときの行き先。取り込みが待っているか動いていれば（activeJob）、その進捗の画面（J-14） */
internal fun importRouteFor(activeJob: Long?): Any = if (activeJob != null) ImportProgressRoute(activeJob) else ImportRoute

/**
 * 通知からインポートを開くとき、もう開いているインポートの画面（importStacked）へ戻すか。取り込みが待っているか動いていれば（activeJob）、
 * 今までどおり進捗の画面を開く（J-14）。そうでなければ作り直さない（選んだ写真と取り込み先を残す。J-19）
 */
internal fun reusesImport(activeJob: Long?, importStacked: Boolean): Boolean = activeJob == null && importStacked

/** 取り込み中の通知を押したときの開き方（K-16） */
internal enum class ProgressOpening { Nothing, BackToImport, Open }

/**
 * 取り込み（activeJob）がもう終わっていれば何もしない。インポートの画面が開いていれば（importStacked）、進み具合はその中に出ているので
 * （SPEC 4.2）、そこへ戻る。どちらでもなければ、進み具合の画面を開く
 */
internal fun progressOpening(activeJob: Long?, importStacked: Boolean): ProgressOpening = when {
    activeJob == null -> ProgressOpening.Nothing
    importStacked -> ProgressOpening.BackToImport
    else -> ProgressOpening.Open
}

/** 前に出たときにライブラリまで戻すか：写真の許可がなく、いちばん上がライブラリでも初回の説明でもない（topIsHome でない）とき（J-7） */
internal fun returnsToLibrary(access: MediaAccess, topIsHome: Boolean): Boolean = access == MediaAccess.Denied && !topIsHome

private fun NavBackStackEntry.isViewer(): Boolean = destination.hasRoute<ViewerRoute>()

private fun NavBackStackEntry.isEdit(): Boolean = destination.hasRoute<EditRoute>()

/** 進むとき、入る画面：右から少しずれて濃くなる（Material の shared axis。出る画面が消えてから現れる） */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.axisIn(forward: Boolean): EnterTransition =
    fadeIn(tween(LtMotion.ENTER - AXIS_FADE_OUT, delayMillis = AXIS_FADE_OUT, easing = LtMotion.enterEasing)) +
        slideInHorizontally(tween(LtMotion.ENTER, easing = LtMotion.standardEasing)) { w -> (if (forward) w else -w) / AXIS_SHIFT }

/** 進むとき、出る画面：左へ少しずれて、すぐ薄くなる */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.axisOut(forward: Boolean): ExitTransition =
    fadeOut(tween(AXIS_FADE_OUT, easing = LtMotion.exitEasing)) +
        slideOutHorizontally(tween(LtMotion.ENTER, easing = LtMotion.standardEasing)) { w -> (if (forward) -w else w) / AXIS_SHIFT }

/** ずらす量は画面の幅の 1/10（大きく滑らせず、向きだけ伝える） */
private const val AXIS_SHIFT = 10

/** 出る画面は最初の 90ms で消え、入る画面はそのあとに現れる（2 つの画面の文字が重ならない） */
private const val AXIS_FADE_OUT = 90

/**
 * 画面（destination）。地を不透明にする。戻るときに縮む画面の下に、前の画面が透けて重ならないように。
 * 戻るときの動きは、指定しなければ NavHost の既定（前の画面はそのまま、今の画面は [backPreview] ならカードになって退く。BackPreview.kt）。
 * Navigation の composable の既定（戻るときも進むときの動きを使う）にはしない。
 * [backPreview] が false の画面（ビューア・編集）は、戻るときも自分の動きを使う
 */
private inline fun <reified T : Any> NavGraphBuilder.screen(
    backPreview: Boolean = true,
    noinline enterTransition: (AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition?)? = null,
    noinline exitTransition: (AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition?)? = null,
    noinline popEnterTransition: (AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition?)? = null,
    noinline popExitTransition: (AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition?)? = null,
    noinline content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit,
) {
    composable<T>(
        enterTransition = enterTransition,
        exitTransition = exitTransition,
        popEnterTransition = popEnterTransition,
        popExitTransition = popExitTransition,
    ) { entry ->
        val scope = this
        if (backPreview) {
            BackPreviewScreen(entry) { scope.content(entry) }
        } else {
            Box(Modifier.fillMaxSize().background(LtTheme.colors.background)) { scope.content(entry) }
        }
    }
}
