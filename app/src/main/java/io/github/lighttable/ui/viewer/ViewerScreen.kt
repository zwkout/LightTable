package io.github.lighttable.ui.viewer

import io.github.lighttable.ui.components.textFocusRing
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import io.github.lighttable.ui.theme.LtMotion
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import io.github.lighttable.ui.components.LtDropdownMenu
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import io.github.lighttable.AppContainer
import io.github.lighttable.R
import io.github.lighttable.ui.format.formatCount
import io.github.lighttable.ui.format.rememberPhotoLabel
import io.github.lighttable.ui.format.shotLocalTime
import io.github.lighttable.edit.EditNaming
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.data.db.TagEntity
import io.github.lighttable.data.media.MediaStoreSource
import io.github.lighttable.data.repo.PhotoQuery
import io.github.lighttable.data.repo.TagRepository
import io.github.lighttable.exif.ExifFormat
import io.github.lighttable.exif.FileKind
import io.github.lighttable.exif.RawPairing
import io.github.lighttable.image.MediaThumbnail
import io.github.lighttable.image.RawPreview
import io.github.lighttable.image.CachedThumb
import io.github.lighttable.image.ThumbCache
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.lighttable.ui.appContainer
import io.github.lighttable.ui.components.AllowRotation
import io.github.lighttable.ui.components.RotationRule
import io.github.lighttable.ui.components.ChipRow
import io.github.lighttable.ui.components.HideSystemBars
import io.github.lighttable.ui.components.LtActionBar
import io.github.lighttable.ui.components.LtActionButton
import io.github.lighttable.ui.components.LtAddTagChip
import io.github.lighttable.ui.components.LtIconButton
import io.github.lighttable.ui.components.LtRemovableTagChip
import io.github.lighttable.ui.components.LtBottomSheet
import io.github.lighttable.ui.components.SheetTitle
import io.github.lighttable.ui.components.TagSheet
import io.github.lighttable.ui.components.thumbCacheKey
import io.github.lighttable.ui.components.thumbModel
import io.github.lighttable.ui.components.rememberSheetPick
import io.github.lighttable.ui.format.formatSize
import io.github.lighttable.ui.navigation.SourceKind
import io.github.lighttable.ui.navigation.aboveSharedPhotos
import io.github.lighttable.ui.navigation.sharedPhoto
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.ltPagerFling
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import io.github.lighttable.geo.PlaceRange
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import io.github.lighttable.ui.navigation.LocalViewerBackdrop
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import androidx.compose.animation.EnterExitState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import io.github.lighttable.ui.navigation.LocalNavAnimation
import io.github.lighttable.ui.album.galleryPhotos
import io.github.lighttable.ui.album.gallerySections
import androidx.compose.foundation.layout.PaddingValues

