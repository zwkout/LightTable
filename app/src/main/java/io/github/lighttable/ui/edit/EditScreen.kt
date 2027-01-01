package io.github.lighttable.ui.edit

import io.github.lighttable.ui.components.ErrorNotice
import io.github.lighttable.ui.components.ErrorMessage
import androidx.compose.runtime.saveable.rememberSaveable
import io.github.lighttable.ui.components.pillFocusRing
import io.github.lighttable.ui.components.RingScrollRoom
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.indication
import android.content.Context
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.lighttable.AppContainer
import io.github.lighttable.R
import io.github.lighttable.data.media.MediaPermission
import io.github.lighttable.data.media.MediaStoreSource
import io.github.lighttable.edit.CropHandle
import io.github.lighttable.edit.CropRect
import io.github.lighttable.edit.EditGeometry
import io.github.lighttable.edit.EditRatio
import io.github.lighttable.edit.EditSnapshot
import io.github.lighttable.edit.EditState
import io.github.lighttable.edit.PhotoEditor
import io.github.lighttable.exif.FileKind
import io.github.lighttable.image.rawPicture
import io.github.lighttable.image.RawPreview
import io.github.lighttable.ui.appContainer
import io.github.lighttable.ui.components.LtConfirmDialog
import io.github.lighttable.ui.components.LtIconButton
import io.github.lighttable.ui.components.touchOutset
import androidx.compose.foundation.layout.PaddingValues
import io.github.lighttable.ui.components.pressShape
import io.github.lighttable.ui.components.PressPillBox
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import android.os.SystemClock
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animate
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import coil3.asImage
import coil3.memory.MemoryCache
import io.github.lighttable.ui.components.thumbCacheKey
import io.github.lighttable.ui.components.thumbModel
import io.github.lighttable.ui.navigation.LocalNavAnimation
import io.github.lighttable.ui.navigation.sharedPhoto
import io.github.lighttable.ui.theme.animatedColor
import io.github.lighttable.ui.theme.rememberAnimationsEnabled
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.derivedStateOf
import kotlinx.coroutines.delay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect

sealed interface EditUi {
    data object Loading : EditUi
    data object Failed : EditUi

    /** original は何も変えていない状態（リセットの行き先）。opened は開いたときの状態（前回の編集の設定） */
    data class Ready(val target: PhotoEditor.Target, val image: ImageBitmap, val opened: EditState, val original: EditState) : EditUi
}

/** 編集を開いたまま、ほかの画面へ移るよう頼まれたとき（J-1）：待つ、すぐ移る、破棄の確認を出す */
internal enum class EditLeave { Wait, Leave, Confirm }

/**
 * ほかの画面へ移るよう頼まれたときの扱い。写真を読み終えるまでは待つ（作り直した画面では、読み終えてから前の編集の途中が戻る）。
 * 変更があれば破棄の確認を出す。保存中は、保存が画面と切り離して最後まで走るので、すぐ移る
 */
internal fun editLeave(loaded: Boolean, changed: Boolean, saving: Boolean): EditLeave = when {
    !loaded -> EditLeave.Wait
    changed && !saving -> EditLeave.Confirm
    else -> EditLeave.Leave
}

/** 保存の結果 */
sealed interface SaveResult {
    data class Saved(val photoId: Long) : SaveResult
    data object Failed : SaveResult

    /**
     * 結果を出したあとも保存中のままにするか。保存できたら画面を離れるので、ビューアへ切り替わるまで × と「保存」を薄いままにする
     * （前は保存中を解いていて、切り替わるまでの 0.1〜0.2 秒、濃い色に戻って見えた）。失敗したら画面に残るので解く
     */
    val keepsSaving: Boolean get() = this is Saved
}

/** 元に戻す・やり直すための、前の状態と先の状態 */
data class EditHistory(val undo: List<EditState> = emptyList(), val redo: List<EditState> = emptyList())

