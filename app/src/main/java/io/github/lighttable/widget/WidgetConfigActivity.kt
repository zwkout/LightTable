package io.github.lighttable.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import io.github.lighttable.ui.components.ScreenRotation
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.lighttable.AppContainer
import io.github.lighttable.LightTableApp
import io.github.lighttable.MainActivity
import io.github.lighttable.R
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.ui.components.BottomActionBar
import io.github.lighttable.ui.components.BottomActionBarDefaults
import io.github.lighttable.ui.components.CheckableThumbStripRow
import io.github.lighttable.ui.components.CollapsingHeaderColumn
import io.github.lighttable.ui.components.LtAccentTextButton
import io.github.lighttable.ui.components.LtPrimaryButton
import io.github.lighttable.ui.components.LtSubHeader
import io.github.lighttable.ui.components.LtTabRow
import io.github.lighttable.ui.components.LtTextAction
import io.github.lighttable.ui.components.PickDoneBar
import io.github.lighttable.ui.components.PressLayer
import io.github.lighttable.ui.components.SettingsSectionTitle
import io.github.lighttable.ui.components.SettingsSegment
import io.github.lighttable.ui.components.SettingsSwitchRow
import io.github.lighttable.ui.components.ThumbImage
import io.github.lighttable.ui.components.ThumbSource
import io.github.lighttable.ui.components.thumbSource
import io.github.lighttable.ui.format.folderLocation
import io.github.lighttable.ui.format.folderTitle
import io.github.lighttable.ui.format.formatCount
import io.github.lighttable.ui.format.photoCount
import io.github.lighttable.ui.library.AlbumRow
import io.github.lighttable.ui.library.CameraRow
import io.github.lighttable.ui.library.TagRow
import io.github.lighttable.ui.library.albumRows
import io.github.lighttable.ui.library.cameraRows
import io.github.lighttable.ui.library.tagRows
import io.github.lighttable.ui.theme.LightTableTheme
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.animatedFloat
import io.github.lighttable.ui.theme.ltPagerFling
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ウィジェットの設定（SPEC 4.5）。見本とオプション（表示・シャッフル・モノクロ）の画面が主で、見本を押すと
 * 「写真を選ぶ」（アルバム・タグ・カメラ）へ進む。
 * - ホーム画面がウィジェットを置くとき・設定し直すとき：appWidgetId が付いて開く。決めるボタンは置かず、× や端末の戻る操作で
 *   閉じたとき（ほかの画面へ移ったときも）に、そのウィジェットへ付ける。写真を選んでいなければ付けない（置くときは置かれない）
 * - アプリのアイコンの長押しの「ウィジェットを追加」：appWidgetId なしで開く。この入口だけ下に「ウィジェットを追加」のボタンを置き、
 *   押したらホーム画面に置いてもらう（× で閉じたら置かない）
 * どちらも主の画面から始める（設定し直しは、今の設定が入った状態）
 */
class WidgetConfigActivity : ComponentActivity() {

    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    /** 置いてある（置こうとしている）ウィジェットに付ける今の設定。写真を選んでいなければ null */
    private var current: WidgetConfig? = null

    /** 最後にウィジェットへ付けた設定（同じなら、閉じても写真を選び直さない） */
    private var applied: WidgetConfig? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // スマートフォンは縦に固定する（SPEC 4.9）
        ScreenRotation.apply(this)
        val container = (application as LightTableApp).container
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        widgetId = id
        val placed = id != AppWidgetManager.INVALID_APPWIDGET_ID
        // 写真を選ばずに閉じたら、ホーム画面はウィジェットを置かない
        if (placed) setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        val saved = if (placed) container.widgets.get(id) else null
        applied = saved
        // 置いてあるウィジェットの設定し直し（設定がすでにある）だけ、閉じるときにホーム画面へ移る
        reconfigure = saved != null