/** stillsOnly はギャラリーから開いたとき。ギャラリーと同じく静止画だけを並べる（同じ並び・同じ枚数） */
class ViewerViewModel(private val c: AppContainer, kind: SourceKind, id: String, stillsOnly: Boolean = false) : ViewModel() {
    /** カメラ・タグから開いたときは、別のフォルダの写真と束ねたショットの全ファイルを版に並べる（SPEC 3.4） */
    private val showsShots = kind == SourceKind.Camera || kind == SourceKind.Tag
    private val query = when (kind) {
        SourceKind.Album -> PhotoQuery.Album(id.toLong())
        SourceKind.Tag -> PhotoQuery.Tag(id.toLong())
        SourceKind.Camera -> PhotoQuery.Camera(id.ifEmpty { null })
        SourceKind.Place -> PhotoQuery.Place(PlaceRange.decode(id) ?: PlaceRange.NOWHERE)
    }
    /**
     * 組の一部をゴミ箱に移すあいだ、一覧を前のままにしておく。索引の更新は、消えたファイルの行を外すのと、残ったファイルを
     * 代表にするのが別々に書かれるので、途中の一覧ではその写真が抜け、ビューアが隣の写真へ移ってしまうため。
     * 表紙の固定を変えるあいだも止める（setCoverPinned）
     */
    private val holding = MutableStateFlow(false)
    val photos: StateFlow<List<PhotoEntity>?> = c.photos.observe(query)
        // ギャラリーから開いたときは、ギャラリーと同じ並び（日の中は古い順）でめくる
        .map { list -> if (stillsOnly) gallerySections(galleryPhotos(list)).flatMap { it.photos } else list }
        .combine(holding) { list, hold -> list.takeUnless { hold } }
        .filterNotNull()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val current = MutableStateFlow<PhotoEntity?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val tags: StateFlow<List<TagEntity>> = current.flatMapLatest { p -> p?.let { c.tags.observeOfPhoto(it.id) } ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val allTags: StateFlow<List<TagEntity>> = c.tags.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * タグのシートを開いた写真（閉じていれば null）。シートは開いた写真に結びつける：タグを外して写真が一覧から消え、
     * ビューアが次の写真へ移っても、シートの付け外しはこの写真に効く（同じタグをもう一度押せば付け直せる。H-1）
     */
    val tagSheetPhoto = MutableStateFlow<PhotoEntity?>(null)

    /** シートの対象：開いていればシートを開いた写真、閉じていれば今の写真（開いたとき読み直さずに済むよう、今の写真で読んでおく） */
    private val tagTarget = combine(tagSheetPhoto, current) { sheet, now -> sheet ?: now }
        .distinctUntilChanged { a, b -> a?.id == b?.id && a?.takenAt == b?.takenAt }

    /** シートの写真に付いているタグ */
    @OptIn(ExperimentalCoroutinesApi::class)
    val sheetTags: StateFlow<List<TagEntity>> = tagTarget.flatMapLatest { p -> p?.let { c.tags.observeOfPhoto(it.id) } ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** タグのシートに出す、シートの写真の撮影日の近くで使ったタグ（なければ最近使ったタグ。SPEC 4.3） */
    @OptIn(ExperimentalCoroutinesApi::class)
    val nearTags: StateFlow<Set<Long>> = tagTarget.flatMapLatest { p -> c.tags.observeSuggested(listOfNotNull(p?.takenAt)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** 組（RAW+JPG と編集の書き出し）の消えていないファイル（ショットのほかのフォルダのファイルは入れない） */
    suspend fun members(p: PhotoEntity): List<PhotoEntity> = c.photos.members(p).filter { it.missingSince == null }

    /** 削除の対象。組のファイルに、DCIM・Pictures の外のアルバムでは Pictures にある編集の書き出しも（SPEC 4.3.2。2026-12-03） */
    suspend fun deletable(p: PhotoEntity): List<PhotoEntity> = c.editor.files(p)

    /** 共有で渡す写真。外のアルバムで Pictures に編集の書き出しがあれば、その書き出し（SPEC 4.3.4。2026-12-03） */
    suspend fun shareTarget(p: PhotoEntity): PhotoEntity = c.editor.shareTarget(p)

    /**
     * 版の一覧。カメラ・タグから開いたときはショットの全ファイル、アルバム・場所からは組だけ
     * （DCIM・Pictures の外のアルバムの写真は、Pictures にある編集の書き出しも。C-6）
     */
    suspend fun versions(p: PhotoEntity): ViewerVersions =
        if (showsShots) shotVersions(c.photos.shotGroups(p)) else albumVersions(members(p).ifEmpty { listOf(p) }, c.editor.exportsElsewhere(p))

    /** 編集から戻ったときに出す一覧の写真。書き出しが一覧にない（Pictures の別のアルバムにある）ときは、その元の写真 */
    suspend fun editedIndex(edited: Long, list: List<PhotoEntity>): Int {
        list.indexOfFirst { it.id == edited }.takeIf { it >= 0 }?.let { return it }
        val source = c.editor.sourceOfExport(edited, list) ?: return -1
        return list.indexOfFirst { it.id == source.id }
    }

    /** ゴミ箱に移したあと・表紙を固定したあとに表示する写真。組の一部だけを移したときは、残ったファイルの写真 */
    val focus = MutableStateFlow<Long?>(null)

    /**
     * 表紙の固定を変えた・ゴミ箱に移した回数（版の一覧を読み直す）。外のアルバムで Pictures の書き出しだけを移したときは、
     * 一覧の写真（元の写真）が替わらないので、ここで読み直す
     */
    val versionChanges = MutableStateFlow(0)

    /** 表紙を替えたあとも表示し続ける版。画面が受け取ったら keptShown を呼ぶ */
    val keepShown = MutableStateFlow<KeepShown?>(null)

    /**
     * 版の組（headId はその組の代表）をショットの表紙に固定する。pinned = false なら固定をやめて自動に戻す（SPEC 3.4）。
     * 一覧の表紙が替わるので、ビューアは新しい表紙の写真へ移る。表示する版は、押す前に見ていた版（shownId）のまま。
     * 一覧は、画面が出し続ける版を受け取るまで前のままにする（先に一覧の表紙が替わると、新しい表紙の版の一覧を読むまで
     * 表紙のファイルの絵が出て、見ていた版に替わる。H-4）。
     * 固定と束ね直しは、ビューアを閉じても最後まで走らせる（途中で止めると、カメラ別・タグの一覧の表紙が次の索引の更新まで替わらない。H-9）
     */
    fun setCoverPinned(headId: Long, pinned: Boolean, shownId: Long) {
        val from = current.value?.id
        holding.value = true
        val pinning = c.appScope.async { c.photos.setCoverPinned(headId, pinned) }
        viewModelScope.launch {
            try {
                val cover = pinning.await()
                if (cover != null) keepShown.value = KeepShown(cover, shownId, from)
                versionChanges.value++
                if (cover != null && cover != current.value?.id) focus.value = cover
            } finally {
                if (keepShown.value == null) holding.value = false
            }
        }
    }

    /** 画面が、表紙を替えたあとも出し続ける版を受け取った（止めていた一覧を流す） */
    fun keptShown() {
        keepShown.value = null
        holding.value = false
    }

    /**
     * ゴミ箱に移したあと。索引を更新すると一覧から消える。
     * 組の一部だけを移したときは、残ったファイルが 1 枚の写真として残るので、それを表示する（SPEC 4.3.2）。
     * すべて移したときは、ビューアは同じ位置の写真（次の写真）になる。
     * 索引の更新は、ビューアを閉じても最後まで走らせる（途中で止めると、編集の設定の付け替えが漏れる）
     */
    fun afterTrash(remaining: List<Long>) {
        val sync = c.appScope.launch { c.indexer.sync() }
        viewModelScope.launch {
            try {
                sync.join()
                versionChanges.value++
                focus.value = focusAfterTrash(remaining.mapNotNull { c.photos.get(it) })
            } finally {
                holding.value = false
            }
        }
    }

    /** 組の一部をゴミ箱に移す前に呼ぶ（一覧を止める）。移すのをやめたら release */
    fun holdList() { holding.value = true }
    fun releaseList() { holding.value = false }

    /** 写真 photoId のタグ tagId を付け外しする。attached はその写真に付いているタグ（H-1） */
    fun toggleTag(photoId: Long, tagId: Long, attached: List<TagEntity>) {
        val t = tagToggle(photoId, tagId, attached.map { it.id })
        viewModelScope.launch { if (t.attach) c.tags.add(t.tagId, listOf(t.photoId)) else c.tags.remove(t.tagId, listOf(t.photoId)) }
    }

    suspend fun createTag(photoId: Long, name: String) {
        val id = when (val r = c.tags.create(name)) {
            is TagRepository.CreateResult.Created -> r.id
            is TagRepository.CreateResult.Exists -> r.id
            TagRepository.CreateResult.Blank -> return
        }
        c.tags.add(id, listOf(photoId))
    }
}

/**
 * 1 枚表示のビューア（デザインはないのでトークンと部品で作る）。白地に写真を大きく。
 * 左右にスワイプで前後の写真、上下にスワイプで閉じる（少し拡大していても、写真が縦にもう動かせなければ閉じる）、拡大・ダブルタップ、タップで上下の表示を出し入れ。
 * 一覧の写真から広がって開き、閉じると一覧の写真へ戻る（共有要素）。今見ている写真は onCurrent で一覧に伝える。
 * 下には撮影日時・機種とレンズ・撮影情報（あるものだけ）・ファイル（名前・画素数・容量）とタグ、その下に操作バー（共有・編集・削除。SPEC 4.3.1）。
 * 同じ 1 枚に複数のファイル（編集済み・JPG・RAW）があれば、右上の小さな切り替えで見比べられる。
 * 編集から戻ったときは、edited の写真（編集の書き出しが表紙になった写真）を表示する。書き出しが別のアルバムにあれば（C-6）、その元の写真で書き出しの版を出す。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ViewerScreen(
    kind: SourceKind,
    id: String,
    photoId: Long,
    onBack: () -> Unit,
    /** ギャラリーから開いたとき（静止画だけを並べる） */
    stillsOnly: Boolean = false,
    /** 上下のスワイプで閉じるとき（null なら onBack） */
    onDismiss: (() -> Unit)? = null,
    onCurrent: (Long) -> Unit = {},
    /** 編集を開く。ビューアに出ている絵の比率と、記憶キャッシュのキー（なければ null）を添える */
    onEdit: (photoId: Long, aspect: Float, previewKey: String?) -> Unit = { _, _, _ -> },
    edited: Long? = null,
    onEditedShown: () -> Unit = {},
) {
    // ビューアは、端末の自動回転が有効なときだけ縦横を切り替える。無効なら開いたときの向きのまま（SPEC 4.9）
    AllowRotation(rule = RotationRule.FollowSetting)
    val container = appContainer()
    val vm = viewModel(key = "viewer/$kind/$id/$stillsOnly") { ViewerViewModel(container, kind, id, stillsOnly) }
    val photos by vm.photos.collectAsStateWithLifecycle()
    val list = photos ?: return
    if (list.isEmpty()) {
        // 最後の 1 枚をゴミ箱に移したとき：一覧へ戻る
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val start = remember { list.indexOfFirst { it.id == photoId }.coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = start) { list.size }
    // 横向き（SPEC 4.9）では、上下の表示が写真の大部分を隠すので、写真だけで始める。タップで出せる。
    // 大画面の横長の窓（SPEC 4.10）は、列を出しても写真が十分に大きいので、開いたときから列を出す
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val window = LtTheme.window
    val dimens = LtTheme.dimens
    val phoneSide = landscape && !window.isLarge
    var chrome by rememberSaveable { mutableStateOf(!phoneSide) }
    LaunchedEffect(phoneSide) {
        if (phoneSide) chrome = false
    }
    var zoomed by remember { mutableStateOf(false) }
    // 拡大したので上下の表示を消したか（等倍に戻したら、表示を戻す）
    var hiddenByZoom by remember { mutableStateOf(false) }
    // 横向きの右の列を、写真の上で薄く出し入れするか（拡大に伴うとき、拡大中のとき）。そうでなければ右からすべらせ、写真を縮める
    var fadePanel by remember { mutableStateOf(false) }
    val onZoomedChange: (Boolean) -> Unit = { z ->
        zoomed = z
        if (!z && hiddenByZoom) {
            hiddenByZoom = false
            fadePanel = true
            chrome = true
        }
    }
    var sheet by remember { mutableStateOf<ViewerSheet?>(null) }
    val photo = list.getOrNull(pager.currentPage) ?: list.last()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val allTags by vm.allTags.collectAsStateWithLifecycle()
    val nearTags by vm.nearTags.collectAsStateWithLifecycle()
    val sheetTags by vm.sheetTags.collectAsStateWithLifecycle()
    // タグのシートは開いた写真に結びつける（H-1）
    LaunchedEffect(sheet) { vm.tagSheetPhoto.value = (sheet as? ViewerSheet.Tags)?.photo }
    // 同じ 1 枚のファイル（版）。今の写真になったときに読み、写真ごとに覚えておく（ビューアを閉じるまで）。
    // めくっている途中の隣のページと、めくって戻ったページも、選んだ版のまま出すため（読み直すあいだも前の一覧で出す）。
    // 表紙の固定を変えたら読み直す
    val versionChanges by vm.versionChanges.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var versionsOf by remember { mutableStateOf(emptyMap<Long, ViewerVersions>()) }
    LaunchedEffect(photo.id, photo.dateModified, versionChanges) {
        val loaded = vm.versions(photo)
        versionsOf = versionsOf + (photo.id to loaded)
        // 一覧の画面の外の写真までめくって閉じたとき、戻り先のサムネイルがまだなくて写真が一瞬灰色にならないよう、今の写真の分を先に読んでおく。
        // 続けて、ほかの版の分も読む（切り替えたとき読み終えるまでのつなぎ）。RAW そのものを読む必要があるものは読まない
        prefetchThumbs(context, listOf(photo) + loaded.files.filter { it.id != photo.id })
    }
    val shotVersions = versionsOf[photo.id] ?: ViewerVersions(listOf(photo))
    val versions = shotVersions.files
    // 写真ごとに選んだ版（写真の id → 版の id）。選んでいなければ表紙。ビューアを閉じると忘れる
    var chosen by remember { mutableStateOf(emptyMap<Long, Long>()) }
    val shownOf: (PhotoEntity) -> PhotoEntity = { p -> shownVersion(p, versionsOf[p.id], chosen[p.id]) }
    // 共有・編集・削除・ドラッグの対象：見ている版の組（カメラ別・タグで表紙でない組の版を見ているときは、その組。H-15）
    val targetOf: (PhotoEntity) -> PhotoEntity = { p -> actionTarget(p, shownOf(p), versionsOf[p.id]) }
    val target = targetOf(photo)
    // 組ごとの、共有とドラッグで渡すファイル（組の代表の id → ファイル。共有と同じ関数で決める。読み終えるまではドラッグを受けない。H-3）
    var shareOf by remember { mutableStateOf(emptyMap<Long, PhotoEntity>()) }
    LaunchedEffect(target.id, target.dateModified, versionChanges) {
        shareOf = shareOf + (target.id to vm.shareTarget(target))
    }
    // 表紙を替えたあとも、見ていた版を出し続ける。新しい表紙の版の一覧を読み終えるまでも、見ていた写真の一覧で出す
    // （読み終えるまで表紙のファイルの絵が出て、見ていた版に替わるちらつきを出さない。H-4）
    val keepShown by vm.keepShown.collectAsStateWithLifecycle()
    LaunchedEffect(keepShown) {
        keepShown?.let { k ->
            versionsOf = carryVersions(versionsOf, k.from, k.cover)
            chosen = chosen + (k.cover to k.shownId)
            vm.keptShown()
        }
    }
    LaunchedEffect(photo.id) {
        vm.current.value = photo
        onZoomedChange(false)
        onCurrent(photo.id)
    }
    LaunchedEffect(edited, list) {
        val e = edited ?: return@LaunchedEffect
        val i = vm.editedIndex(e, list)
        if (i >= 0) {
            val item = list[i]
            if (item.id != e) {
                // 書き出しは Pictures の別のアルバムにある（C-6）。元の写真の版を読み直し、選んでいた版をやめて書き出し（既定の版）を出す
                versionsOf = versionsOf + (item.id to vm.versions(item))
                chosen = chosen - item.id
            }
            pager.scrollToPage(i)
            onEditedShown()
        }
    }
    val scope = rememberCoroutineScope()
    // 組の一部だけを移すとき、残るファイル
    var remaining by remember { mutableStateOf(emptyList<Long>()) }
    val trash = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) vm.afterTrash(remaining) else vm.releaseList()
    }
    val moveToTrash: (List<PhotoEntity>, List<PhotoEntity>) -> Unit = { files, members ->
        remaining = remainingAfterTrash(files, members)
        val uris = files.map { MediaStoreSource.contentUri(it.mediaKind, it.mediaStoreId) }
        val request = MediaStore.createTrashRequest(context.contentResolver, uris, true)
        if (remaining.isNotEmpty()) vm.holdList()
        trash.launch(IntentSenderRequest.Builder(request.intentSender).build())
    }
    val onDelete: () -> Unit = {
        scope.launch {
            val members = vm.deletable(target)
            val choices = DeleteChoices.of(members, { it.fileName }, { it.fileKind })
            if (choices.isEmpty()) moveToTrash(listOf(target), members) else sheet = ViewerSheet.Delete(choices, members)
        }
    }
    val focus by vm.focus.collectAsStateWithLifecycle()
    LaunchedEffect(focus, list) {
        val i = focus?.let { f -> list.indexOfFirst { it.id == f } } ?: -1
        if (i >= 0) {
            pager.scrollToPage(i)
            vm.focus.value = null
        }
    }
    val dismiss = rememberDismissDragState()
    var height by remember { mutableFloatStateOf(0f) }
    dismiss.zoomed = zoomed
    dismiss.height = height
    val chromeAlpha = 1f - dismiss.progress(height) * 2f
    // 横向きでは、撮影情報と操作を右の列に置き、写真はその左に縮めて収める（重ねると写真の大部分が隠れるため。SPEC 4.9）。
    // 列の幅はスマホ 280、大画面 320（SPEC 4.10）
    val side = landscape
    val sideWidth = if (window.isLarge) dimens.viewerPanelLarge else dimens.viewerPanel
    // フィルムストリップ（SPEC 4.10 の D）：横長の大画面は右の列に、縦長の窓は高さが十分なときだけ操作バーの上に出す
    val stripInPanel = side && window.isLarge
    val stripBelow = !side && window.isLarge && window.height >= dimens.filmstripMinHeight
    val goTo: (Int) -> Unit = { i -> scope.launch { pager.animateScrollToPage(i, animationSpec = LtMotion.pageSettle) } }
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val sideInsets = WindowInsets.displayCutout.union(WindowInsets.navigationBarsIgnoringVisibility)
    // 写真を列の左に収める割合（0〜1）。薄く出し入れするときは、すぐ切り替える（拡大中の写真は動かず、等倍に戻ってから移るため）
    val sideShown = remember { Animatable(if (side && chrome) 1f else 0f) }
    LaunchedEffect(side && chrome) {
        val to = if (side && chrome) 1f else 0f
        if (fadePanel) sideShown.snapTo(to) else sideShown.animateTo(to, tween(if (to > 0f) LtMotion.ENTER else LtMotion.EXIT, easing = LtMotion.standardEasing))
    }
    val fitInsets: () -> FitInsets = {
        val f = sideShown.value
        FitInsets(
            sideInsets.getLeft(density, layoutDirection) * f,
            (with(density) { sideWidth.toPx() } + sideInsets.getRight(density, layoutDirection)) * f,
        )
    }
    // 上下の表示を消したあいだは、ステータスバーとナビゲーションバーも隠して写真だけにする（横向きでは、列を出していても隠す）
    HideSystemBars(!chrome || side)
    // 一覧から写真が広がる動きの途中か（2026-11-14）。開いてすぐ上下に動かしたときは：
    // - 指の動きは見た目だけで付ける（dismissLayer）。大きさと位置そのものを変えると、広がる動きの行き先が毎コマ変わって
    //   動きが始め直しになり、写真が途中で止まって見え、広がる動きも長く延びる
    // - 閉じるのは広がり終えてから。途中で閉じると一覧へ戻る動きがつながらず、写真がその場で止まってから一覧へ飛ぶ
    val navAnim = LocalNavAnimation.current
    val opening by remember(navAnim) {
        derivedStateOf { navAnim?.transition?.let { it.targetState == EnterExitState.Visible && it.currentState != EnterExitState.Visible } ?: false }
    }
    val dragInLayout: () -> Boolean = { !opening }
    val close = onDismiss ?: onBack
    val dismissWhenOpen: () -> Unit = {
        scope.launch {
            snapshotFlow { opening }.first { !it }
            close()
        }
    }

    // 操作バー（共有・編集・削除）。縦では下に、横では右の列の下に置く
    val actions: @Composable () -> Unit = {
        LtActionBar {
            LtActionButton(R.drawable.ic_share, stringResource(R.string.cd_share), { scope.launch { shareFiles(context, listOf(vm.shareTarget(target))) } })
            LtActionButton(R.drawable.ic_crop, stringResource(R.string.cd_edit), {
                val v = shownOf(photo)
                val vUri = MediaStoreSource.contentUri(v.mediaKind, v.mediaStoreId)
                // 原寸を読み終えていればその絵、まだならサムネイル
                val cache = SingletonImageLoader.get(context).memoryCache
                val key = listOf(fullCacheKey(vUri, v), thumbCacheKey(thumbModel(vUri, v.fileKind, v.dateModified, v.sizeBytes)))
                    .firstOrNull { cache?.get(MemoryCache.Key(it)) != null }
                onEdit(target.id, if (v.width > 0 && v.height > 0) v.aspect else target.aspect, key)
            }, enabled = target.mediaKind == MediaKind.Image)
            LtActionButton(R.drawable.ic_trash, stringResource(R.string.cd_delete), onDelete)
        }
    }

    // 上下のスワイプで閉じようとすると、下の一覧（開く前に写した絵）がうっすら見えてくる
    val backdrop = LocalViewerBackdrop.current
    val background = LtTheme.colors.background
    Box(
        Modifier.fillMaxSize().onSizeChanged { height = it.height.toFloat() }.drawBehind {
            drawRect(background)
            val under = backdrop.image ?: return@drawBehind
            // ビューアの中で回したあとは、写した絵と画面の縦横が違う。引き伸ばすと崩れるので敷かない
            if ((under.width > under.height) != (size.width > size.height)) return@drawBehind
            val t = (dismiss.progress(height) / BACKDROP_FULL_AT).coerceIn(0f, 1f)
            val reveal = BACKDROP_MAX * t * t * (3 - 2 * t)
            if (reveal > 0f) drawImage(under, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), alpha = reveal)
        },
    ) {
        HorizontalPager(
            pager,
            // 拡大中も受ける。拡大中の縦の動きは写真が先に受け、もう動かせないときだけここへ渡す（ZoomableImage）
            Modifier.fillMaxSize().verticalDismiss(dismiss, onDismiss = dismissWhenOpen),
            key = { list[it].id },
            userScrollEnabled = !zoomed,
            beyondViewportPageCount = 1,
            flingBehavior = ltPagerFling(pager),
        ) { page ->
            val p = list[page]
            // 一覧とつなぐのは今のページだけ（隣の読み込み済みのページまで一覧から飛んでこないように）
            val current = page == pager.currentPage
            // 長押しで、ほかのアプリへドラッグして渡す（SPEC 4.10 の B）。拡大中と、めくっている途中の隣のページは受けない。
            // 渡すのは共有と同じファイル（外のアルバムで Pictures に編集の書き出しがあれば、その書き出し。SPEC 4.3.4）。
            // 共有と同じ関数で決めたものを読み終えるまでは受けない（H-3）。カメラ別・タグで表紙でない組の版を見ているときは、その組のファイル（H-15）
            val t = targetOf(p)
            val dragOut = Modifier.dragOutOnLongPress(
                shareOf[t.id] ?: t,
                shadowKeys = {
                    val v = shownOf(p)
                    val vUri = MediaStoreSource.contentUri(v.mediaKind, v.mediaStoreId)
                    listOf(thumbCacheKey(thumbModel(vUri, v.fileKind, v.dateModified, v.sizeBytes)), fullCacheKey(vUri, v))
                },
                enabled = { !zoomed && page == pager.currentPage && t.id in shareOf },
            )
            PhotoPage(
                p,
                version = shownOf(p),
                onTap = {
                    fadePanel = zoomed
                    chrome = !chrome
                    hiddenByZoom = false
                },
                onZoomedChange = onZoomedChange,
                onZoomStart = {
                    if (chrome) {
                        fadePanel = true
                        chrome = false
                        hiddenByZoom = true
                    }
                },
                modifier = (if (current) Modifier.dismissOffset(dismiss, height, dragInLayout) else Modifier).then(dragOut),
                shared = current,
                active = current,
                collapse = if (current) dismiss::collapse else ({ 0f }),
                fitInsets = fitInsets,
                dragLayer = if (current) Modifier.dismissLayer(dismiss, height) { !dragInLayout() } else Modifier,
            )
        }
        // 上下の表示は、開く・閉じる動きのあいだも写真より上に描く（縦長の写真が一瞬、撮影情報に重ならないように）
        AnimatedVisibility(chrome && !side, Modifier.align(Alignment.TopCenter).aboveSharedPhotos().alpha(chromeAlpha.coerceAtLeast(0f)), enter = fadeIn(), exit = fadeOut()) {
            Row(
                // バーを隠しても、隠れていくあいだに表示の位置がずれないよう、隠れたバーの分も空けておく
                Modifier.fillMaxWidth().background(LtTheme.colors.background).windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                    // 横向きでは、カメラの穴や横のナビゲーションバーにボタンが重ならないようにする（縦では 0）
                    .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBarsIgnoringVisibility).only(WindowInsetsSides.Horizontal))
                    .padding(start = BAR_SIDE, top = TOP_BAR_TOP, end = BAR_SIDE, bottom = TOP_BAR_BOTTOM),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LtIconButton(R.drawable.ic_back, stringResource(R.string.cd_back), onBack)
                Box(Modifier.weight(1f))
                // 版の切り替え（版が 2 つ以上のときだけ）
                if (versions.size > 1) {
                    VersionSwitch(shotVersions, shownOf(photo).id, onSelect = { v -> chosen = chosen + (photo.id to v.id) }, onPin = { head, pinned -> vm.setCoverPinned(head, pinned, shownOf(photo).id) })
                }
            }
        }
        AnimatedVisibility(chrome && !side, Modifier.align(Alignment.BottomCenter).aboveSharedPhotos().alpha(chromeAlpha.coerceAtLeast(0f)), enter = fadeIn(), exit = fadeOut()) {
            Column(Modifier.fillMaxWidth().background(LtTheme.colors.background).windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility).windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
                InfoPanel(photo, shownOf(photo), tags, onRemoveTag = { t -> vm.toggleTag(photo.id, t, tags) }, onAddTag = { sheet = ViewerSheet.Tags(photo) })
                if (stripBelow) FilmstripRow(list, pager.currentPage, goTo, Modifier.padding(bottom = FILMSTRIP_BOTTOM))
                actions()
            }
        }
        // 横向きの右の列：上に戻ると版の切り替え、下に操作バーを固定し、間に撮影情報とタグ（大画面ではフィルムストリップも）
        AnimatedVisibility(
            side && chrome,
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().aboveSharedPhotos().alpha(chromeAlpha.coerceAtLeast(0f)),
            enter = if (fadePanel) fadeIn() else slideInHorizontally(tween(LtMotion.ENTER, easing = LtMotion.standardEasing)) { it },
            exit = if (fadePanel) fadeOut() else slideOutHorizontally(tween(LtMotion.EXIT, easing = LtMotion.standardEasing)) { it },
        ) {
            Column(
                Modifier.fillMaxHeight()
                    // 列の上の操作は、下の写真へ通さない（空いた所のタップで列が消えたり、横の動きで写真がめくれたりしないように）。
                    // 写真は後ろに重なった別の要素なので、列が指を受けるだけで届かない。動きを消費すると、列の中の送り（情報の上下、タグと版の札の左右）が途中で切れる
                    .pointerInput(Unit) { }
                    .background(LtTheme.colors.background)
                    .windowInsetsPadding(sideInsets.only(WindowInsetsSides.End + WindowInsetsSides.Bottom))
                    .width(sideWidth),
            ) {
                Row(Modifier.fillMaxWidth().padding(start = BAR_SIDE, top = PANEL_BAR_TOP, end = BAR_SIDE), verticalAlignment = Alignment.CenterVertically) {
                    LtIconButton(R.drawable.ic_back, stringResource(R.string.cd_back), onBack)
                    Box(Modifier.weight(1f))
                    if (versions.size > 1) {
                        VersionSwitch(shotVersions, shownOf(photo).id, onSelect = { v -> chosen = chosen + (photo.id to v.id) }, onPin = { head, pinned -> vm.setCoverPinned(head, pinned, shownOf(photo).id) })
                    }
                }
                // 操作バーはいつも下に出す。文字を大きくして情報が入りきらないときは、情報だけを上下に送る（入りきるときは動かない。SPEC 4.9）
                Column(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        InfoPanel(photo, shownOf(photo), tags, onRemoveTag = { t -> vm.toggleTag(photo.id, t, tags) }, onAddTag = { sheet = ViewerSheet.Tags(photo) })
                    }
                    if (stripInPanel) FilmstripGrid(list, pager.currentPage, goTo, Modifier.weight(1f).fillMaxWidth())
                }
                actions()
            }
        }
    }

    when (val s = sheet) {
        // シートの付け外しは、開いた写真に効く（今の写真が一覧から消えて次の写真へ移っても。H-1）
        is ViewerSheet.Tags -> TagSheet(
            allTags, nearTags, sheetTags.map { it.id }.toSet(),
            onToggle = { t -> vm.toggleTag(s.photo.id, t, sheetTags) },
            onCreate = { name -> vm.createTag(s.photo.id, name) },
            onDismiss = { sheet = null },
        )
        is ViewerSheet.Delete -> DeleteSheet(s.choices, onChoose = { files -> sheet = null; moveToTrash(files, s.members) }, onDismiss = { sheet = null })
        null -> Unit
    }
}