class EditViewModel(
    private val c: AppContainer,
    private val context: Context,
    private val photoId: Long,
    /** 編集の状態と履歴を残す所（プロセスが終わっても戻す。C-11） */
    private val savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    val ui = MutableStateFlow<EditUi>(EditUi.Loading)
    val state = MutableStateFlow<EditState?>(null)
    val history = MutableStateFlow(EditHistory())
    val saving = MutableStateFlow(false)

    /** 指で動かし始めたときの状態（離したときに、1 回の変更として履歴に積む） */
    private var gestureFrom: EditState? = null

    init {
        open()
        // 開いたあとは、変わるたびに残す
        viewModelScope.launch {
            combine(state, history) { s, h -> s to h }.collect { (s, h) ->
                if (s == null) return@collect
                savedState[KEY_STATE] = EditSnapshot.encode(listOf(s))
                savedState[KEY_UNDO] = EditSnapshot.encode(h.undo)
                savedState[KEY_REDO] = EditSnapshot.encode(h.redo)
            }
        }
    }

    /** 編集する写真を読む。開けなかったあとの「もう一度」でも呼ぶ */
    fun open() {
        ui.value = EditUi.Loading
        viewModelScope.launch {
            ui.value = try {
                load(photoId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "編集の画面を開けない（写真 $photoId）", e)
                null
            } ?: EditUi.Failed
        }
    }

    /** 書き出しの元を、画面に出す大きさで読む（正立させた絵）。前回の設定があればそこから始める */
    private suspend fun load(photoId: Long): EditUi? {
        val target = c.editor.target(photoId) ?: return null.also { Log.w(TAG, "編集できる写真がない（写真 $photoId）") }
        val src = target.source
        val uri = MediaStoreSource.contentUri(src.mediaKind, src.mediaStoreId)
        val model: Any = if (src.fileKind == FileKind.RAW) RawPreview(uri, src.dateModified) else uri
        val request = ImageRequest.Builder(context).data(model).size(PREVIEW_SIDE).allowHardware(false).build()
        val bitmap = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
            ?: return null.also { Log.w(TAG, "写真を読めない（写真 $photoId）") }
        // 比率は、分かれば元の画素数から（縮めて読んだ絵の比率は端数がずれ、書き出しが 1px ずれる）。
        // RAW は書き出しと同じ絵（埋め込みのプレビューか RAW そのもの）の画素数から（C-3）
        val rawSize = if (src.fileKind == FileKind.RAW) {
            withContext(Dispatchers.IO) { runCatching { rawPicture(context.contentResolver, uri) }.getOrNull() }?.takeIf { it.width > 0 && it.height > 0 }
        } else null
        val aspect = when {
            rawSize != null -> rawSize.width.toFloat() / rawSize.height
            src.fileKind != FileKind.RAW && src.width > 0 && src.height > 0 -> src.aspect
            else -> bitmap.width.toFloat() / bitmap.height
        }
        val original = EditGeometry.initial(aspect)
        val opened = target.recipe?.let { r ->
            EditState(
                aspect = aspect,
                quarterTurns = r.quarterTurns,
                angle = r.angle,
                crop = CropRect(r.cropLeft, r.cropTop, r.cropRight, r.cropBottom),
                ratio = r.ratio?.let { name -> EditRatio.entries.firstOrNull { it.name == name } } ?: EditRatio.Free,
            )
        } ?: original
        // プロセスが終わって作り直したときは、残しておいた状態と履歴から始める
        history.value = EditHistory(EditSnapshot.decode(savedState[KEY_UNDO], aspect), EditSnapshot.decode(savedState[KEY_REDO], aspect))
        state.value = EditSnapshot.decode(savedState[KEY_STATE], aspect).singleOrNull() ?: opened
        return EditUi.Ready(target, bitmap.asImageBitmap(), opened, original)
    }

    /** 1 回の変更（回転・比率・リセット）。前の状態を履歴に積む */
    fun apply(next: EditState) {
        val now = state.value ?: return
        if (now == next) return
        history.value = EditHistory((history.value.undo + now).takeLast(MAX_HISTORY), emptyList())
        state.value = next
    }

    /** 指で動かし始めた（枠のつまみ、写真の拡大・移動、角度の目盛り） */
    fun begin() {
        gestureFrom = state.value
    }

    /** 指で動かしている途中の状態（履歴には積まない） */
    fun set(next: EditState) {
        state.value = next
    }

    /** 指を離した。動かしていれば、動かす前の状態を履歴に積む */
    fun end() {
        val from = gestureFrom ?: return
        gestureFrom = null
        val now = state.value ?: return
        if (now != from) history.value = EditHistory((history.value.undo + from).takeLast(MAX_HISTORY), emptyList())
    }

    fun undo() {
        val h = history.value
        val prev = h.undo.lastOrNull() ?: return
        val now = state.value ?: return
        history.value = EditHistory(h.undo.dropLast(1), h.redo + now)
        state.value = prev
    }

    fun redo() {
        val h = history.value
        val next = h.redo.lastOrNull() ?: return
        val now = state.value ?: return
        history.value = EditHistory(h.undo + now, h.redo.dropLast(1))
        state.value = next
    }

    /** 保存の結果。画面が受け取ったら consumeSaved で消す */
    val saved = MutableStateFlow<SaveResult?>(null)

    /**
     * 書き出す。結果は saved に出す（Saved は表示する写真の id）。
     * 保存はアプリ全体のスコープで走らせる。画面を閉じたり作り直したりしても、途中で取り消されない（C-1）
     */
    fun save() {
        val ready = ui.value as? EditUi.Ready ?: return
        val s = state.value ?: return
        if (saving.value) return
        saving.value = true
        c.appScope.launch {
            val result = try {
                val id = c.editor.save(ready.target, s)
                try {
                    primeViewer(id, ready, s)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "ビューアの絵を用意できない", e)
                } catch (e: OutOfMemoryError) {
                    // 書き出しはできている。ビューアは原寸を読むまで待つだけなので、落とさない
                    Log.w(TAG, "ビューアの絵を用意するメモリが足りない", e)
                }
                SaveResult.Saved(id)
            } catch (e: CancellationException) {
                saving.value = false
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "保存に失敗", e)
                SaveResult.Failed
            }
            // 結果を出してから保存中を解く（そのあいだに保存をもう一度押せないように）。保存できたときは解かない（keepsSaving）
            saved.value = result
            if (!result.keepsSaving) saving.value = false
        }
    }

    fun consumeSaved() {
        saved.value = null
    }

    /**
     * 書き出した写真を、ビューアがすぐに出せるようにする。編集の画面の絵を切り抜いて、
     * ビューアが原寸を読むまで代わりに出すサムネイル（記憶キャッシュ）に入れておく。
     * 戻る動きのあいだに写真が空にならず、切り抜き枠の位置からそのままビューアの位置へ動く
     */
    private suspend fun primeViewer(id: Long, ready: EditUi.Ready, s: EditState) {
        val row = c.photos.get(id) ?: return
        val uri = MediaStoreSource.contentUri(row.mediaKind, row.mediaStoreId)
        val bitmap = withContext(Dispatchers.Default) { EditPreview.render(ready.image.asAndroidBitmap(), s, PRIME_SIDE) }
        SingletonImageLoader.get(context).memoryCache?.set(
            MemoryCache.Key(thumbCacheKey(thumbModel(uri, row.fileKind, row.dateModified, row.sizeBytes))),
            MemoryCache.Value(bitmap.asImage()),
        )
    }

    private companion object {
        const val TAG = "LtEdit"
        const val KEY_STATE = "editState"
        const val KEY_UNDO = "editUndo"
        const val KEY_REDO = "editRedo"
        const val PREVIEW_SIDE = 2048
        const val PRIME_SIDE = 1600
        const val MAX_HISTORY = 50
    }
}