        setContent {
            LightTableTheme {
                val vm = viewModel { WidgetConfigViewModel(container, saved ?: WidgetConfig()) }
                WidgetConfigScreen(
                    vm = vm,
                    // 「ウィジェットを追加」のボタンは、アイコンの長押しから開いたときだけ
                    addLabel = if (placed) null else stringResource(R.string.widget_add),
                    onConfig = { config -> if (placed) track(config) },
                    onClose = ::close,
                    onOpenApp = {
                        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        close()
                    },
                    onAdd = { config ->
                        // ホーム画面に置く確認が出るので、ホームへは移らずにそのまま閉じる
                        SlideshowWidget.requestPin(this, config)
                        finish()
                    },
                )
            }
        }
    }

    /**
     * 置くウィジェットの今の設定を覚える。写真を選んでいれば、閉じたときに置かれるように結果を「決めた」にしておく
     * （ホーム画面は、結果が「やめた」のまま閉じると置かない）
     */
    private fun track(config: WidgetConfig) {
        current = config.takeIf { it.hasSource }
        val result = if (current != null) RESULT_OK else RESULT_CANCELED
        setResult(result, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
    }

    /**
     * × と端末の戻る操作：今の設定をウィジェットに付けて閉じる。
     * 置いてあるウィジェットの設定し直しでは、ホームボタンと同じくホーム画面へ移り、見えなくなったら閉じる。
     * ホームに戻るジェスチャーと同じ動き（画面が縮んで、開いた元のウィジェットへ戻る）にそろえるため（2026-11-18）。
     * ウィジェットの長押しから開くと、設定画面はホーム画面アプリの中継の画面の上に重なって開き、そのまま閉じる（finish）と
     * 端末の動きが出ずにすぐ消える。窓を透明にして自前で消す形も作ったが、ホームに戻るジェスチャーの動きが崩れたのでやめた
     */
    private fun close() {
        apply()
        if (!reconfigure) {
            // 新しく置くとき：ホーム画面へ移ると、ホーム画面アプリが置く途中を取り消して置かれない。そのまま閉じて結果を返す。
            // アイコンの長押しから開いたとき：アプリの窓として開いているので、そのまま閉じても端末の動きが出る
            finish()
            return
        }
        finishOnStop = true
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** 置いてあるウィジェットの設定し直しか（閉じるときにホーム画面へ移るか） */
    private var reconfigure = false

    /** ホーム画面へ移ったあと、見えなくなったら閉じる */
    private var finishOnStop = false

    /** ほかの画面へ移ったとき（ホームへ戻ったなど）も付けておく */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) apply()
        if (finishOnStop) finish()
    }

    companion object {
        /**
         * 閉じるときにウィジェットへ付け直すか。設定が変わったとき。ロゴを出しているときは、同じ設定でも付け直して選び直す
         * （ロゴを押して設定を開き、原因を直してから何も変えずに閉じたときに、写真が出るように）
         */
        internal fun needsApply(config: WidgetConfig, applied: WidgetConfig?, showsLogo: Boolean): Boolean = config != applied || showsLogo
    }

    private fun apply() {
        val config = current ?: return
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        // 置く途中でホームに戻ると、ホーム画面がウィジェットを消してから onStop が来る。消えたウィジェットには付けない
        if (widgetId !in WidgetUpdater.widgetIds(this)) return
        val container = (application as LightTableApp).container
        if (!needsApply(config, applied, container.widgets.showsLogo(widgetId))) return
        applied = config
        // 選び直しの仕事は、設定を書き終えてから置く（閉じた直後にアプリが終了させられても、変えた設定で選び直す）
        container.widgets.putNow(widgetId, config)
        WidgetWork.schedule(this)
        // 閉じたあとでアプリが裏で凍結・終了されても途中で止まらないよう、WorkManager に置く
        WidgetWork.refreshNow(this, intArrayOf(widgetId))
    }
}

/**
 * 設定画面に出すもの。lists が null は読み込み中。
 * config は画面に出す形（今あるものだけ）、saved は保存する形（いま一覧にないものも残す。SPEC 4.5）
 */
data class WidgetConfigState(
    val config: WidgetConfig,
    val lists: Lists? = null,
    val saved: WidgetConfig = config,
) {
    /** ライブラリの 3 タブと同じ行（LibraryRows.kt） */
    data class Lists(val albums: List<AlbumRow>, val tags: List<TagRow>, val cameras: List<CameraRow>) {
        val isEmpty: Boolean get() = albums.isEmpty() && tags.isEmpty() && cameras.isEmpty()
    }
}