/**
 * 写真 p で見せる版：選んだ版（chosen）、選んでいなければ既定の版（DCIM・Pictures の外のアルバムで Pictures にある編集の書き出し）、
 * なければ一覧の写真。版の一覧をまだ読んでいないとき（versions が null）と、選んだ版が一覧から消えたときも一覧の写真
 */
internal fun shownVersion(p: PhotoEntity, versions: ViewerVersions?, chosen: Long?): PhotoEntity =
    versions?.let { v -> v.files.firstOrNull { it.id == (chosen ?: v.shownByDefault) } } ?: p

/**
 * 共有・編集・削除・ドラッグの対象：見ている版（shown）の組の代表。カメラ別・タグで、表紙でない組の版を見ているときは、その組
 * （元の NEF を見ながら削除を押すと、元の組を移す。2026-12-07 に利用者が決めた。H-15）。
 * 見ているのが表紙の組の版のとき、組が 1 つだけのとき、版の一覧をまだ読んでいないとき、アルバム・場所から開いたとき
 * （表紙を固定できない。heads が空）は、一覧の写真（その組）
 */
internal fun actionTarget(photo: PhotoEntity, shown: PhotoEntity, versions: ViewerVersions?): PhotoEntity {
    val head = versions?.heads?.get(shown.id) ?: return photo
    if (head == versions.heads[photo.id]) return photo
    return versions.files.firstOrNull { it.id == head } ?: photo
}