/**
 * 編集（SPEC 4.3.3、DESIGN.md 4.3.1）。トリミング・角度・90° 回転。
 * 上：× と「保存」（青）。中：地 surface に写真と切り抜き枠。角度の数値と目盛り。下：90° 回転、比率のチップ、元に戻す。
 * 保存すると元と同じフォルダ（DCIM・Pictures の外なら Pictures の同じ名前のフォルダ）に新しい JPEG を書き出し、onSaved に表示する写真の id を渡す。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditScreen(
    photoId: Long,
    onClose: () -> Unit,
    onSaved: (Long) -> Unit,
    /** ビューアに出ていた絵の比率と、記憶キャッシュのキー（編集の絵を読むまで、それを出して動きをつなぐ） */
    leadAspect: Float = 0f,
    leadKey: String? = null,
    /**
     * ほかの画面へ移るよう頼まれている（編集中に SD の通知を押した。J-1）。変更があれば破棄の確認を出し、
     * [onLeave] に移るか（true）、編集に残るか（false）を返す。変更がなければすぐ true
     */
    leaveRequested: Boolean = false,
    onLeave: (Boolean) -> Unit = {},
) {
    val container = appContainer()
    val context = LocalContext.current
    val vm = viewModel(key = "edit/$photoId") { EditViewModel(container, context.applicationContext, photoId, createSavedStateHandle()) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val stateOrNull by vm.state.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val saving by vm.saving.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var confirm by remember { mutableStateOf(false) }
    // ビューアへ戻るとき、切り抜き枠の位置からビューアの写真へつなぐ鍵（保存したら、書き出した写真の id）
    var sharedId by remember { mutableLongStateOf(photoId) }

    val ready = ui as? EditUi.Ready
    val state = stateOrNull
    val changed = ready != null && state != null && !state.sameAs(ready.opened)
    // 保存に失敗したら、この画面に残し、もう一度保存できるようにする（変更をやめたら消す）
    var saveFailed by rememberSaveable { mutableStateOf(false) }
    // 保存中は戻る操作を受けない（閉じても保存は最後まで走るが、ビューアへつなぐ動きと結果の知らせがなくなる。C-1）
    BackHandler(changed || saving) { if (!saving) confirm = true }
    val close = { if (saving) Unit else if (changed) confirm = true else onClose() }
    // ほかの画面へ移るよう頼まれたとき（J-1）：破棄の確認で「破棄」なら移り、「編集を続行」なら残る
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(leaveRequested, ui is EditUi.Loading) {
        if (!leaveRequested) return@LaunchedEffect
        when (editLeave(loaded = ui !is EditUi.Loading, changed = changed, saving = saving)) {
            EditLeave.Wait -> Unit
            EditLeave.Leave -> onLeave(true)
            EditLeave.Confirm -> {
                leaving = true
                confirm = true
            }
        }
    }
    // 変更を破棄して戻るとき：拡大・回転をほどきながら、写真をビューアで出る位置へ 1 回の動きで動かし、
    // まわりの表示は薄くして消す。着いたらビューアへ切り替える（写真はもうその位置にあるので、動かない）
    val windowSize = LocalWindowInfo.current.containerSize
    var canvasBounds by remember { mutableStateOf(Rect.Zero) }
    // 戻るときの写真の行き先（編集の写真の欄の中の座標）。null なら戻るところではない
    var exitTarget by remember { mutableStateOf<Rect?>(null) }
    val exiting = exitTarget != null
    val uiAlpha by animateFloatAsState(if (exiting) 0f else 1f, tween(LtMotion.STANDARD), label = "editUi")
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val viewerPanel = LtTheme.window.isLargeLandscape
    val panelWidth = LtTheme.dimens.viewerPanelLarge
    val exitInsets = WindowInsets.displayCutout.union(WindowInsets.navigationBarsIgnoringVisibility)
    val discard: () -> Unit = {
        val r = ready
        if (r == null || state == null || state == r.opened) {
            onClose()
        } else {
            // ビューアは写真を画面いっぱいに、比率のまま中央に置く（ZoomableImage と同じ）。
            // 大画面の横長の窓では、右の列（幅 320）を開いたときから出すので、その左に収める（SPEC 4.10）
            val a = r.opened.crop.width / r.opened.crop.height
            val fromLeft = if (viewerPanel) exitInsets.getLeft(density, layoutDirection).toFloat() else 0f
            val fromRight = if (viewerPanel) with(density) { panelWidth.toPx() } + exitInsets.getRight(density, layoutDirection) else 0f
            val ww = windowSize.width.toFloat() - fromLeft - fromRight
            val wh = windowSize.height.toFloat()
            val (w, h) = if (a > ww / wh) ww to ww / a else wh * a to wh
            val left = fromLeft + (ww - w) / 2 - canvasBounds.left
            val top = (wh - h) / 2 - canvasBounds.top
            exitTarget = Rect(left, top, left + w, top + h)
            vm.set(r.opened)
            scope.launch {
                // 端末のアニメーションの速さ（開発者向けオプションの倍率）に合わせて待つ。0 なら動かないので待たない
                val speed = android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
                delay((LtMotion.ENTER * speed).toLong())
                withFrameNanos {}
                onClose()
            }
        }
    }

    // 開くとき：ビューアに出ていた絵を、編集の写真が収まる位置に置き、ビューアからそこへ動かす（共有要素）。
    // 編集の写真は、画面に入りきってから出す（入る途中で出すと、動いている絵と二重に見える）
    val lead = remember(leadKey) {
        leadKey?.let { SingletonImageLoader.get(context).memoryCache?.get(MemoryCache.Key(it))?.image?.toBitmap()?.asImageBitmap() }
    }?.takeIf { leadAspect > 0f }
    val anim = LocalNavAnimation.current
    val entered = anim == null || anim.transition.currentState == EnterExitState.Visible
    var canvasShown by remember { mutableStateOf(false) }
    val leadIn = lead != null && !(entered && canvasShown)
    val saved by vm.saved.collectAsStateWithLifecycle()
    LaunchedEffect(saved) {
        when (val r = saved) {
            is SaveResult.Saved -> {
                // 鍵を書き出した写真に替えてから戻る（替えた鍵が画面に届くのを 1 コマ待つ）
                sharedId = r.photoId
                withFrameNanos {}
                vm.consumeSaved()
                onSaved(r.photoId)
            }
            SaveResult.Failed -> {
                vm.consumeSaved()
                saveFailed = true
            }
            null -> Unit
        }
    }
    val write: () -> Unit = vm::save
    // 元の写真の位置を書き出しに写すには、位置を読む許可が要る。最初の写真の許可と一緒に求めるが、
    // 前の版で許可した端末にはまだないので、保存のときに一度だけ求める（答えがどちらでも保存する。SPEC 4.3.3）
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { write() }
    val save: () -> Unit = {
        saveFailed = false
        if (!MediaPermission.canReadLocation(context) && !container.settings.current.mediaLocationAsked) {
            container.settings.update { it.copy(mediaLocationAsked = true) }
            locationLauncher.launch(MediaPermission.LOCATION)
        } else {
            write()
        }
    }

    // 開けない・保存できないときの帯。上の行（× と保存）のすぐ下に出す。開けないときも閉じずに残し、× で戻る。
    // 変更を破棄して戻る動きのあいだは、写真の欄の大きさが変わらないよう、出したままにする
    val retry = stringResource(R.string.action_retry)
    val error = when {
        ui is EditUi.Failed -> ErrorMessage(stringResource(R.string.edit_open_failed), retry, vm::open)
        saveFailed && (changed || exiting) -> ErrorMessage(stringResource(R.string.edit_save_failed), retry, save)
        else -> null
    }
    val notice: @Composable () -> Unit = {
        ErrorNotice(error, Modifier.fillMaxWidth().graphicsLayer { alpha = uiAlpha })
    }

    // 目盛りを動かしているあいだは、写真の拡大を指に付けて変える（遅れて追いかけない）
    var rulerDragging by remember { mutableStateOf(false) }

    // 大画面の横長の窓では、写真を左、操作を右の列（幅 320）に縦に並べる。縦長の窓は今のまま（下の操作は幅 560 の中に寄せる。SPEC 4.10）
    val window = LtTheme.window
    val sideColumn = window.isLargeLandscape

    // 上：×、元に戻す・やり直す、（縦の並びでは）リセット、保存
    val topRow: @Composable (withReset: Boolean) -> Unit = { withReset ->
        Row(
            Modifier.fillMaxWidth().graphicsLayer { alpha = uiAlpha }.padding(start = 4.dp, top = 12.dp, end = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LtIconButton(
                R.drawable.ic_close, stringResource(R.string.cd_edit_close), close,
                enabled = !saving,
            )
            val canUndo = history.undo.isNotEmpty() && !saving
            val canRedo = history.redo.isNotEmpty() && !saving
            LtIconButton(
                R.drawable.ic_undo, stringResource(R.string.cd_edit_undo), vm::undo,
                enabled = canUndo,
            )
            LtIconButton(
                R.drawable.ic_redo, stringResource(R.string.cd_edit_redo), vm::redo,
                enabled = canRedo,
            )
            Box(Modifier.weight(1f))
            if (withReset) ResetButton(ready, state, saving, vm)
            PressPillBox(save, enabled = changed && !saving) { press ->
                Box(
                    Modifier.heightIn(min = LtTheme.dimens.pressPill).pressShape(press, LtTheme.shapes.pill).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (saving) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = LtTheme.colors.confirm, strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(R.string.edit_save), style = LtTheme.typography.buttonLarge, color = if (changed) LtTheme.colors.confirm else LtTheme.colors.disabled)
                    }
                }
            }
        }
    }
    // 写真と切り抜き枠の欄
    val canvas: @Composable (Modifier) -> Unit = { modifier ->
        Box(
            modifier
                // 戻るときは、写真がほかの表示の上を通ってビューアの位置へ行く
                .zIndex(if (exiting) 1f else 0f)
                .onGloballyPositioned { canvasBounds = it.boundsInWindow() }
                .background(animatedColor(if (exiting) LtTheme.colors.background else LtTheme.colors.surface, "editCanvasBg")),
        ) {
            if (leadIn && lead != null) LeadImage(lead, leadAspect, sharedId)
            if (ready != null && state != null) {
                CropCanvas(
                    ready.image, state, instant = rulerDragging, onStart = vm::begin, onChange = vm::set, onEnd = vm::end,
                    sharedId = sharedId,
                    visible = lead == null || entered,
                    shared = !leadIn,
                    onShown = { canvasShown = true },
                    exitTarget = exitTarget,
                )
            }
        }
    }
    // 角度の数値と目盛り
    val angle: @Composable (EditState) -> Unit = { state ->
        Column(Modifier.fillMaxWidth()) {
            val angleText = formatAngle(state.angle)
            Text(angleText, Modifier.align(Alignment.CenterHorizontally).padding(top = 16.dp), style = LtTheme.typography.angleValue, color = LtTheme.colors.ink)
            var dragFrom by remember { mutableStateOf(state) }
            var rawAngle by remember { mutableFloatStateOf(0f) }
            // 動かした角度の、少し前までの記録（指を離すときのずれを打ち消すため）
            val trail = remember { ArrayDeque<Pair<Long, Float>>() }
            val latest by rememberUpdatedState(state)
            // 0° の近くで指を 2 秒ほど止めていたら、0° への吸い付きを外す（0.1〜0.3° に合わせたいことが多いため）。
            // 外れたときは、軽く震えて知らせる。次に動かし始めたら、また吸い付く
            var snapZero by remember { mutableStateOf(true) }
            val nearZero by remember { derivedStateOf { rulerDragging && snapZero && abs(rawAngle) < ZERO_HOLD_ZONE } }
            LaunchedEffect(nearZero) {
                if (!nearZero) return@LaunchedEffect
                delay(ZERO_HOLD_MS)
                snapZero = false
                haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                vm.set(EditGeometry.setAngle(dragFrom, rawAngle, snapZero = false))
            }
            AngleRuler(
                angle = state.angle,
                description = angleText,
                onStart = {
                    dragFrom = latest
                    rawAngle = latest.angle
                    trail.clear()
                    snapZero = true
                    rulerDragging = true
                    vm.begin()
                },
                onDrag = { degrees, time ->
                    rawAngle = (rawAngle + degrees).coerceIn(EditGeometry.MIN_ANGLE, EditGeometry.MAX_ANGLE)
                    trail.addLast(time to rawAngle)
                    while (trail.size > 2 && time - trail.first().first > (LIFT_WINDOW_MS + SETTLE_WINDOW_MS) * 2) trail.removeFirst()
                    val next = EditGeometry.setAngle(dragFrom, rawAngle, snapZero)
                    if (snapZero && next.angle == 0f && latest.angle != 0f) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    vm.set(next)
                },
                onEnd = { time ->
                    // 指を離すときは、指先が転がって最後に少しだけ動きやすい。指を止めて合わせたあと、離す直前の短いあいだに
                    // 少しだけ動いたときは、その動きはなかったことにする（ゆっくり動かし続けていたときは、そのまま）
                    val before = trail.lastOrNull { it.first <= time - LIFT_WINDOW_MS }?.second
                    val earlier = trail.lastOrNull { it.first <= time - LIFT_WINDOW_MS - SETTLE_WINDOW_MS }?.second
                    val settled = before != null && earlier != null && abs(before - earlier) <= SETTLE_TOLERANCE
                    if (settled && abs(before!! - rawAngle) <= LIFT_TOLERANCE) vm.set(EditGeometry.setAngle(dragFrom, before, snapZero))
                    trail.clear()
                    rulerDragging = false
                    vm.end()
                },
                onSet = { vm.apply(EditGeometry.setAngle(latest, it)) },
            )
        }
    }
    val rotate: @Composable (EditState, PaddingValues) -> Unit = { state, touch ->
        LtIconButton(
            R.drawable.ic_rotate_left,
            stringResource(R.string.cd_rotate_left),
            { vm.apply(EditGeometry.rotateLeft(state)) },
            iconSize = LtTheme.dimens.actionIcon,
            tooltipAbove = true,
            touchPadding = touch,
        )
    }

    if (sideColumn) {
        Row(Modifier.fillMaxSize().background(LtTheme.colors.background).systemBarsPadding()) {
            canvas(Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.width(LtTheme.dimens.editPanelLarge).fillMaxHeight()) {
                topRow(false)
                notice()
                if (ready != null && state != null) Column(Modifier.weight(1f).fillMaxWidth().graphicsLayer { alpha = uiAlpha }) {
                    angle(state)
                    // 比率のチップは、列の幅に入るだけ並べて折り返す（横に流さない）
                    FlowRow(
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(RATIO_GAP),
                    ) {
                        EditRatio.entries.forEach { r ->
                            RatioChip(r, state.imageAspect, selected = state.ratio == r, onClick = { vm.apply(EditGeometry.setRatio(state, r)) }, bottomTouch = 0.dp)
                        }
                    }
                    Box(Modifier.weight(1f))
                    // 下：90° 回転とリセット。回転の絵の左端を、上の × の絵の左端にそろえる
                    Row(
                        Modifier.fillMaxWidth().padding(start = 6.5.dp, end = 8.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        rotate(state, PaddingValues())
                        Box(Modifier.weight(1f))
                        ResetButton(ready, state, saving, vm)
                    }
                }
            }
        }
    } else {
        Column(Modifier.fillMaxSize().background(LtTheme.colors.background).systemBarsPadding()) {
            topRow(true)
            notice()
            canvas(Modifier.weight(1f).fillMaxWidth())
            // 大画面の縦長の窓では、下の操作を幅 560 の中に寄せる（スマホは全幅のまま）
            if (ready != null && state != null) Column(
                Modifier.fillMaxWidth().graphicsLayer { alpha = uiAlpha }
                    .then(if (window.isLarge) Modifier.wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = window.actionBarMaxWidth) else Modifier),
            ) {
                angle(state)
                Row(
                    // 左端の回転のアイコン（24）の絵の左端を、ヘッダーの ×（22）の絵の左端にそろえる（2026-11-14）
                    // 下の余白（BOTTOM_ROW_BOTTOM）は行には付けず、回転と比率のチップの押せる範囲に入れる（押せない帯を作らない。2026-11-17）
                    Modifier.fillMaxWidth().padding(start = 6.5.dp, end = 12.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    rotate(state, PaddingValues(bottom = BOTTOM_ROW_BOTTOM))
                    RingScrollRoom {
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = RATIO_GAP / 2), horizontalArrangement = Arrangement.spacedBy(RATIO_GAP)) {
                            EditRatio.entries.forEach { r ->
                                RatioChip(r, state.imageAspect, selected = state.ratio == r, onClick = { vm.apply(EditGeometry.setRatio(state, r)) })
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirm) {
        LtConfirmDialog(
            title = stringResource(R.string.edit_discard_title),
            body = null,
            confirmLabel = stringResource(R.string.edit_discard),
            onConfirm = if (leaving) ({
                confirm = false
                leaving = false
                onLeave(true)
            }) else discard,
            onDismiss = {
                confirm = false
                if (leaving) {
                    leaving = false
                    onLeave(false)
                }
            },
            dismissLabel = stringResource(R.string.edit_continue),
        )
    }
}

/** リセット：このアプリでの変更をすべてやめ、元の写真へ。押したときの影は、文字のまわりのピルにだけ出す（MASTER 4.1） */
@Composable
private fun ResetButton(ready: EditUi.Ready?, state: EditState?, saving: Boolean, vm: EditViewModel) {
    val canReset = ready != null && state != null && state != ready.original && !saving
    PressPillBox({ ready?.let { vm.apply(it.original) } }, enabled = canReset) { press ->
        Box(
            Modifier.heightIn(min = LtTheme.dimens.pressPill).pressShape(press, LtTheme.shapes.pill).padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(R.string.edit_reset),
                style = LtTheme.typography.label,
                color = animatedColor(if (canReset) LtTheme.colors.ink else LtTheme.colors.disabled, "resetTint"),
            )
        }
    }
}

/** 写真の欄の中で、切り抜き枠の周りに残す余白（四隅のつまみを触れるように。画面の端の戻るジェスチャーの範囲からも離す） */
private val CANVAS_MARGIN = 36.dp

/** 下の段（回転・比率）の下の余白と、比率のチップの間 */
private val BOTTOM_ROW_BOTTOM = 24.dp
private val RATIO_GAP = 8.dp

/** 指を離す直前の、なかったことにする時間（ms）と、角度の幅（度） */
private const val LIFT_WINDOW_MS = 70L
private const val LIFT_TOLERANCE = 0.35f

/** 0° の吸い付きを外すまで、0° の近く（度）で指を止めておく時間（ms） */
private const val ZERO_HOLD_ZONE = 1f
private const val ZERO_HOLD_MS = 2000L

/** その前に、指が止まっていたとみなす時間（ms）と、角度の幅（度） */
private const val SETTLE_WINDOW_MS = 120L
private const val SETTLE_TOLERANCE = 0.1f

/**
 * 比率のチップ。名前の左に、その比率の小さな四角の絵を添える（自由は四隅の L 字だけ、元の比率は写真の比率）。
 * 見た目は高さ 32 のピル、タップ領域は高さ 44（LtTagChip と同じ）
 */
@Composable
private fun RatioChip(r: EditRatio, imageAspect: Float, selected: Boolean, onClick: () -> Unit, bottomTouch: Dp = BOTTOM_ROW_BOTTOM) {
    val colors = LtTheme.colors
    val fg = animatedColor(if (selected) colors.background else colors.ink, "ratioFg")
    // 押したときの影は出さない（選ぶと地の色が動く。MASTER 4.1）
    // 押せる範囲は、隣のチップとの間を半分ずつと、行の下の余白まで（見た目の位置は変わらない。2026-11-17）
    val touch = PaddingValues(horizontal = RATIO_GAP / 2)
    val focus = remember { MutableInteractionSource() }
    Box(
        Modifier
            .touchOutset(touch)
            .selectable(selected, interactionSource = focus, indication = null, role = Role.Tab, onClick = onClick)
            .padding(touch)
            .padding(bottom = bottomTouch)
            .heightIn(min = LtTheme.dimens.touchTarget),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .indication(focus, pillFocusRing())
                .heightIn(min = LtTheme.dimens.tagChip)
                .clip(LtTheme.shapes.pill)
                .background(animatedColor(if (selected) colors.ink else colors.background, "ratioBg"))
                .border(1.dp, animatedColor(if (selected) colors.ink else colors.outline, "ratioBorder"), LtTheme.shapes.pill)
                .padding(start = 10.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Canvas(Modifier.size(16.dp)) {
                val stroke = 1.4.dp.toPx()
                val box = size.minDimension - stroke
                val a = r.value(imageAspect) ?: 1f
                val (w, h) = if (a >= 1f) box to box / a else box * a to box
                val tl = Offset((size.width - w) / 2, (size.height - h) / 2)
                if (r == EditRatio.Free) {
                    // 自由：四隅の L 字だけ
                    val l = box * 0.3f
                    val corners = listOf(
                        floatArrayOf(tl.x, tl.y, 1f, 1f), floatArrayOf(tl.x + w, tl.y, -1f, 1f),
                        floatArrayOf(tl.x, tl.y + h, 1f, -1f), floatArrayOf(tl.x + w, tl.y + h, -1f, -1f),
                    )
                    for ((cx, cy, sx, sy) in corners) {
                        drawLine(fg, Offset(cx, cy), Offset(cx + sx * l, cy), stroke, cap = StrokeCap.Round)
                        drawLine(fg, Offset(cx, cy), Offset(cx, cy + sy * l), stroke, cap = StrokeCap.Round)
                    }
                } else {
                    drawRoundRect(fg, tl, Size(w, h), CornerRadius(1.5.dp.toPx()), style = Stroke(stroke))
                }
            }
            Text(ratioLabel(r), style = LtTheme.typography.chip, color = fg, maxLines = 1)
        }
    }
}

/**
 * ビューアから動いてくる絵。編集の写真が収まる位置（余白 CANVAS_MARGIN を残して画面いっぱい。CropCanvas と同じ）に置く。
 * ビューアの写真と同じ鍵の共有要素なので、ビューアの位置からここへ動いてくる
 */
@Composable
private fun LeadImage(image: ImageBitmap, aspect: Float, sharedId: Long) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = minOf(maxWidth - CANVAS_MARGIN * 2, (maxHeight - CANVAS_MARGIN * 2) * aspect)
        val h = w / aspect
        Box(Modifier.align(Alignment.Center).size(w, h).sharedPhoto(sharedId)) {
            Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

/** 編集の結果を、編集の画面の絵から作る（保存したあと、ビューアが原寸を読むまで出す絵） */
internal object EditPreview {
    /** src は正立させた写真（高さが単位 1）。長い辺が maxSide までの、切り抜いて回した絵を返す */
    fun render(src: android.graphics.Bitmap, s: EditState, maxSide: Int): android.graphics.Bitmap {
        val unit = src.height.toFloat()
        val w = s.crop.width * unit
        val h = s.crop.height * unit
        val k = min(1f, maxSide / maxOf(w, h))
        val out = android.graphics.Bitmap.createBitmap((w * k).roundToInt().coerceAtLeast(1), (h * k).roundToInt().coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        // 写真の点（中心が原点）→ 回す → 枠の左上が原点 → 縮める（画面の描き方と同じ順。書き出しと同じ計算）
        val t = EditGeometry.cropTransform(
            s, EditGeometry.totalRotation(s, 0), false,
            originX = -src.width / 2f, originY = -src.height / 2f, srcScale = 1f, unit = unit, outScale = k,
        )
        val m = android.graphics.Matrix().apply { setValues(t.values()) }
        android.graphics.Canvas(out).drawBitmap(src, m, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        return out
    }
}

@Composable
private fun ratioLabel(r: EditRatio): String = when (r) {
    EditRatio.Free -> stringResource(R.string.edit_ratio_free)
    EditRatio.Original -> stringResource(R.string.edit_ratio_original)
    else -> "${r.w}:${r.h}"
}

/** 角度の表示（`+2.5°`、`−2.5°`、`0.0°`。マイナスは「−」） */
internal fun formatAngle(a: Float): String {
    val sign = when {
        a > 0f -> "+"
        a < 0f -> "−"
        else -> ""
    }
    // 小数点は端末の言語によらず点にする（カンマを使う言語で「+2,5°」にならないように。C-12）
    return "$sign${String.format(java.util.Locale.ROOT, "%.1f", abs(a))}°"
}

private enum class CanvasGesture { None, Handle, Transform }

/**
 * 写真と切り抜き枠。枠は画面に対してまっすぐで、写真が角度ぶん回る。
 * 枠の四隅・四辺をドラッグで動かす（動かしているあいだは画面の倍率を止め、離すと枠が画面いっぱいへ戻る）。
 * 枠の中を 1 本指・2 本指で動かすと、写真を拡大・移動する。
 * 90° 回したとき（元に戻す・やり直す・リセットで向きが変わったときも）は、写真と枠がいっしょに回って収まる。
 * 枠の位置には、ビューアの写真とつなぐ見えない箱（共有要素。鍵は sharedId）を置く。ビューアへ戻るとき、写真が枠の位置から動く
 */
@Composable
private fun CropCanvas(
    image: ImageBitmap,
    state: EditState,
    instant: Boolean,
    onStart: () -> Unit,
    onChange: (EditState) -> Unit,
    onEnd: () -> Unit,
    sharedId: Long,
    /** 描くか（ビューアから絵が動いてくるあいだは描かない） */
    visible: Boolean = true,
    /** 切り抜き枠の位置に、ビューアとつなぐ見えない箱を置くか */
    shared: Boolean = true,
    /** 写真を収めて、描ける状態になったとき */
    onShown: () -> Unit = {},
    /** 戻るときの写真の行き先（この欄の中の座標）。あれば枠をそこへ動かし、枠の外の写真と覆いは薄くして消す */
    exitTarget: Rect? = null,
) {
    val colors = LtTheme.colors
    // 枠と覆いは、写真が見えてから薄く現れる
    val frameAlpha by animateFloatAsState(if (visible && exitTarget == null) 1f else 0f, tween(LtMotion.STANDARD), label = "cropFrame")
    val outsideAlpha by animateFloatAsState(if (exitTarget == null) 1f else 0f, tween(LtMotion.STANDARD), label = "cropOutside")
    var size by remember { mutableStateOf(IntSize.Zero) }
    val current by rememberUpdatedState(state)
    val scale = remember { Animatable(0f) }
    val offsetX = remember { Animatable(0f) }
    val offsetY = remember { Animatable(0f) }
    var gesture by remember { mutableStateOf(CanvasGesture.None) }
    val margin = with(LocalDensity.current) { CANVAS_MARGIN.toPx() }
    val animations = rememberAnimationsEnabled()

    // 90° 回したときの動き。向きが変わったら、前の向きに見える角度（spin）から 0 へ回す。
    // 新しい向きが描かれる最初のコマから前の向きに見えるよう、spin は組み立てのあいだに決める
    var spin by remember { mutableFloatStateOf(0f) }
    var seenTurns by remember { mutableIntStateOf(state.quarterTurns) }
    var seenAngle by remember { mutableFloatStateOf(state.angle) }
    var spinRev by remember { mutableIntStateOf(0) }
    if (seenTurns != state.quarterTurns) {
        val steps = ((state.quarterTurns - seenTurns) % 4 + 4) % 4
        seenTurns = state.quarterTurns
        if (animations) spin -= when (steps) {
            1 -> 90f
            3 -> -90f
            else -> 180f
        }
        spinRev++
    }
    // 角度が飛んで変わったとき（元に戻す・リセット・破棄）も回して収める。目盛りを動かしているあいだは指に付けたまま
    if (seenAngle != state.angle) {
        if (animations && !instant) spin -= state.angle - seenAngle
        seenAngle = state.angle
        spinRev++
    }
    LaunchedEffect(spinRev) {
        if (spin != 0f) animate(spin, 0f, animationSpec = tween(LtMotion.ENTER, easing = LtMotion.standardEasing)) { v, _ -> spin = v }
    }

    // 枠を画面いっぱい（余白を残して）に収める倍率と位置
    LaunchedEffect(state.crop, size, gesture, instant, exitTarget) {
        if (size == IntSize.Zero || gesture == CanvasGesture.Handle) return@LaunchedEffect
        val target = exitTarget
        val k = if (target != null) target.width / state.crop.width
        else min((size.width - 2 * margin) / state.crop.width, (size.height - 2 * margin) / state.crop.height)
        val x = (target?.center?.x ?: (size.width / 2f)) - state.crop.centerX * k
        val y = (target?.center?.y ?: (size.height / 2f)) - state.crop.centerY * k
        if (scale.value == 0f || gesture == CanvasGesture.Transform || instant) {
            val first = scale.value == 0f
            scale.snapTo(k); offsetX.snapTo(x); offsetY.snapTo(y)
            if (first) onShown()
        } else {
            val spec = tween<Float>(LtMotion.ENTER, easing = LtMotion.standardEasing)
            launch { scale.animateTo(k, spec) }
            launch { offsetX.animateTo(x, spec) }
            launch { offsetY.animateTo(y, spec) }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier
                .fillMaxSize()
                // 戻るときは欄の外まで描く（ビューアの位置は欄の外にかかる）
                .then(if (exitTarget == null) Modifier.clipToBounds() else Modifier)
                .onSizeChanged { size = it }
                .pointerInput(Unit) {
                    val touch = 24.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val k = scale.value
                        if (k <= 0f) return@awaitEachGesture
                        val rect = screenRect(current.crop, k, offsetX.value, offsetY.value)
                        val handle = hitHandle(down.position, rect, touch)
                        onStart()
                        try {
                            if (handle != null) {
                                gesture = CanvasGesture.Handle
                                var last = down.position
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    val d = change.position - last
                                    last = change.position
                                    if (d != Offset.Zero) onChange(EditGeometry.dragHandle(current, handle, d.x / k, d.y / k))
                                    change.consume()
                                }
                            } else {
                                gesture = CanvasGesture.Transform
                                while (true) {
                                    val event = awaitPointerEvent()
                                    if (event.changes.none { it.pressed }) break
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    val centroid = event.calculateCentroid()
                                    if (centroid.isSpecified && (zoom != 1f || pan != Offset.Zero)) {
                                        val s = scale.value
                                        val pivot = (centroid - Offset(offsetX.value, offsetY.value)) / s
                                        onChange(EditGeometry.transform(current, zoom, pivot.x, pivot.y, pan.x / s, pan.y / s))
                                    }
                                    event.changes.forEach { if (it.pressed) it.consume() }
                                }
                            }
                        } finally {
                            gesture = CanvasGesture.None
                            onEnd()
                        }
                    }
                },
        ) {
            val k = scale.value
            if (k <= 0f || !visible) return@Canvas
            val o = Offset(offsetX.value, offsetY.value)
            val cropRect = screenRect(state.crop, k, o.x, o.y)
            // 回る動きは、写真の中心（画面の o）を軸にする。動きの始めは、前の向きのときとぴったり重なる
            withTransform({ rotate(spin, pivot = o) }) {
                val photo: DrawScope.(Float) -> Unit = { alpha ->
                    withTransform({
                        translate(o.x, o.y)
                        scale(k, k, pivot = Offset.Zero)
                        rotate(state.angle, pivot = Offset.Zero)
                        rotate(state.quarterTurns * 90f, pivot = Offset.Zero)
                        scale(1f / image.height, 1f / image.height, pivot = Offset.Zero)
                    }) {
                        drawImage(
                            image,
                            dstOffset = IntOffset(-image.width / 2, -image.height / 2),
                            dstSize = IntSize(image.width, image.height),
                            alpha = alpha,
                            filterQuality = FilterQuality.Medium,
                        )
                    }
                }
                if (outsideAlpha < 1f) {
                    // 戻るとき：枠の中だけを濃く残し、枠の外は薄くして消す（ビューアに出るのは枠の中だけ）
                    if (outsideAlpha > 0f) photo(outsideAlpha)
                    clipRect(cropRect.left, cropRect.top, cropRect.right, cropRect.bottom) { photo(1f) }
                } else {
                    photo(1f)
                }
                drawCropFrame(cropRect, colors.cropShade, colors.cropFrame, frameAlpha)
            }
        }
        // ビューアの写真とつなぐ見えない箱。画面に入り終えてから置く（開くときにビューアの写真が、空の箱へ吸い込まれないように）
        val anim = LocalNavAnimation.current
        if (shared && (anim == null || anim.transition.currentState == EnterExitState.Visible)) {
            Box(
                Modifier
                    .offset {
                        val r = screenRect(state.crop, scale.value, offsetX.value, offsetY.value)
                        IntOffset(r.left.roundToInt(), r.top.roundToInt())
                    }
                    .layout { measurable, _ ->
                        val r = screenRect(state.crop, scale.value, offsetX.value, offsetY.value)
                        val w = r.width.roundToInt().coerceAtLeast(1)
                        val h = r.height.roundToInt().coerceAtLeast(1)
                        val p = measurable.measure(Constraints.fixed(w, h))
                        layout(w, h) { p.place(0, 0) }
                    }
                    .sharedPhoto(sharedId),
            )
        }
        // 四隅のつまみは、端末の戻るジェスチャー（画面の左右の端から引く）より先に受ける。
        // 枠が画面の端の近くにあると、左の隅を引いたつもりが戻るになってしまったため（2026-11-03）
        CropHandle.entries.filter { it.isCorner }.forEach { h ->
            Box(
                Modifier
                    .offset {
                        val r = screenRect(state.crop, scale.value, offsetX.value, offsetY.value)
                        val half = 24.dp.roundToPx()
                        IntOffset((if (h.sx < 0) r.left else r.right).toInt() - half, (if (h.sy < 0) r.top else r.bottom).toInt() - half)
                    }
                    .size(48.dp)
                    .systemGestureExclusion(),
            )
        }
    }
}

private fun screenRect(c: CropRect, k: Float, ox: Float, oy: Float) = Rect(c.left * k + ox, c.top * k + oy, c.right * k + ox, c.bottom * k + oy)

/** 触れた点がどのつまみか。四隅を先に見る。どれでもなければ null */
private fun hitHandle(p: Offset, r: Rect, touch: Float): CropHandle? {
    CropHandle.entries.filter { it.isCorner }.forEach { h ->
        val cx = if (h.sx < 0) r.left else r.right
        val cy = if (h.sy < 0) r.top else r.bottom
        if (hypot(p.x - cx, p.y - cy) <= touch) return h
    }
    val inX = p.x > r.left && p.x < r.right
    val inY = p.y > r.top && p.y < r.bottom
    return when {
        inX && abs(p.y - r.top) <= touch -> CropHandle.Top
        inX && abs(p.y - r.bottom) <= touch -> CropHandle.Bottom
        inY && abs(p.x - r.left) <= touch -> CropHandle.Left
        inY && abs(p.x - r.right) <= touch -> CropHandle.Right
        else -> null
    }
}

/** 枠の外を地の色で薄く覆い、枠線（cropFrame の 1dp）・三分割の線・四隅の L 字（20×20、太さ 3、外へ 3 はみ出す）を描く */
private fun DrawScope.drawCropFrame(r: Rect, shadeColor: Color, frameColor: Color, alpha: Float = 1f) {
    if (alpha <= 0f) return
    val shade = shadeColor.copy(alpha = shadeColor.alpha * alpha)
    // 覆いは画面の外まで広げる（90° 回る動きのあいだ、回した覆いの角から写真がのぞかないように）
    val far = size.maxDimension * 2
    drawRect(shade, Offset(-far, -far), Size(size.width + 2 * far, r.top + far))
    drawRect(shade, Offset(-far, r.bottom), Size(size.width + 2 * far, size.height - r.bottom + far))
    drawRect(shade, Offset(-far, r.top), Size(r.left + far, r.height))
    drawRect(shade, Offset(r.right, r.top), Size(size.width - r.right + far, r.height))
    val line = frameColor.copy(alpha = frameColor.alpha * alpha)
    val thin = 1.dp.toPx()
    for (i in 1..2) {
        val x = r.left + r.width * i / 3
        val y = r.top + r.height * i / 3
        drawLine(line.copy(alpha = 0.55f * alpha), Offset(x, r.top), Offset(x, r.bottom), thin)
        drawLine(line.copy(alpha = 0.55f * alpha), Offset(r.left, y), Offset(r.right, y), thin)
    }
    drawRect(line.copy(alpha = 0.9f * alpha), r.topLeft, r.size, style = androidx.compose.ui.graphics.drawscope.Stroke(thin))
    val len = 20.dp.toPx()
    val w = 3.dp.toPx()
    val out = 3.dp.toPx() - w / 2
    for ((cx, cy, sx, sy) in listOf(
        listOf(r.left - out, r.top - out, 1f, 1f),
        listOf(r.right + out, r.top - out, -1f, 1f),
        listOf(r.left - out, r.bottom + out, 1f, -1f),
        listOf(r.right + out, r.bottom + out, -1f, -1f),
    )) {
        drawLine(line, Offset(cx, cy), Offset(cx + sx * len, cy), w)
        drawLine(line, Offset(cx, cy), Offset(cx, cy + sy * len), w)
    }
}

/**
 * 角度の目盛り（DESIGN.md 4.3.1）。1° ごとに短い線、5° ごとに長い線。1° = 6dp。中央の線はアクセント色。
 * 左右にドラッグして回す（左へ動かすと時計回り）。0.1° 刻み。onDrag と onEnd には、指の動きの時刻（uptime、ms）を添える
 */
@Composable
private fun AngleRuler(
    angle: Float,
    description: String,
    onStart: () -> Unit,
    onDrag: (degrees: Float, time: Long) -> Unit,
    onEnd: (time: Long) -> Unit,
    onSet: (Float) -> Unit,
) {
    val colors = LtTheme.colors
    val label = stringResource(R.string.cd_edit_angle)
    Canvas(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = LtTheme.dimens.cardGutter)
            .height(LtTheme.dimens.touchTarget)
            .semantics {
                contentDescription = label
                stateDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(
                    angle,
                    EditGeometry.MIN_ANGLE..EditGeometry.MAX_ANGLE,
                    steps = ((EditGeometry.MAX_ANGLE - EditGeometry.MIN_ANGLE) * EditGeometry.ANGLE_DIVISIONS).toInt() - 1,
                )
                setProgress { v -> onSet(v); true }
            }
            .pointerInput(Unit) {
                val perDegree = 6.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var started = false
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                        change.consume()
                        if (!started) {
                            started = true
                            onStart()
                        }
                        onDrag(-over / perDegree, change.uptimeMillis)
                    } ?: run {
                        if (started) onEnd(SystemClock.uptimeMillis())
                        return@awaitEachGesture
                    }
                    var last = start.uptimeMillis
                    horizontalDrag(start.id) { change ->
                        // 動いた量は、受けた印を付ける前に読む（付けたあとは 0 になる）
                        val dx = change.positionChange().x
                        change.consume()
                        last = change.uptimeMillis
                        onDrag(-dx / perDegree, last)
                    }
                    onEnd(maxOf(last, SystemClock.uptimeMillis()))
                }
            },
    ) {
        val step = 6.dp.toPx()
        val cx = size.width / 2
        val cy = size.height / 2
        for (d in -45..45) {
            val x = cx + (d - angle) * step
            if (x < -2f || x > size.width + 2f) continue
            val long = d % 5 == 0
            val h = (if (long) 18.dp else 10.dp).toPx()
            drawLine(if (long) colors.ink else colors.disabled, Offset(x, cy - h / 2), Offset(x, cy + h / 2), 1.dp.toPx())
        }
        val h = 28.dp.toPx()
        drawLine(colors.accent, Offset(cx, cy - h / 2), Offset(cx, cy + h / 2), 2.dp.toPx())
    }
}