/**
 * いま一覧にあるアルバム・タグ・カメラ（unknownCamera は「不明なカメラ」の行があるか）と、消していないタグの id。
 * 一覧にないもの（登録を解除したアルバム、写真が 0 枚のタグ・機種）は画面に出さないが、保存には残す（2026-12-03 に利用者が決めた）。
 * 登録し直したり写真が入ったりすれば、ウィジェットに戻る
 */
internal data class WidgetSources(
    val albumIds: Set<Long>,
    val tagIds: Set<Long>,
    val cameraKeys: Set<String>,
    val unknownCamera: Boolean,
    val existingTagIds: Set<Long>,
)

/** 画面に出す形：今あるものだけ */
internal fun WidgetConfig.visibleIn(s: WidgetSources): WidgetConfig = copy(
    albumIds = albumIds.filter { it in s.albumIds },
    tagIds = tagIds.filter { it in s.tagIds },
    cameraKeys = cameraKeys.filter { it in s.cameraKeys },
    unknownCamera = unknownCamera && s.unknownCamera,
)

/** 保存する形：見えないものも残す。消したタグだけは外す（消したタグは戻らないので、残しても意味がない。保存を片づけるため。id は AUTOINCREMENT で使い回されない） */
internal fun WidgetConfig.toSave(s: WidgetSources): WidgetConfig = copy(tagIds = tagIds.filter { it in s.existingTagIds })

/** 「すべて解除」：画面に出ているものだけを外す */
internal fun WidgetConfig.clearedVisible(s: WidgetSources): WidgetConfig = copy(
    albumIds = albumIds.filterNot { it in s.albumIds },
    tagIds = tagIds.filterNot { it in s.tagIds },
    cameraKeys = cameraKeys.filterNot { it in s.cameraKeys },
    unknownCamera = unknownCamera && !s.unknownCamera,
)

class WidgetConfigViewModel(private val c: AppContainer, initial: WidgetConfig) : ViewModel() {
    private val config = MutableStateFlow(initial)

    private val lists = combine(c.albumRows(), c.tagRows(), c.cameraRows(), c.db.tags().observeAll()) { albums, tags, cameras, allTags ->
        WidgetConfigState.Lists(albums, tags, cameras) to WidgetSources(
            albumIds = albums.map { it.summary.id }.toSet(),
            tagIds = tags.map { it.summary.id }.toSet(),
            cameraKeys = cameras.mapNotNull { it.summary.cameraKey }.toSet(),
            unknownCamera = cameras.any { it.summary.cameraKey == null },
            existingTagIds = allTags.map { it.id }.toSet(),
        )
    }

    /** 画面のチェックを外す・すべて解除するときに使う、いま一覧にあるもの */
    private var sources: WidgetSources? = null

    /** 画面には、いまあるアルバム・タグ・カメラだけを出す。保存には、いま一覧にないものも残す */
    val state: StateFlow<WidgetConfigState> = combine(config, lists) { config, (lists, sources) ->
        this.sources = sources
        WidgetConfigState(config.visibleIn(sources), lists, saved = config.toSave(sources))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WidgetConfigState(initial))