/** タグの付け外し：写真 photoId にタグ tagId を付ける（attach）か外すか */
internal data class TagToggle(val photoId: Long, val tagId: Long, val attach: Boolean)

/**
 * タグを押したときの付け外し。押した写真（タグのシートでは、シートを開いた写真）に付いていれば外し、なければ付ける。
 * 見ている写真ではなく、受け取った写真の付いているタグ（attached）で決める（H-1）
 */
internal fun tagToggle(photoId: Long, tagId: Long, attached: Collection<Long>): TagToggle =
    TagToggle(photoId, tagId, attach = tagId !in attached)

/** 組（members）のうち files をゴミ箱に移したときに残るファイルの id（SPEC 4.3.2） */
internal fun remainingAfterTrash(files: List<PhotoEntity>, members: List<PhotoEntity>): List<Long> =
    members.filter { m -> files.none { it.id == m.id } }.map { it.id }

/** ゴミ箱に移したあとに出す写真：残ったファイル（今の行）のうち、組の代表で消えていないもの。なければ null（同じ位置の写真） */
internal fun focusAfterTrash(remaining: List<PhotoEntity>): Long? =
    remaining.firstOrNull { it.isPairPrimary && it.missingSince == null }?.id

/** 表紙を替えたあとも出し続ける版：新しい表紙の写真（cover）で出す版（shownId）と、押したときに見ていた写真（from） */
class KeepShown(val cover: Long, val shownId: Long, val from: Long?)

/**
 * 表紙を替えたとき、見ていた写真（from）の読み込み済みの版の一覧を、新しい表紙の写真（to）にも写す（同じショットなので版は同じ）。
 * 新しい表紙の一覧を読み終えたら、その一覧に替わる（H-4）
 */
internal fun carryVersions(versionsOf: Map<Long, ViewerVersions>, from: Long?, to: Long): Map<Long, ViewerVersions> {
    if (from == null || from == to) return versionsOf
    val loaded = versionsOf[from] ?: return versionsOf
    return versionsOf + (to to loaded)
}

private sealed interface ViewerSheet {
    /** タグのシート。photo はシートを開いた写真（H-1） */
    data class Tags(val photo: PhotoEntity) : ViewerSheet
    data class Delete(val choices: List<DeleteChoices.Choice<PhotoEntity>>, val members: List<PhotoEntity>) : ViewerSheet
}

/**
 * 写真を端末の共有シートに渡す（SPEC 4.3.4、4.3.5）。渡すのは組の表紙（編集済み → JPG → RAW）。
 * 1 枚なら ACTION_SEND、2 枚以上なら ACTION_SEND_MULTIPLE
 */
fun shareFiles(context: Context, photos: List<PhotoEntity>) {
    if (photos.isEmpty()) return
    val uris = photos.map(::shareUri)
    val types = photos.map(::shareMimeType).distinct()
    val type = types.singleOrNull() ?: if (photos.all { it.mediaKind == MediaKind.Image }) "image/*" else "*/*"
    val send = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.single())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    }
    send.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    context.startActivity(Intent.createChooser(send, null))
}

/** 共有・ドラッグで渡すファイル。索引の写真は組の表紙（編集済み → JPG → RAW）なので、そのファイルを渡す（SPEC 4.3.4） */
fun shareUri(p: PhotoEntity): android.net.Uri = MediaStoreSource.contentUri(p.mediaKind, p.mediaStoreId)

/** 共有・ドラッグで渡すファイルの種類 */
fun shareMimeType(p: PhotoEntity): String = p.mimeType ?: if (p.mediaKind == MediaKind.Video) "video/*" else "image/*"