    /** 見本に出す 1 枚。選ぶものを変えたときだけ引き直す（表示・モノクロ・シャッフルを変えても同じ写真のまま） */
    @OptIn(ExperimentalCoroutinesApi::class)
    val sample: StateFlow<PhotoEntity?> = state
        .map { WidgetConfig(it.config.albumIds, it.config.tagIds, it.config.cameraKeys, it.config.unknownCamera) }
        .distinctUntilChanged()
        .mapLatest { s ->
            if (!s.hasSource) null
            else c.db.photos().randomForWidget(s.albumIds, s.tagIds, s.cameraKeys, s.unknownCamera, 1).firstOrNull()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setSquare(on: Boolean) = config.update { it.copy(square = on) }

    fun setMonochrome(on: Boolean) = config.update { it.copy(monochrome = on) }

    fun setShuffle(shuffle: WidgetShuffle) = config.update { it.copy(shuffle = shuffle) }

    fun toggleAlbum(id: Long) = config.update { it.copy(albumIds = it.albumIds.toggled(id)) }

    fun toggleTag(id: Long) = config.update { it.copy(tagIds = it.tagIds.toggled(id)) }

    fun toggleCamera(key: String?) = config.update {
        if (key == null) it.copy(unknownCamera = !it.unknownCamera) else it.copy(cameraKeys = it.cameraKeys.toggled(key))
    }

    /** 画面に出ている選んだアルバム・タグ・カメラをまとめて外す（見えないものと、表示・モノクロ・シャッフルはそのまま） */
    fun clearSources() {
        val s = sources ?: return
        config.update { it.clearedVisible(s) }
    }

    private fun <T> List<T>.toggled(item: T): List<T> = if (item in this) this - item else this + item
}

/**
 * 設定は、見本とオプションの画面が主。見本（写真の部分）を押すと「写真を選ぶ」へ進み、決めると戻る。
 * 進むときは LtNavHost の画面遷移と同じ共有軸、戻るときは今の画面が少し右へずれながら薄く消える。
 * 画面を閉じる動きは描かない（× と端末の戻る操作は、ホーム画面へ移る。WidgetConfigActivity.close）
 */
@Composable
private fun WidgetConfigScreen(
    vm: WidgetConfigViewModel,
    addLabel: String?,
    onConfig: (WidgetConfig) -> Unit,
    onClose: () -> Unit,
    onOpenApp: () -> Unit,
    onAdd: (WidgetConfig) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val sample by vm.sample.collectAsStateWithLifecycle()
    var step by rememberSaveable { mutableIntStateOf(STEP_MAIN) }
    // 写真を選ぶ画面のタブと一覧の位置は、閉じてもう一度開いたときもそのまま
    val pager = rememberPagerState { 3 }
    val lists = listOf(rememberLazyListState(), rememberLazyListState(), rememberLazyListState())
    // 今の設定を知らせる（一覧を読み終えて、消えたアルバムなどを外したあとのもの）
    LaunchedEffect(state) { if (state.lists != null) onConfig(state.saved) }
    // 大画面の横長の窓では、「見本と設定」を左、「写真を選ぶ」を右に並べ、2 段の行き来をやめる（SPEC 4.10）
    val window = LtTheme.window
    val side = window.isLargeLandscape
    // 写真を選ぶ画面では、端末の戻る操作で主の画面へ戻る（選んだものはそのまま）。主の画面では × と同じく閉じる
    BackHandler { if (!side && step == STEP_PICK) step = STEP_MAIN else onClose() }

    if (side) {
        Row(Modifier.fillMaxSize().background(LtTheme.colors.background)) {
            // 見本と設定は止まったまま。流れるのは右の一覧だけ（アルバムやタグが多くても）
            Column(Modifier.weight(1f).fillMaxHeight().statusBarsPadding()) {
                MainStep(state, sample, vm, addLabel, onClose = onClose, onPick = null, onAdd = { onAdd(state.saved) })
            }
            VerticalDivider(thickness = LtTheme.dimens.hairline, color = LtTheme.colors.divider)
            // 幅は 560 まで。窓が狭いとき（折りたたみの横など）は、左の見本と設定に半分を残す
            Column(Modifier.width(minOf(LtTheme.dimens.widgetPickerLarge, window.width / 2)).fillMaxHeight().statusBarsPadding()) {
                PickStep(state, vm, pager, lists, onBack = null, onOpenApp = onOpenApp)
            }
        }
        return
    }

    AnimatedContent(
        step,
        Modifier.fillMaxSize().background(LtTheme.colors.background),
        transitionSpec = { stepTransition(forward = targetState > initialState) },
        label = "widgetConfigStep",
    ) { s ->
        // 大画面の縦長の窓では、中身を幅 560 の中央の列に置く（スマホは全幅のまま）
        Column(
            Modifier.fillMaxSize().background(LtTheme.colors.background).statusBarsPadding()
                .then(if (window.isLarge) Modifier.wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = window.actionBarMaxWidth).fillMaxWidth() else Modifier),
        ) {
            if (s == STEP_MAIN) {
                MainStep(state, sample, vm, addLabel, onClose = onClose, onPick = { step = STEP_PICK }, onAdd = { onAdd(state.saved) })
            } else {
                PickStep(state, vm, pager, lists, onBack = { step = STEP_MAIN }, onOpenApp = onOpenApp)
            }
        }
    }
}