/** 組の写真を削除するときのシート（SPEC 4.3.2）。選ぶと端末の確認ダイアログへ */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeleteSheet(choices: List<DeleteChoices.Choice<PhotoEntity>>, onChoose: (List<PhotoEntity>) -> Unit, onDismiss: () -> Unit) {
    // 選んだら、閉じる動きのあとで端末の確認へ（K-14）
    val sheet = rememberSheetPick()
    LtBottomSheet(onDismiss, sheet.sheetState, sheet.gestures) {
        Column(Modifier.navigationBarsPadding().padding(bottom = SHEET_BOTTOM)) {
            SheetTitle(stringResource(R.string.delete_sheet_title))
            choices.forEach { c ->
                val others = c.files.filter { it.fileKind != FileKind.RAW }.map { it.fileName }
                val title = when (c.kind) {
                    DeleteChoices.Kind.RawAndOther -> stringResource(R.string.delete_raw_and, RawPairing.formatLabel(others))
                    DeleteChoices.Kind.OtherOnly -> stringResource(R.string.delete_only, RawPairing.formatLabel(others))
                    DeleteChoices.Kind.RawOnly -> stringResource(R.string.delete_only, "RAW")
                    DeleteChoices.Kind.All -> stringResource(R.string.delete_all)
                    DeleteChoices.Kind.EditsOnly -> stringResource(R.string.delete_edits_only)
                    DeleteChoices.Kind.OriginalsOnly -> stringResource(R.string.delete_originals_only)
                }
                val meta = c.files.singleOrNull()?.fileName ?: pluralStringResource(R.plurals.delete_file_count, c.files.size, formatCount(c.files.size))
                Row(
                    Modifier.fillMaxWidth().heightIn(min = LtTheme.dimens.listRow).clickable(role = Role.Button) { sheet.pick { onChoose(c.files) } }.padding(horizontal = LtTheme.dimens.listGutter),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, Modifier.weight(1f), style = LtTheme.typography.listTitle, color = LtTheme.colors.ink)
                    Text(meta, style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted)
                }
            }
        }
    }
}

@Composable
private fun PhotoPage(
    p: PhotoEntity,
    onTap: () -> Unit,
    onZoomedChange: (Boolean) -> Unit,
    onZoomStart: () -> Unit,
    modifier: Modifier = Modifier,
    shared: Boolean = false,
    /** 表示する版（同じ 1 枚のどのファイルを見せるか）。一覧とつなぐ鍵は、写真（p）の id のまま */
    version: PhotoEntity = p,
    /** 上下のスワイプで閉じようとしている分（拡大した写真を等倍へ近づける） */
    collapse: () -> Float = { 0f },
    /** 写真に見た目だけで付ける、上下のスワイプの動き（一覧から広がる途中。共有要素の中に描く） */
    dragLayer: Modifier = Modifier,
    /** 等倍の写真を収める範囲の左右の空け（横向きで右の列を出したとき） */
    fitInsets: () -> FitInsets = { FitInsets.None },
    /** 今のページか（今のページでなくなったら、拡大を等倍へ戻す） */
    active: Boolean = true,
) {
    val uri = MediaStoreSource.contentUri(p.mediaKind, p.mediaStoreId)
    if (p.mediaKind == MediaKind.Video) {
        // 動画はアプリ内で再生せず、端末のプレーヤーに渡す
        val context = LocalContext.current
        // 一覧と同じサムネイルを、読み終えるまでの代わりに出す（一覧から広がる途中で空にならないように）
        val thumb = MediaThumbnail(uri, p.dateModified)
        val request = remember(thumb) { ImageRequest.Builder(context).data(thumb).placeholderMemoryCacheKey(thumbCacheKey(thumb)).build() }
        val known = p.width > 0 && p.height > 0
        // 写真の上には押したときの影を出さない（タップで上下の表示が出入りする。中央の再生の丸には出す。MASTER 4.1）
        Box(
            modifier.fillMaxSize().clickable(interactionSource = null, indication = null, onClickLabel = stringResource(R.string.cd_viewer_toggle_controls), onClick = onTap),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                request,
                rememberPhotoLabel()(p),
                Modifier.fillMaxSize().layout { measurable, constraints ->
                    // 右の列を出したときは、その左に収める。写真と同じく、元の比率で収めた大きさを枠にする
                    // （一覧のサムネイルから広がる・縮む動きの行き先の形。H-7）
                    val i = fitInsets()
                    val w = (constraints.maxWidth - i.left - i.right).coerceAtLeast(1f)
                    val h = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                    val (fw, fh) = if (!known) w to h else if (p.aspect > w / h) w to w / p.aspect else h * p.aspect to h
                    val placeable = measurable.measure(Constraints.fixed(fw.roundToInt().coerceAtLeast(1), fh.roundToInt().coerceAtLeast(1)))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place((i.left + (w - placeable.width) / 2).roundToInt(), ((h - placeable.height) / 2).roundToInt())
                    }
                }.then(if (shared) Modifier.sharedPhoto(p.id).then(dragLayer) else Modifier),
                contentScale = if (known) ContentScale.Crop else ContentScale.Fit,
            )
            Box(
                Modifier
                    .size(LtTheme.dimens.viewerPlay)
                    .clip(CircleShape)
                    .background(LtTheme.colors.scrimLabel)
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.cd_play)) { playVideo(context, uri, p.mimeType) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_play), stringResource(R.string.cd_play), Modifier.size(LtTheme.dimens.viewerPlayIcon), tint = LtTheme.colors.onAccent)
            }
        }
    } else {
        val v = version
        val vUri = MediaStoreSource.contentUri(v.mediaKind, v.mediaStoreId)
        val model: Any = if (v.fileKind == FileKind.RAW) RawPreview(vUri, v.dateModified) else vUri
        val fullKey = fullCacheKey(vUri, v)
        // 読み終えるまでは、その版自身の絵を出しておく（形も絵も同じなので、切り替えても跳ねない）。
        // 原寸を前に読んでいればそれ（読み込みは次のコマになるので、そのあいだも同じ絵を出す）、なければサムネイル
        // （版のサムネイルは先に読んである。prefetchThumbs）。どちらもなければ、ZoomableImage が読み込み中の四角を出す
        val context = LocalContext.current
        val placeholderKey = remember(fullKey) {
            val cache = SingletonImageLoader.get(context).memoryCache
            if (cache?.get(MemoryCache.Key(fullKey)) != null) fullKey else thumbCacheKey(thumbModel(vUri, v.fileKind, v.dateModified, v.sizeBytes))
        }
        // 読み上げの名前は撮影日時とファイル名（MASTER 8。G-12 と同じ。H-11）
        ZoomableImage(model, rememberPhotoLabel()(v), onTap, onZoomedChange, modifier, aspect = if (v.width > 0 && v.height > 0) v.aspect else p.aspect, imageModifier = if (shared) Modifier.sharedPhoto(p.id).then(dragLayer) else Modifier,
            placeholderKey = placeholderKey,
            cacheKey = fullKey,
            onZoomStart = onZoomStart,
            collapse = collapse,
            showLoading = v.fileKind == FileKind.RAW,
            fitInsets = fitInsets,
            active = active,
            tapLabel = stringResource(R.string.cd_viewer_toggle_controls),
        )
    }
}

/** 動画を端末のプレーヤーに渡す。開けるアプリが端末にない（無効にされている）ときは何もしない（H-8） */
internal fun playVideo(context: Context, uri: android.net.Uri, mimeType: String?) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeType ?: "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (_: ActivityNotFoundException) {
    }
}

/**
 * サムネイルを記憶キャッシュに読んでおく（閉じるときに戻る先の一覧と、版を切り替えたとき、原寸を読み終えるまでのつなぎ。PhotoPage）。
 * 一覧と同じキーで読む。RAW そのものを読まないと作れないサムネイル（M8・M9 の DNG など）は読まない（重いため）
 */
private suspend fun prefetchThumbs(context: Context, files: List<PhotoEntity>) {
    val loader = SingletonImageLoader.get(context)
    for (v in files) {
        if (v.mediaKind != MediaKind.Image) continue
        val model = thumbModel(MediaStoreSource.contentUri(v.mediaKind, v.mediaStoreId), v.fileKind, v.dateModified, v.sizeBytes)
        val key = thumbCacheKey(model)
        if (model !is CachedThumb || loader.memoryCache?.get(MemoryCache.Key(key)) != null) continue
        if (!withContext(Dispatchers.IO) { ThumbCache.preparedWithoutWholeRaw(context, model) }) continue
        loader.execute(ImageRequest.Builder(context).data(model).memoryCacheKey(key).build())
    }
}

/** 上の戻ると版の切り替えの行の左右と、縦向きの上の行の上下の空け */
private val BAR_SIDE = 4.dp
private val TOP_BAR_TOP = 12.dp
private val TOP_BAR_BOTTOM = 4.dp

/** 横向きの右の列で、戻ると版の切り替えの行の上の空け */
private val PANEL_BAR_TOP = 8.dp

/** 縦長の大画面で、フィルムストリップと操作バーの間 */
private val FILMSTRIP_BOTTOM = 12.dp

/** 削除のシートの一覧の下 */
private val SHEET_BOTTOM = 12.dp

/** 撮影情報の上下の空け */
private val INFO_VERTICAL = 12.dp

/** 撮影情報の下のタグの並びの上下 */
private val TAGS_TOP = 12.dp
private val TAGS_BOTTOM = 4.dp

/** 版の札の並びの右（右端の文字から画面の端までを、戻るアイコンの絵と画面の端の間にそろえる）と、札の左右の空け */
private val VERSIONS_END = 3.dp
private val VERSION_PADDING = 8.dp

/** 版の札の、手を入れた印のアイコンと文字の間 */
private val VERSION_ICON_GAP = 2.dp

/** 表示中の版の下線：文字の下からの空けと太さ */
private val UNDERLINE_GAP = 3.dp
private val UNDERLINE = 1.5.dp

/** 下の一覧がいちばん見えるときの濃さと、そこまで見えてくる動かした量（progress） */
private const val BACKDROP_MAX = 0.6f

private const val BACKDROP_FULL_AT = 0.5f

/** ビューアで読んだ原寸の絵の記憶キャッシュのキー。編集し直すと同じ URI のファイルが置き換わるので、更新日時とサイズを版として含める */
private fun fullCacheKey(uri: android.net.Uri, p: PhotoEntity): String = "full:$uri#${p.dateModified}#${p.sizeBytes}"

/**
 * 下の表示：撮影日と時刻（明朝）、撮影情報（焦点距離・絞り・シャッター速度・ISO の 4 マス。[ShotInfoLines]）、機種とレンズ、
 * 表示中のファイル（名前 · 画素数 · 容量）、タグ。日付と撮影情報を、ほかより少し大きくする（2026-12-27 に利用者が決めた）
 */
@Composable
private fun InfoPanel(p: PhotoEntity, shown: PhotoEntity, tags: List<TagEntity>, onRemoveTag: (Long) -> Unit, onAddTag: () -> Unit) {
    // 撮影情報は、表示中の版のファイルに入っている値（現像の書き出しは、Lightroom が書き足した値も含めてそのまま。SPEC 4.6）。
    // その版の Exif を読めない（CR3 など）ときだけ、表紙の値を出す
    val info = if (shown.cameraKey == null && p.cameraKey != null) p else shown
    // 撮った所の日時（一覧・ギャラリー・読み上げと同じ。G-4・H-17）
    val when_ = info.shotLocalTime()
    val camera = listOfNotNull(info.cameraKey, info.lens).joinToString(" · ")
    val settings = ExifFormat.slots(info.focalLength, info.fNumber, info.exposureTime, info.iso)
    // 左右の余白は、フィルムストリップと同じトークン（左 listGutter・右 cardGutter）
    val start = LtTheme.dimens.listGutter
    val end = LtTheme.dimens.cardGutter
    Column(
        Modifier.fillMaxWidth().padding(start = start, top = INFO_VERTICAL, end = end, bottom = INFO_VERTICAL),
        verticalArrangement = Arrangement.spacedBy(SHOT_INFO_LINE_GAP),
    ) {
        ShotInfoLines(when_, settings, camera, ShotInfoColors.onLight())
        Text(fileLine(shown), style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted)
        // 情報の列の左右の余白まで流し、画面の端まで見せる（I-6 の試し）
        ChipRow(Modifier.padding(top = TAGS_TOP, bottom = TAGS_BOTTOM), edges = PaddingValues(start = start, end = end)) {
            tags.forEach { t -> LtRemovableTagChip(t.name, onRemove = { onRemoveTag(t.id) }) }
            LtAddTagChip(stringResource(R.string.import_tag_add), onClick = onAddTag)
        }
    }
}

/** ファイルの行：名前 · 画素数 · 容量（分かるものだけ）。入りきらなければ項目の区切りで折り返す */
@Composable
private fun fileLine(p: PhotoEntity): String =
    listOfNotNull(
        p.fileName,
        if (p.width > 0 && p.height > 0) "${p.width} × ${p.height}" else null,
        formatSize(p.sizeBytes),
    ).joinToString("\u00A0· ") { it.replace(' ', '\u00A0') }

/**
 * 版の一覧。files は左から並べる順。
 * developed は、現像の書き出し（ショットの元の写真以外の組にある、RAW でも編集の書き出しでもないファイル）の番号（古い順に 1 から）。
 * heads は、表紙に固定できるとき（ショットの組が 2 つ以上）の、版の id → その組の代表（ショットの候補）の id。固定できなければ空。
 * pinnedHead は、表紙に固定している組の代表の id。
 * shownByDefault は、版を選んでいないときに出す版の id。null なら一覧の写真（DCIM・Pictures の外のアルバムで、Pictures に編集の書き出しがあるときだけ）
 */
data class ViewerVersions(
    val files: List<PhotoEntity>,
    val developed: Map<Long, Int> = emptyMap(),
    val heads: Map<Long, Long> = emptyMap(),
    val pinnedHead: Long? = null,
    val shownByDefault: Long? = null,
)

/**
 * アルバム・場所から開いたときの版の一覧：組（members）だけ。DCIM・Pictures の外のアルバムでは、Pictures の同じ名前のフォルダにある
 * 編集の書き出し（exports。新しく保存した順）を先頭に並べ、既定で出す。DCIM・Pictures の中で組の代表になる書き出しと同じ見え方にする
 * （2026-12-03 に利用者が決めた。C-6）。表紙の固定はカメラ別・タグから開いたときだけなので、ここではできない
 */
internal fun albumVersions(members: List<PhotoEntity>, exports: List<PhotoEntity>): ViewerVersions {
    if (exports.isEmpty()) return shotVersions(listOf(members))
    return shotVersions(listOf(exports, members)).copy(heads = emptyMap(), pinnedHead = null, shownByDefault = exports.first().id)
}

/**
 * ショットの写真ごとの組（groups。作られた日時が新しい順で、いちばん後ろが元の写真）から版の一覧を作る（SPEC 3.4）。
 * 組ごとにまとめて新しい順に並べ、組の中は orderVersions の並び。束ねていなければ組が 1 つだけで、現像はなく、表紙も固定できない。
 * 表紙に固定しても並びは変えない
 */
internal fun shotVersions(groups: List<List<PhotoEntity>>): ViewerVersions {
    val ordered = groups.map(::orderVersions)
    val developed = HashMap<Long, Int>()
    // 現像：現像の元の名前（sourceName。Lightroom が XMP に残す）を持つ写真。古い組から数える。
    // 組の新旧では決めない（同じカメラの写真を 2 つのフォルダにコピーしたものは、どちらも元の写真のため）
    ordered.asReversed().flatMap { g -> g.asReversed() }
        .filter { m -> m.sourceName != null && m.fileKind != FileKind.RAW && !EditNaming.isEdit(m.fileName) }
        .forEachIndexed { i, m -> developed[m.id] = i + 1 }
    val heads = HashMap<Long, Long>()
    var pinned: PhotoEntity? = null
    if (ordered.size >= 2) {
        ordered.forEach { g ->
            // 組の代表：ショットの鍵を持つ行（組の代表だけが持つ）
            val head = g.firstOrNull { it.shotKey != null } ?: g.firstOrNull { it.isPairPrimary } ?: g.firstOrNull() ?: return@forEach
            g.forEach { heads[it.id] = head.id }
            val at = head.coverPinnedAt
            if (at != null && at > (pinned?.coverPinnedAt ?: Long.MIN_VALUE)) pinned = head
        }
    }
    return ViewerVersions(ordered.flatten(), developed, heads, pinned?.id)
}