/** 「選択解除」の文字の右端を、行の丸いチェックの右端にそろえる量（この画面だけの値） */
private val DESELECT_END = 8.dp

/** 選べるものがないときの「LightTable を開く」の上の空き（この画面だけの値） */
private val OPEN_APP_TOP = 24.dp

private const val STEP_MAIN = 0
private const val STEP_PICK = 1

/** 出る段が先に 90ms で消え、入る段は幅の 1/10 だけ横から入る（LtNavHost の axisIn・axisOut と同じ値）。戻る段は、少し右へずれながら薄く消える */
private fun AnimatedContentTransitionScope<Int>.stepTransition(forward: Boolean): ContentTransform {
    val fadeOutMs = 90
    return if (forward) {
        (fadeIn(tween(LtMotion.ENTER - fadeOutMs, delayMillis = fadeOutMs, easing = LtMotion.enterEasing)) +
            slideInHorizontally(tween(LtMotion.ENTER, easing = LtMotion.standardEasing)) { w -> w / STEP_SHIFT }) togetherWith
            (fadeOut(tween(fadeOutMs, easing = LtMotion.exitEasing)) +
                slideOutHorizontally(tween(LtMotion.ENTER, easing = LtMotion.standardEasing)) { w -> -w / STEP_SHIFT })
    } else {
        fadeIn(tween(LtMotion.EXIT, easing = LtMotion.standardEasing)) togetherWith
            (slideOutHorizontally(tween(LtMotion.EXIT, easing = LtMotion.standardEasing)) { w -> w / STEP_SHIFT } +
                fadeOut(tween(LtMotion.EXIT, easing = LtMotion.standardEasing)))
    }.using(SizeTransform(clip = false)).apply { if (!forward) targetContentZIndex = -1f }
}

/** ずらす量は幅の 1/10 */
private const val STEP_SHIFT = 10

/**
 * 「写真を選ぶ」：ライブラリと同じタブと行に、右端の丸いチェック。選ぶとすぐ設定に入る。
 * 下に選んだ数と「完了」（← と端末の戻る操作も同じく、主の画面へ戻る）。
 * [onBack] が null のときは主の画面と並べている（大画面の横長の窓）：← と「完了」は出さず、下は選んだ数だけ
 */