/** 版の札（VersionSwitch に出す文字と読み上げのもと） */
sealed interface VersionTag {
    /**
     * アプリの編集の書き出し（手を入れたことを示すアイコン＋そのファイルの形式。「JPG」）。現像の書き出しと同じ形にそろえ、
     * 読み上げだけ「編集した JPG」と分ける。番号は付けない（2026-11-24 に利用者が決めた）
     */
    data class Edit(val format: String) : VersionTag

    /**
     * 別のフォルダの現像の書き出し（手を入れたことを示すアイコン＋そのファイル自身の形式。「JPG」）。
     * 同じ札が 2 つ以上あっても番号は付けない（2026-11-24 に利用者が決めた）
     */
    data class Developed(val format: String) : VersionTag

    /** そのほか。ファイルの形式（「JPG」「DNG」） */
    data class Format(val name: String) : VersionTag
}

/** 版の id → 札 */
internal fun versionTags(shot: ViewerVersions): Map<Long, VersionTag> {
    return shot.files.associate { v ->
        v.id to when {
            EditNaming.isEdit(v.fileName) -> VersionTag.Edit(formatName(v.fileName))
            v.id in shot.developed -> VersionTag.Developed(formatName(v.fileName))
            else -> VersionTag.Format(formatName(v.fileName))
        }
    }
}

/** ファイルの形式の札：拡張子の大文字（jpeg・jpe は JPG） */
internal fun formatName(fileName: String): String =
    FileKind.extensionOf(fileName).let { if (it == "jpeg" || it == "jpe") "JPG" else it.uppercase() }

/** 版の並び：編集済み（新しい順）→ JPG・HEIF → RAW → そのほか。左ほど表紙に近い */
private fun orderVersions(members: List<PhotoEntity>): List<PhotoEntity> =
    members.sortedWith(
        compareBy<PhotoEntity> { m ->
            when {
                EditNaming.isEdit(m.fileName) -> 0
                m.fileKind == FileKind.JPEG || m.fileKind == FileKind.HEIF -> 1
                m.fileKind == FileKind.RAW -> 2
                else -> 3
            }
        }.thenByDescending { RawPairing.editNumber(it.fileName) ?: 0 },
    )

/**
 * 版の切り替え（右上）。等幅の小さな文字で「編集 JPG DNG」のように並べ、表示中の版は濃い文字と下線。
 * 別のフォルダの現像の書き出しは、現像のアイコン＋何から現像したか（「DNG」）。
 * 押すと、その写真をその版で表示する（一覧・共有・削除は写真のまま）。
 * ショットの組が 2 つ以上あるとき（カメラ・タグから開いたとき）は、長押しでその版の組をショットの表紙に固定できる（SPEC 3.4）。
 * 固定しても並びは変えず、印も出さない
 */
@Composable
private fun VersionSwitch(
    shot: ViewerVersions,
    shownId: Long,
    onSelect: (PhotoEntity) -> Unit,
    /** 組の代表の id と、固定するか（false は固定をやめる） */
    onPin: (headId: Long, pinned: Boolean) -> Unit,
) {
    val tags = remember(shot) { versionTags(shot) }
    val pinLabel = stringResource(R.string.viewer_cover_pin)
    val unpinLabel = stringResource(R.string.viewer_cover_unpin)
    val haptic = LocalHapticFeedback.current
    // 長押しのメニューを出している版の id
    var menuFor by remember { mutableStateOf<Long?>(null) }
    // 右端の文字から画面の端までを、左の戻るアイコンの絵と画面の端の間（約 19）にそろえる（2026-11-14）。
    // 札が入りきらないとき（版が 5 つある写真を横向きの右の列で見るときなど）は、押しつぶさずに横に流す（H-6）
    // 札の並びはタブのまとまり（MASTER 8。H-11）
    Row(Modifier.padding(end = VERSIONS_END).horizontalScroll(rememberScrollState()).selectableGroup()) {
        shot.files.forEach { v ->
            val tag = tags.getValue(v.id)
            val selected = v.id == shownId
            val head = shot.heads[v.id]
            val pinned = head != null && head == shot.pinnedHead
            val menuLabel = if (pinned) unpinLabel else pinLabel
            // 横に流しているとき、表示中の版の札が見える所へ流す（めくって戻ったときなど。H-14）
            val requester = remember { BringIntoViewRequester() }
            LaunchedEffect(selected, v.id) {
                if (selected) requester.bringIntoView()
            }
            Box(
                Modifier
                    .bringIntoViewRequester(requester)
                    // 「JPG」など短い文字でも、押せる幅は 44 以上にする（文字は中央のまま）
                    .heightIn(min = LtTheme.dimens.touchTarget)
                    .widthIn(min = LtTheme.dimens.touchTarget)
                    // 選択の状態はタブとして伝える（selectable と同じ意味）
                    .semantics { this.selected = selected }
                    // 押したときの影は出さない（選ぶと文字の濃さと下線が動く。MASTER 4.1）。固定できないときは長押しで何もしない
                    .combinedClickable(
                        interactionSource = null,
                        indication = textFocusRing(),
                        role = Role.Tab,
                        onLongClickLabel = if (head != null) menuLabel else null,
                        onLongClick = head?.let {
                            {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                menuFor = v.id
                            }
                        },
                        hapticFeedbackEnabled = false,
                        onClick = { onSelect(v) },
                    )
                    .padding(horizontal = VERSION_PADDING),
                contentAlignment = Alignment.Center,
            ) {
                VersionLabel(tag, selected)
                if (head != null) {
                    // その版の下に出す
                    LtDropdownMenu(menuFor == v.id, { menuFor = null }) {
                        DropdownMenuItem(
                            text = { Text(menuLabel, style = LtTheme.typography.label, color = LtTheme.colors.ink) },
                            onClick = {
                                menuFor = null
                                onPin(head, !pinned)
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 版の札の中身。現像の書き出しは、文字と同じ高さ・色の現像のアイコン（ic_develop。手を入れた印）と、そのファイルの形式。
 * アプリの編集の書き出しも同じ形。読み上げは札全体で「現像した JPG」「編集した JPG」。選択中の下線は札全体の幅に引く
 */
@Composable
private fun VersionLabel(tag: VersionTag, selected: Boolean) {
    val ink = LtTheme.colors.ink
    val color = if (selected) ink else LtTheme.colors.inkMuted
    val style = LtTheme.typography.meta
    val text = when (tag) {
        is VersionTag.Edit -> tag.format
        is VersionTag.Developed -> tag.format
        is VersionTag.Format -> tag.name
    }
    // 手を入れた版（編集・現像）は、アイコンを付けて、読み上げで編集か現像かを言う
    val readout = when (tag) {
        is VersionTag.Edit -> stringResource(R.string.viewer_version_edit, tag.format)
        is VersionTag.Developed -> stringResource(R.string.viewer_version_developed, tag.format)
        is VersionTag.Format -> null
    }
    val adjusted = tag !is VersionTag.Format
    Row(
        Modifier
            .drawBehind {
                if (selected) {
                    val y = size.height + UNDERLINE_GAP.toPx()
                    drawLine(ink, Offset(0f, y), Offset(size.width, y), strokeWidth = UNDERLINE.toPx())
                }
            }
            .then(if (readout != null) Modifier.clearAndSetSemantics { contentDescription = readout } else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (adjusted) {
            val size = with(LocalDensity.current) { style.fontSize.toDp() }
            Icon(painterResource(R.drawable.ic_develop), null, Modifier.size(size), tint = color)
        }
        Text(text, if (adjusted) Modifier.padding(start = VERSION_ICON_GAP) else Modifier, style = style, color = color)
    }
}