@Composable
private fun ColumnScope.PickStep(
    state: WidgetConfigState,
    vm: WidgetConfigViewModel,
    pager: PagerState,
    listStates: List<LazyListState>,
    onBack: (() -> Unit)?,
    onOpenApp: () -> Unit,
) {
    val config = state.config
    val lists = state.lists
    val scope = rememberCoroutineScope()
    CollapsingHeaderColumn(Modifier.weight(1f), collapsible = false, header = {
        LtSubHeader(stringResource(R.string.widget_pick_title), onBack = onBack) {
            // 並べているときは ← がないので、左の「ウィジェット」のヘッダーと高さ（題名の位置）をそろえる
            if (onBack == null) Spacer(Modifier.height(LtTheme.dimens.touchTarget))
            // 選んだものは 3 つのタブに分かれて見渡せないので、まとめて外せるようにする。文字の右端は行の丸いチェックの右端にそろえる
            if (config.hasSource) {
                LtAccentTextButton(stringResource(R.string.import_deselect_all), vm::clearSources, Modifier.padding(end = DESELECT_END))
            }
        }
        LtTabRow(
            tabs = listOf(
                stringResource(R.string.library_tab_albums),
                stringResource(R.string.library_tab_tags),
                stringResource(R.string.library_tab_cameras),
            ),
            selectedIndex = pager.currentPage,
            onSelect = { scope.launch { pager.animateScrollToPage(it, animationSpec = LtMotion.pageSettle) } },
            position = { pager.currentPage + pager.currentPageOffsetFraction },
        )
    }) {
        Box(Modifier.fillMaxSize()) {
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }, flingBehavior = ltPagerFling(pager), verticalAlignment = Alignment.Top) { page ->
                LazyColumn(Modifier.fillMaxSize(), listStates[page]) {
                    when {
                        lists == null -> Unit
                        // 選べるものが 1 つもないとき（フォルダをまだ登録していない）は、アプリを開くボタンだけを置く
                        lists.isEmpty -> item(key = "open") {
                            Box(Modifier.fillMaxWidth().padding(top = OPEN_APP_TOP), contentAlignment = Alignment.Center) {
                                LtTextAction(stringResource(R.string.widget_open_app), onOpenApp)
                            }
                        }
                        page == 0 -> albumItems(lists.albums, config, vm)
                        page == 1 -> tagItems(lists.tags, config, vm)
                        else -> cameraItems(lists.cameras, config, vm)
                    }
                }
            }
            // ライブラリと同じく、タブの下の線は一覧に重ね、流しても残す（いちばん上の行の区切り線と重なって 1 本に見える）
            HorizontalDivider(Modifier.align(Alignment.TopStart), thickness = LtTheme.dimens.hairline, color = LtTheme.colors.divider)
        }
    }
    val count = config.sourceCount
    val countText = pluralStringResource(R.plurals.widget_selected, count, formatCount(count))
    if (onBack != null) {
        // 1 つも選んでいないあいだは押せない（写真がないと、ウィジェットに出すものがない。2026-12-29 に利用者が決めた）
        PickDoneBar(countText, stringResource(R.string.widget_pick_done), onDone = onBack, enabled = count > 0)
    } else {
        // 高さは「完了」のある形と同じにそろえる（左の「ウィジェットを追加」のバーと下端の線がそろう）
        BottomActionBar {
            Box(Modifier.fillMaxWidth().heightIn(min = LtTheme.dimens.buttonLarge), contentAlignment = Alignment.CenterStart) {
                Text(
                    countText,
                    Modifier.padding(start = BottomActionBarDefaults.ListTextInset),
                    style = LtTheme.typography.emphasis,
                    color = LtTheme.colors.ink,
                )
            }
        }
    }
}

private fun LazyListScope.albumItems(rows: List<AlbumRow>, config: WidgetConfig, vm: WidgetConfigViewModel) {
    items(rows, key = { "album-${it.summary.id}" }) { r ->
        SourceRow(
            title = folderTitle(r.summary.title),
            count = r.summary.count,
            meta = folderLocation(r.summary.relativePath),
            thumbs = r.thumbs,
            metaIcon = R.drawable.ic_folder_meta,
            checked = r.summary.id in config.albumIds,
        ) { vm.toggleAlbum(r.summary.id) }
    }
}

private fun LazyListScope.tagItems(rows: List<TagRow>, config: WidgetConfig, vm: WidgetConfigViewModel) {
    items(rows, key = { "tag-${it.summary.id}" }) { r ->
        SourceRow(
            title = r.summary.name,
            count = r.summary.count,
            meta = r.albums.map { folderTitle(it) }.joinToString(" · "),
            thumbs = r.thumbs,
            metaIcon = R.drawable.ic_tag_meta,
            checked = r.summary.id in config.tagIds,
        ) { vm.toggleTag(r.summary.id) }
    }
}

private fun LazyListScope.cameraItems(rows: List<CameraRow>, config: WidgetConfig, vm: WidgetConfigViewModel) {
    items(rows, key = { "camera-${it.summary.cameraKey}" }) { r ->
        val key = r.summary.cameraKey
        SourceRow(
            title = key ?: stringResource(R.string.camera_unknown),
            count = r.summary.count,
            // ライブラリと同じく、2 行目は出さない
            meta = "",
            thumbs = r.thumbs,
            metaIcon = null,
            checked = if (key == null) config.unknownCamera else key in config.cameraKeys,
        ) { vm.toggleCamera(key) }
    }
}

/** 選ぶ行（フォルダを表示の画面と同じ部品）。行のどこを押しても選ぶ・外す */
@Composable
private fun SourceRow(
    title: String,
    count: Int,
    meta: String,
    thumbs: List<ThumbSource>,
    metaIcon: Int?,
    checked: Boolean,
    onToggle: () -> Unit,
) = CheckableThumbStripRow(title, photoCount(count), meta, thumbs, checked, onToggle, metaIcon = metaIcon)

/**
 * 主の画面：見本（押すと写真を選ぶ）、表示、シャッフル、モノクロ。下に、ウィジェットの写真はタップで切り替わることの案内。
 * 決めるボタンは置かない（× と端末の戻る操作で閉じると付く。2026-11-17 に利用者が決めた）。
 * アイコンの長押しから開いたときだけ、案内の下に「ウィジェットを追加」（写真を選んでいなければ押せない）
 */
@Composable
private fun ColumnScope.MainStep(
    state: WidgetConfigState,
    sample: PhotoEntity?,
    vm: WidgetConfigViewModel,
    addLabel: String?,
    onClose: () -> Unit,
    /** 見本を押して「写真を選ぶ」へ進む。並べているとき（大画面の横長の窓）は null で、見本は押せない */
    onPick: (() -> Unit)?,
    onAdd: () -> Unit,
) {
    val config = state.config
    CollapsingHeaderColumn(Modifier.weight(1f), collapsible = false, header = {
        LtSubHeader(
            stringResource(R.string.widget_config_title),
            onBack = onClose,
            navIcon = R.drawable.ic_close,
            navDescription = stringResource(R.string.import_close),
        )
    }) {
        // 並べているとき（見本は押せない）は、低い窓（折りたたみの横など）でも設定まで届くよう、見本も一緒に流す
        if (onPick != null) WidgetPreview(config, sample, onClick = onPick)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (onPick == null) WidgetPreview(config, sample, onClick = null)
            SettingsSectionTitle(stringResource(R.string.widget_display))
            SettingsSegment(
                null,
                listOf(stringResource(R.string.widget_square), stringResource(R.string.widget_aspect)),
                if (config.square) 0 else 1,
                onSelect = { vm.setSquare(it == 0) },
            )
            SettingsSectionTitle(stringResource(R.string.widget_shuffle))
            SettingsSegment(
                null,
                listOf(
                    stringResource(R.string.widget_shuffle_unlock),
                    stringResource(R.string.widget_shuffle_hourly),
                    stringResource(R.string.widget_shuffle_daily),
                ),
                config.shuffle.ordinal,
                onSelect = { vm.setShuffle(WidgetShuffle.entries[it]) },
            )
            // モノクロは、見出しのあるまとまりと同じだけ上を空けて、シャッフルの続きに見えないようにする（空けた所も押せる）
            SettingsSwitchRow(stringResource(R.string.widget_monochrome), config.monochrome, vm::setMonochrome, gapAbove = MONO_GAP)
        }
    }
    TapHint(if (addLabel == null) Modifier.navigationBarsPadding() else Modifier)
    if (addLabel != null) {
        BottomActionBar {
            LtPrimaryButton(
                addLabel,
                onClick = onAdd,
                Modifier.fillMaxWidth(),
                enabled = state.lists != null && config.hasSource,
                touchExtra = BottomActionBarDefaults.FullWidthButtonTouch,
            )
        }
    }
}

/** モノクロの行の上に足す空き。セグメントから文字までを、セグメントから次の見出しまでと同じ（約 37）にする */
private val MONO_GAP = 8.dp

/** 案内の上下の余白と、アイコンと文字の間（この画面だけの値） */
private val HINT_TOP = 12.dp
private val HINT_BOTTOM = 20.dp
private val HINT_GAP = 8.dp

/** 画面の下の案内：ホーム画面のウィジェットは、写真をタップすると次の写真に切り替わる */
@Composable
private fun TapHint(modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(start = LtTheme.dimens.listGutter, top = HINT_TOP, end = LtTheme.dimens.listGutter, bottom = HINT_BOTTOM),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HINT_GAP),
    ) {
        Icon(painterResource(R.drawable.ic_info), null, Modifier.size(LtTheme.dimens.iconSmall), tint = LtTheme.colors.inkMuted)
        Text(stringResource(R.string.widget_tap_hint), style = LtTheme.typography.body, color = LtTheme.colors.inkMuted)
    }
}

/**
 * ウィジェットの見本。面の色（surfaceVariant）の地の上に、ホーム画面と同じ形（白い台、角丸・余白は res/values/widget.xml の値）で出す。
 * 白い台は地との差が小さいので、区切り線の色で縁取る（2026-11-17 に利用者が決めた。前は壁紙の代わりの灰緑の地）。
 * 表示を変えると写真の形がなめらかに変わり、モノクロは色がなめらかに抜ける。
 * 見本の地のどこを押しても「写真を選ぶ」へ進む。台の右上の鉛筆の丸は、押すと写真を選べることの目印（押せる範囲は地と同じ）。
 * 押したときの影は写真の後ろ（地の層）に出し、写真は暗くしない（MASTER 4.1）。
 * まだ何も選んでいないときは、写真の場所に ＋ を 1 つ置き、鉛筆の丸は消す（＋ が目印になる）。
 * [onClick] が null（写真を選ぶ一覧を隣に並べている）のときは、押せず、鉛筆の丸も出さない
 */
@Composable
private fun WidgetPreview(config: WidgetConfig, sample: PhotoEntity?, onClick: (() -> Unit)?) {
    val colors = LtTheme.colors
    val radius = dimensionResource(R.dimen.widget_radius)
    val margin = dimensionResource(R.dimen.widget_margin)
    val empty = !config.hasSource
    // 正方形と、まだ写真がないときは枠（見本では 1:1）いっぱい、アスペクト比は写真の比率
    val aspect = animatedFloat(if (config.square || sample == null) 1f else sample.aspect, label = "widgetAspect")
    val saturation = animatedFloat(if (config.monochrome) 0f else 1f, label = "widgetMono")
    val plus = animatedFloat(if (empty) 1f else 0f, label = "widgetPlus")
    val source = sample?.thumbSource() ?: ThumbSource.Swatch(colors.surfaceVariant)
    val press = remember { MutableInteractionSource() }
    val badge = LtTheme.dimens.widgetEditBadge
    val badgeInset = LtTheme.dimens.widgetEditBadgeInset
    Box(
        Modifier
            .fillMaxWidth()
            .height(LtTheme.dimens.widgetPreviewHeight)
            .background(colors.surfaceVariant)
            .then(
                if (onClick == null) Modifier
                else Modifier.clickable(press, indication = null, role = Role.Button, onClickLabel = stringResource(R.string.widget_pick_title), onClick = onClick),
            ),
        contentAlignment = Alignment.Center,
    ) {
        PressLayer(press)
        Box(Modifier.size(LtTheme.dimens.widgetPreviewTile)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(radius))
                    .background(colors.background)
                    .border(LtTheme.dimens.hairline, colors.divider, RoundedCornerShape(radius))
                    .padding(margin),
                contentAlignment = Alignment.Center,
            ) {
                ThumbImage(
                    source,
                    Modifier
                        .aspectRatio(aspect, matchHeightConstraintsFirst = aspect < 1f)
                        .clip(RoundedCornerShape(radius - margin))
                        .saturation(saturation),
                )
                if (plus > 0f) {
                    Icon(
                        painterResource(R.drawable.ic_plus),
                        null,
                        Modifier.size(LtTheme.dimens.icon).graphicsLayer { alpha = plus },
                        tint = colors.inkMuted,
                    )
                }
            }
            // 写真を選ぶ一覧を隣に並べているときは、押す先が隣にあるので出さない
            if (plus < 1f && onClick != null) {
                // 鉛筆の丸：中心を台の右上の角から内へ 4 に置く（台の外へ半分ほど出る）
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = badge / 2 - badgeInset, y = -(badge / 2 - badgeInset))
                        .size(badge)
                        .graphicsLayer { alpha = 1f - plus }
                        .background(colors.ink, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_edit), null, Modifier.size(LtTheme.dimens.widgetEditBadgeIcon), tint = colors.background)
                }
            }
        }
    }
}


/** 彩度を変えて描く（1 はそのまま、0 は白黒）。ウィジェットの WidgetRenderer と同じ色の抜き方 */
private fun Modifier.saturation(value: Float): Modifier = if (value >= 1f) this else drawWithCache {
    val paint = Paint().apply { colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(value) }) }
    onDrawWithContent {
        drawIntoCanvas { canvas ->
            canvas.saveLayer(Rect(Offset.Zero, size), paint)
            drawContent()
            canvas.restore()
        }
    }
}
