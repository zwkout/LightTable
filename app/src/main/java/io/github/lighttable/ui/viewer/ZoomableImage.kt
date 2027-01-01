package io.github.lighttable.ui.viewer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil3.annotation.ExperimentalCoilApi
import coil3.compose.AsyncImage
import coil3.compose.preferEndFirstIntrinsicSize
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import coil3.request.ImageRequest
import coil3.size.Precision
import coil3.size.Size
import android.graphics.Rect
import io.github.lighttable.R
import io.github.lighttable.image.RegionSource
import io.github.lighttable.ui.components.PlaceholderColors
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import androidx.compose.foundation.background
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * 拡大できる写真（ビューアの 1 ページ）。
 * - 2 本指で拡大・縮小（指の間を中心に）。10 倍より大きく・等倍より小さくもつまめるが、越えるほど重くなり、離すとばねで限りへ戻る。
 *   越えたところから戻す向きは重くせず、指の動きのとおりに戻る
 *   つまんでいるあいだは位置を縛らず、指の間の点を動かさない（横長の写真の上の方を広げても、指の下へ寄っていく）。
 *   余白が見えたぶんは、離したときにばねで収まる位置へ戻す
 * - 拡大中は 1 本指で動かし、払うと惰性で流れる（写真の端が画面の端に来たところで止まる。余白は見せない）。等倍のときは 1 本指の横スワイプをページめくりに渡す
 * - ダブルタップで 2.5 倍と等倍を、なめらかに切り替える。タップで上下の表示を出し入れする
 * 拡大は見た目（graphicsLayer）でなく、写真の枠の大きさと位置そのものを変える。拡大したまま一覧へ戻るとき、
 * 共有要素の動きが今の拡大した位置から始まるように（graphicsLayer だと等倍の枠から始まり、写真が跳ぶ）。
 * 写真は長い辺 2560px までで読む（大きすぎるビットマップを作らない）。5 倍以上に拡大して止まったら、画面に見えている部分だけを
 * 元の解像度で読み、上に重ねる（RAW は埋め込みプレビューの解像度まで）。
 * placeholderKey に一覧のサムネイルの記憶キャッシュのキーを渡すと、原寸を読むまではそのサムネイルを出す（開いた直後に空にならない）。
 */
@OptIn(FlowPreview::class, ExperimentalCoilApi::class)
@Composable
fun ZoomableImage(
    model: Any,
    contentDescription: String?,
    onTap: () -> Unit,
    onZoomedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** 写真の縦横比（幅 / 高さ）。分かれば写真の枠をその形にする（共有要素の動きのため） */
    aspect: Float? = null,
    /** 写真そのもの（枠）に付ける Modifier。共有要素など */
    imageModifier: Modifier = Modifier,
    placeholderKey: String? = null,
    /** 記憶キャッシュのキー。同じ URI のファイルが置き換わったとき（編集のし直し）に、古い絵を出さないように版を含める */
    cacheKey: String? = null,
    /** 等倍から拡大し始めたとき（つまんでいる途中、ダブルタップ）。上下の表示を消すのに使う */
    onZoomStart: () -> Unit = {},
    /**
     * 上下のスワイプで閉じようとしている分（0〜1）。拡大中なら、その分だけ見た目を等倍へ近づける
     * （拡大の状態そのものは変えない。閉じずに戻れば、元の拡大に戻る）
     */
    collapse: () -> Float = { 0f },
    /** 原寸を読むのに時間がかかったとき、進捗バーを出すか（RAW だけ。JPG はサムネイルを出しているので要らない） */
    showLoading: Boolean = true,
    /**
     * 等倍の写真を収める範囲の空け（px）。横向きのビューアで右の列を出したときに、写真を列の左に収める。
     * インポートの全画面表示では、上の行と撮影情報の線から離す（拡大した写真は、空けの中まで広がる）。
     * 拡大しているあいだは、拡大し始めたときの空けのまま変えない（列を出し入れしても、拡大した写真の大きさと位置は動かない）。
     * 等倍・等倍の位置へ戻す動き（縮めすぎて離した、ダブルタップ）では、戻る動きといっしょに今の空けへ移る（1 本の動きで今の収まりへ）。
     * それ以外で等倍に戻ったら、そのときの空けへなめらかに移る
     */
    fitInsets: () -> FitInsets = { FitInsets.None },
    /**
     * 今のページか。今のページでなくなったら、拡大を等倍へ戻す（フィルムストリップで、拡大したまま隣の写真へ飛んだとき、
     * 戻ってきたら拡大したままにならないように。指でめくれるのは等倍のときだけなので、ほかでは等倍のまま）
     */
    active: Boolean = true,
    /**
     * タップの読み上げの操作の名前。渡すと、写真の読み上げの名前とタップの操作を 1 つにまとめる
     * （横向きのスマホでは右の列を出す手段が写真のタップだけなので、TalkBack でも出せるように。H-11）
     */
    tapLabel: String? = null,
    /** 読み込み中の四角と、読めなかったときの色（黒地に置くなら PlaceholderColors.onDark） */
    placeholder: PlaceholderColors = PlaceholderColors.onLight(),
) {
    val scope = rememberCoroutineScope()
    // 指の処理は写真（model）ごとに 1 回だけ組むので、呼び出しと空けは最新のものを読む（H-5）
    val onTapNow by rememberUpdatedState(onTap)
    val onZoomedChangeNow by rememberUpdatedState(onZoomedChange)
    val onZoomStartNow by rememberUpdatedState(onZoomStart)
    val fitInsetsNow by rememberUpdatedState(fitInsets)
    val scale = remember(model) { Animatable(1f) }
    val offset = remember(model) { Animatable(Offset.Zero, Offset.VectorConverter) }
    // 最後に onZoomedChange で知らせた値。絵（model）が替わると倍率は等倍から始め直すので、拡大を知らせていたら外れたことも知らせる
    // （拡大中に版を切り替えた・見ていた版をゴミ箱に移したとき、ビューアが拡大中のままめくりとドラッグを止めないように。H-2）
    val reported = remember { ZoomReport() }
    fun reportZoomed(z: Boolean) {
        reported.zoomed = z
        onZoomedChangeNow(z)
    }
    LaunchedEffect(model) {
        if (reported.zoomed) reportZoomed(false)
    }
    LaunchedEffect(active) {
        // 今のページでなくなったときの印は、ビューアが外す（ページが替わったとき）
        if (!active) reported.zoomed = false
        if (!active && (scale.value != 1f || offset.value != Offset.Zero)) {
            scale.snapTo(1f)
            offset.snapTo(Offset.Zero)
        }
    }
    var loadedAspect by remember(model) { mutableStateOf<Float?>(null) }
    // 読み込んだ絵の幅（px）と、拡大したときに重ねる高解像度の一部
    var loadedWidth by remember(model) { mutableFloatStateOf(0f) }
    var tile by remember(model) { mutableStateOf<HiResTile?>(null) }
    // 読めなかったときは、写真の枠を地の色にしてアイコンを 1 つ（MASTER 4.1、ThumbImage と同じ）
    var failed by remember(model) { mutableStateOf(false) }
    // 原寸を読んでいるあいだ（RAW を端末で読むときなど、時間がかかる）。すぐ読めたときは何も出さない
    var loading by remember(model) { mutableStateOf(true) }
    var slow by remember(model) { mutableStateOf(false) }
    LaunchedEffect(model, loading) {
        slow = false
        if (loading) {
            delay(LOADING_DELAY_MS)
            slow = true
        }
    }
    // 読み込み中で、代わりに出す絵（placeholderKey の絵）もないとき。写真の枠に読み込み中の四角を出す
    var blank by remember(model) { mutableStateOf(false) }
    // 読み込み中の四角を一度出したか。進捗バーをロゴの下に置き、読み終えて薄く消えるあいだもその位置のままにする
    var markShown by remember(model) { mutableStateOf(false) }
    val context = LocalContext.current
    val request = remember(model, placeholderKey, cacheKey) {
        ImageRequest.Builder(context).data(model).size(Size(MAX_SIDE, MAX_SIDE)).precision(Precision.INEXACT)
            // ふわっと出す動き（CrossfadePainter）の大きさを、読んだ絵の大きさにする。既定では代わりの絵と読んだ絵の
            // 縦横それぞれ大きいほうになり、比率の違う絵から替わると、読み終えた写真が切り抜かれて拡大されたままになる（2026-11-25）
            .preferEndFirstIntrinsicSize(true)
            .apply { if (placeholderKey != null) placeholderMemoryCacheKey(placeholderKey) }
            .apply { if (cacheKey != null) memoryCacheKey(cacheKey) }
            .build()
    }

    // 指が触れているか
    var touching by remember { mutableStateOf(false) }
    // 収める範囲の空けを固定するか：等倍でない（拡大中・縮めすぎて戻る途中）、等倍の位置からずれている、指が触れている。
    // つまんでいる途中で空けが変わると、写真の大きさの前提が変わって操作が打ち切られ、等倍より小さいまま止まるため
    val zoomedNow by remember(scale, offset) { derivedStateOf { abs(scale.value - 1f) > 0.001f || offset.value != Offset.Zero || touching } }
    // 拡大し始めたときの空け、と等倍に戻ったときにそこから今の空けへ移る割合（拡大中は 0）
    val held = remember { HeldInsets() }
    val blend = remember { Animatable(1f) }
    // 指を離して等倍へ戻る動きの進み（0〜1）。戻るあいだは、固定していた空けから今の空けへ、この割合で移す。
    // 倍率・位置と同じ動き方で進めるので、拡大中に列を出し入れしても、今の列の状態の収まりへ 1 本の動きで戻る
    // （戻りきってから空けを移すと、いったん古い収まりに止まってから動き直し、2 段に見える）
    val settle = remember { Animatable(0f, visibilityThreshold = 0.001f) }
    var settling by remember { mutableStateOf(false) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    // 戻る途中で止める（指で触れた、別の倍率へ動かす）。そのときの空けを固定し直すので、写真は動かない
    fun stopSettle() {
        if (!settling) return
        held.value = held.value.lerp(fitInsetsNow(), settle.value)
        settling = false
        settleJob?.cancel()
    }
    fun startSettle(spec: AnimationSpec<Float>) {
        stopSettle()
        settleJob = scope.launch {
            settle.snapTo(0f)
            settling = true
            settle.animateTo(1f, spec)
            held.value = fitInsetsNow()
            settling = false
        }
    }
    LaunchedEffect(zoomedNow) {
        when {
            zoomedNow -> blend.snapTo(0f)
            // 固定していたあいだに空けが変わっていなければ、そのまま（指で触れただけのとき）
            held.value == fitInsets() -> blend.snapTo(1f)
            else -> blend.animateTo(1f, tween(LtMotion.ENTER, easing = LtMotion.standardEasing))
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().clipToBounds()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val target = fitInsets()
        val ins = when {
            settling -> held.value.lerp(target, settle.value)
            zoomedNow -> held.value
            else -> held.value.lerp(target, blend.value)
        }
        SideEffect { if (!zoomedNow && blend.value >= 1f) held.value = target }
        // 等倍の写真の中心が、画面の中央からどれだけずれるか（左右・上下の空けが違うぶん）。位置（offset）はここからのずれ
        val base = Offset((ins.left - ins.right) / 2, (ins.top - ins.bottom) / 2)
        val center = Offset(w / 2, h / 2) + base
        // 等倍のときに写真が映る大きさ（上下や左右の余白を含めない）。比率が分からなければ読み込んだ絵から決める
        val fw0 = (w - ins.left - ins.right).coerceAtLeast(1f)
        val fh0 = (h - ins.top - ins.bottom).coerceAtLeast(1f)
        val a = aspect?.takeIf { it > 0f } ?: loadedAspect
        val (cw, ch) = a?.let { if (it > fw0 / fh0) fw0 to fw0 / it else fh0 * it to fh0 } ?: (fw0 to fh0)
        // 指の処理は、写真の寸法を毎回最新の値で読む。寸法を指の処理の鍵にすると、右の列を出し入れするあいだ（と等倍へ戻る
        // 収まりのあいだ）は毎コマ指の処理が組み直され、つまむ・ダブルタップの 2 回目・拡大中の払いが捨てられていた（H-5）
        val frame by rememberUpdatedState(FitFrame(w, h, cw, ch, base))
        fun rangeX(s: Float) = frame.rangeX(s)
        fun rangeY(s: Float) = frame.rangeY(s)
        fun clamp(o: Offset, s: Float) = frame.clamp(o, s)
        // 等倍・等倍の位置へ戻すときは、空けの移りも同じ動き方で一緒に進める（startSettle）。
        // onZoomedChange で列が出入りしても、今の空けは戻る途中で読み直すので、1 コマ遅れて変わっても行き先がずれない
        fun zoomTo(target: Float, targetOffset: Offset) {
            if (target > 1f && scale.value <= 1.01f) onZoomStartNow()
            reportZoomed(target > 1f)
            val spec = tween<Float>(LtMotion.ENTER, easing = LtMotion.standardEasing)
            if (target <= 1f && targetOffset == Offset.Zero) startSettle(spec) else stopSettle()
            scope.launch { scale.animateTo(target, spec) }
            scope.launch { offset.animateTo(targetOffset, tween(LtMotion.ENTER, easing = LtMotion.standardEasing)) }
        }
        // 限りを越えてつまんだあと（倍率か位置）、限りへ戻す。倍率と位置に同じばねを使うと、両方が同じ割合で進み、指の間だった点が動かない
        fun settleTo(target: Float, targetOffset: Offset) {
            reportZoomed(target > 1f)
            if (target <= 1f && targetOffset == Offset.Zero) {
                startSettle(spring(stiffness = LtMotion.ZOOM_BOUNCE_STIFFNESS, visibilityThreshold = 0.001f))
            }
            // 倍率は細かく止める（既定の 0.01 で止めると、終わりに写真の幅の 1% ほど跳ぶ）
            scope.launch { scale.animateTo(target, spring(stiffness = LtMotion.ZOOM_BOUNCE_STIFFNESS, visibilityThreshold = 0.001f)) }
            scope.launch { offset.animateTo(targetOffset, spring(stiffness = LtMotion.ZOOM_BOUNCE_STIFFNESS)) }
        }
        // 写真の枠は、元の比率で画面に収めた大きさにする（一覧のサムネイルから広がる動きの、行き先の形）。
        // 比率を渡されなければ（インポート）、読み込んだ絵の比率で決める
        val fitted = if (a != null && cw > 0f && ch > 0f) cw to ch else null
        // 5 倍以上で止まったら、見えている部分を元の解像度で読む。動いているあいだは読まない（止まってから少し待つ）
        if (fitted != null) LaunchedEffect(model, w, h, cw, ch, base) {
            var source: RegionSource? = null
            var opened = false
            try {
                // 本番の絵を読み終えたとき（loadedWidth が変わったとき）も、重ねるかを決め直す
                snapshotFlow { HiResQuery(scale.value, offset.value, scale.isRunning || offset.isRunning, loadedWidth) }
                    .debounce(HIRES_DELAY_MS)
                    .collectLatest { (s, o, moving, loaded) ->
                        if (s < HIRES_FROM) {
                            tile = null
                            return@collectLatest
                        }
                        if (moving) return@collectLatest
                        // 本番の絵を読み終えるまでは重ねない。読み終える前は比べる相手がなく、RAW の小さなプレビュー
                        // （M262 の DNG は 160×120）から読んだ粗い四角を重ね、読み終えたあとも残っていた（2026-11-23）
                        if (loaded <= 0f) return@collectLatest
                        if (!opened) {
                            opened = true
                            source = withContext(Dispatchers.IO) { RegionSource.open(context.contentResolver, model) }
                        }
                        val src = source ?: return@collectLatest
                        // 画面に見えている範囲を、写真の中の割合（0〜1）で
                        val iw = cw * s
                        val ih = ch * s
                        val left = center.x + o.x - iw / 2
                        val top = center.y + o.y - ih / 2
                        val rect = Rect(
                            floor((-left / iw).coerceIn(0f, 1f) * src.width).toInt(),
                            floor((-top / ih).coerceIn(0f, 1f) * src.height).toInt(),
                            ceil(((w - left) / iw).coerceIn(0f, 1f) * src.width).toInt(),
                            ceil(((h - top) / ih).coerceIn(0f, 1f) * src.height).toInt(),
                        )
                        if (rect.isEmpty) return@collectLatest
                        // 元の画素が画面の 1 画素より細かいぶんだけ縮めて読む（2 のべき乗）
                        var sample = 1
                        while (sample * 2 <= src.width / iw) sample *= 2
                        // 読み込み済みの絵より細かくならなければ、読まない（前に重ねたものも外す）
                        if (src.width / sample <= loaded * 1.1f) {
                            tile = null
                            return@collectLatest
                        }
                        val bitmap = withContext(Dispatchers.IO) { src.decode(rect, sample) } ?: return@collectLatest
                        tile = HiResTile(
                            bitmap.asImageBitmap(),
                            rect.left.toFloat() / src.width, rect.top.toFloat() / src.height,
                            rect.width().toFloat() / src.width, rect.height().toFloat() / src.height,
                        )
                    }
            } finally {
                source?.close()
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .then(
                    if (tapLabel != null) {
                        Modifier.semantics(mergeDescendants = true) {
                            onClick(label = tapLabel) {
                                onTapNow()
                                true
                            }
                        }
                    } else {
                        Modifier
                    },
                )
                .pointerInput(model) {
                    detectTapGestures(
                        onTap = { onTapNow() },
                        onDoubleTap = { p ->
                            if (scale.value > 1.01f) {
                                zoomTo(1f, Offset.Zero)
                            } else {
                                zoomTo(DOUBLE_TAP_SCALE, clamp((frame.center - p) * (DOUBLE_TAP_SCALE - 1f), DOUBLE_TAP_SCALE))
                            }
                        },
                    )
                }
                .pointerInput(model) {
                    val tracker = VelocityTracker()
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        // 等倍へ戻る途中に触れたら、空けをその場で固定する（指が触れているあいだは空けを変えない）
                        stopSettle()
                        touching = true
                        try {
                            tracker.resetTracking()
                            var s = scale.value
                            var o = offset.value
                            // 指の動きどおりの倍率（限りで弱める前）。見せる倍率 s は、これを rubber() で弱めたもの
                            var raw = unrubber(s)
                            var lastC = Offset.Zero
                            var moved = false
                            // 払う速さは、指の移動ぶん（pan）を足し合わせた位置から測る。
                            // 指 1 本の位置で測ると、つまんだ指の片方を離したときに追う指が入れ替わり、位置が跳んで写真が弾け飛ぶ
                            var panned = Offset.Zero
                            var lastFingers = 0
                            var handedOff = false
                            // この回で 2 本指でつまんだか。つまんだ回は、離すまで位置を縛らない。
                            // 縛ると、写真が画面より小さい向き（横長の写真の縦）は中央に留められ、指の下でなく中央へ向かって拡大される
                            var pinched = false
                            // 等倍から始めた回か。拡大し始めたら一度だけ知らせる
                            var fromFit = s <= 1.01f
                            // 拡大中の 1 本指は、少し動かして向きが決まってから受ける。縦に動かし、写真がその向きへもう動かせない
                            // （縦に余白がない、または少しの拡大で端に来ている）ときは受けずに、上下のスワイプで閉じる操作へ渡す
                            val slop = viewConfiguration.touchSlop
                            var travel = Offset.Zero
                            var decided = false
                            // 向きが決まるまでの指の動き（写真へ移しそびれた分。決まった最初の回に足す）
                            var carry = Offset.Zero
                            do {
                                val event = awaitPointerEvent()
                                val fingers = event.changes.count { it.pressed }
                                if (!decided && !pinched && fingers == 1 && s > 1f && scale.value > 1.01f) {
                                    val move = event.changes.firstOrNull { it.pressed }?.positionChange() ?: Offset.Zero
                                    travel += move
                                    if (travel.getDistance() < slop) continue
                                    decided = true
                                    val (top, bottom) = rangeY(scale.value)
                                    val o0 = offset.value
                                    val vertical = abs(travel.y) > abs(travel.x)
                                    val stuck = bottom - top < 1f || (
                                        scale.value <= SLIGHT_ZOOM &&
                                            ((travel.y > 0f && o0.y >= bottom - 0.5f) || (travel.y < 0f && o0.y <= top + 0.5f))
                                        )
                                    if (vertical && stuck) {
                                        // 閉じる操作へ渡す（この回の指の動きは受けない）
                                        handedOff = true
                                        break
                                    }
                                    carry = travel - move
                                } else if (fingers >= 2) {
                                    decided = true
                                }
                                if (fingers != lastFingers && fingers > 0) {
                                    // 指の本数が変わったら測り直す（つまんだあと 1 本で払ったときだけ流れる）
                                    tracker.resetTracking()
                                    lastFingers = fingers
                                }
                                // 指の間の点。指を離した回（押している指がない）は決まらない（Unspecified）。
                                // そのまま計算に使うと位置が NaN になり、写真が消えて、次の動きで落ちる
                                val centroid = event.calculateCentroid()
                                if ((fingers >= 2 || s > 1f) && centroid.isSpecified) {
                                    if (!moved) {
                                        // 動いている途中（惰性・ダブルタップ）なら止めて、今の位置から指に付ける
                                        // 惰性で付けた動かせる範囲も外す（残ると、今より大きく拡大したときに位置がその範囲で止まり、
                                        // 写真が指の間から横へずれていく）
                                        scope.launch { scale.stop(); offset.stop(); offset.updateBounds(null, null) }
                                        s = scale.value
                                        o = offset.value
                                        raw = unrubber(s)
                                        moved = true
                                    }
                                    if (fingers >= 2) pinched = true
                                    val z = event.calculateZoom()
                                    // 限りの外から内へ戻す向きは、指の動きをそのまま写真に移す。越えた分（raw）を巻き戻してからでないと
                                    // 動かないと、10 倍を越えて広げたあとに縮めても、指をかなり閉じるまで写真が止まって見える
                                    val back = (s > MAX_SCALE && z < 1f) || (s < 1f && z > 1f)
                                    val next = if (back) s * z else rubber(raw * z)
                                    raw = if (back) unrubber(next) else raw * z
                                    // 指の間の点が動かないように拡大し、指の移動ぶん動かす
                                    val c = centroid - frame.center
                                    lastC = c
                                    val k = next / s
                                    val pan = event.calculatePan() + carry
                                    carry = Offset.Zero
                                    o = o * k + c * (1f - k) + pan
                                    s = next
                                    if (fromFit && s > ZOOM_START) {
                                        fromFit = false
                                        onZoomStartNow()
                                    }
                                    if (s >= 1f && !pinched) o = clamp(o, s)
                                    val ss = s
                                    val oo = o
                                    scope.launch {
                                        scale.snapTo(ss)
                                        offset.snapTo(oo)
                                    }
                                    panned += pan
                                    event.changes.firstOrNull()?.let { tracker.addPosition(it.uptimeMillis, panned) }
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                            if (handedOff || !moved) return@awaitEachGesture
                            when {
                                s < 1f -> settleTo(1f, Offset.Zero)
                                s > MAX_SCALE -> {
                                    // 最後に指の間だった点を中心に、限りまで縮める
                                    val k = MAX_SCALE / s
                                    settleTo(MAX_SCALE, clamp(o * k + lastC * (1f - k), MAX_SCALE))
                                }
                                // つまんで余白が見えていたら、倍率はそのまま、収まる位置へばねで戻す
                                s >= 1f && clamp(o, s) != o -> settleTo(s, clamp(o, s))
                                s > 1f -> {
                                    reportZoomed(true)
                                    val v = tracker.calculateVelocity()
                                    val (left, right) = rangeX(s)
                                    val (top, bottom) = rangeY(s)
                                    scope.launch {
                                        offset.updateBounds(Offset(left, top), Offset(right, bottom))
                                        // 次の指で止められても（中断）、範囲は必ず外す
                                        try {
                                            offset.animateDecay(Offset(v.x, v.y), exponentialDecay())
                        } finally {
                                        offset.updateBounds(null, null)
                                    }
                                }
                            }
                            else -> reportZoomed(false)
                        }
                        } finally {
                            touching = false
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            val density = LocalDensity.current
            val logo = painterResource(R.drawable.ic_logo)
            val blankColor = placeholder.ground
            val markColor = placeholder.mark
            val loadingMark = LtTheme.dimens.loadingMark
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                // 枠の比率（索引の画素数から）と読んだ絵の比率は、少しずれることがある（DNG は索引がセンサーの全体、
                // 絵は切り抜いた範囲で 0.5% ほど違う）。そのまま収めると、写真の端に 1px ほどの白い線が出るので、
                // ずれが小さいときは枠いっぱいに描く（はみ出すのは数 px）。比率がまだ分からないとき（枠が収める範囲いっぱい）は、
                // 切り抜かずに収める（切り抜くと、代わりに出すサムネイルが画面の形に切られる）
                contentScale = when {
                    a == null -> ContentScale.Fit
                    loadedAspect.let { la -> la == null || abs(la / a - 1f) < ASPECT_TOLERANCE } -> ContentScale.Crop
                    else -> ContentScale.Fit
                },
                onLoading = { st -> blank = st.painter == null; if (blank) markShown = true },
                onError = { failed = true; loading = false; blank = false },
                onSuccess = { st ->
                    failed = false
                    loading = false
                    // 読んだ絵はふわっと出てくる（ImageLoader の crossfade）。出きるまでは四角を下に残す（先に消すと 1 コマ白くなる）
                    if (blank) scope.launch { delay(LtMotion.STANDARD.toLong()); blank = false }
                    val size = st.painter.intrinsicSize
                    if (size.isSpecified && size.width > 0f && size.height > 0f) {
                        loadedAspect = size.width / size.height
                        loadedWidth = size.width
                    }
                },
                modifier = (fitted?.let { (fw, fh) -> with(density) { Modifier.size(fw.toDp(), fh.toDp()) } } ?: with(density) { Modifier.size(fw0.toDp(), fh0.toDp()) })
                    // 等倍の枠の中で、写真を倍率ぶん大きく測り、中央から位置ぶんずらして置く（測り直しと置き直しだけで、作り直しはしない）
                    .layout { measurable, constraints ->
                        val bw = constraints.maxWidth
                        val bh = constraints.maxHeight
                        // 閉じようとしている分だけ、倍率と位置を等倍へ近づける（倍率は比で、位置はその倍率に合わせて）
                        val f = collapse()
                        val s0 = scale.value
                        val k = if (f > 0f && s0 > 1f) s0.pow(1f - f) else s0
                        val shift = if (f > 0f && s0 > 1f) (k - 1f) / (s0 - 1f) else 1f
                        val placeable = measurable.measure(
                            Constraints.fixed((bw * k).roundToInt().coerceAtLeast(1), (bh * k).roundToInt().coerceAtLeast(1)),
                        )
                        layout(bw, bh) {
                            val o = offset.value * shift
                            placeable.place((bw - placeable.width) / 2 + (base.x + o.x).roundToInt(), (bh - placeable.height) / 2 + (base.y + o.y).roundToInt())
                        }
                    }
                    .drawWithContent {
                        // 写真の形の四角（surfaceVariant）の中央に、灰色のロゴ（MASTER 4.1）。比率が分からず枠が画面いっぱいのときは出さない
                        if (blank && fitted != null) {
                            drawRect(blankColor)
                            val m = loadingMark.toPx()
                            translate((size.width - m) / 2, (size.height - m) / 2) {
                                with(logo) { draw(androidx.compose.ui.geometry.Size(m, m), colorFilter = ColorFilter.tint(markColor)) }
                            }
                        }
                        drawContent()
                        tile?.let { t ->
                            drawImage(
                                t.bitmap,
                                dstOffset = IntOffset((t.x * size.width).roundToInt(), (t.y * size.height).roundToInt()),
                                dstSize = IntSize((t.w * size.width).roundToInt(), (t.h * size.height).roundToInt()),
                            )
                        }
                    }
                    .then(if (failed) Modifier.background(placeholder.ground) else Modifier)
                    .then(imageModifier),
            )
            // 読むのに時間がかかっているあいだは、中央に細い進捗バー（MASTER 4.1）
            AnimatedVisibility(showLoading && slow && loading && !failed, enter = fadeIn(tween(LtMotion.STANDARD)), exit = fadeOut(tween(LtMotion.EXIT))) {
                LinearProgressIndicator(
                    // 読み込み中の四角を出しているときは、ロゴに重ならないよう、その下に置く
                    Modifier.offset(y = if (markShown && fitted != null) loadingMark / 2 + LOADING_BAR_BELOW_MARK else 0.dp).size(width = LtTheme.dimens.loadingBarWidth, height = LtTheme.dimens.progressBar),
                    color = LtTheme.colors.accent,
                    trackColor = placeholder.ground,
                )
            }
            if (failed) {
                Icon(
                    painterResource(R.drawable.ic_image_off),
                    stringResource(R.string.cd_unreadable),
                    Modifier.size(LtTheme.dimens.icon),
                    tint = placeholder.icon,
                )
            }
        }
    }
}

private const val MAX_SIDE = 2560

/** 等倍の写真を収める範囲の空け（px） */
data class FitInsets(val left: Float, val right: Float, val top: Float = 0f, val bottom: Float = 0f) {
    fun lerp(to: FitInsets, t: Float) =
        FitInsets(left + (to.left - left) * t, right + (to.right - right) * t, top + (to.top - top) * t, bottom + (to.bottom - bottom) * t)

    companion object {
        val None = FitInsets(0f, 0f)
    }
}

/**
 * 等倍の写真の収まり：画面（w×h）、等倍で映る大きさ（cw×ch）、等倍の中心の画面の中央からのずれ（base）。すべて px
 */
internal class FitFrame(val w: Float, val h: Float, val cw: Float, val ch: Float, val base: Offset) {
    val center get() = Offset(w / 2, h / 2) + base

    fun rangeX(s: Float) = range(cw, w, base.x, s)

    fun rangeY(s: Float) = range(ch, h, base.y, s)

    /**
     * 動かせる範囲（最小, 最大）は、写真の端が画面の端に来るまで。写真が画面より小さい向きは 1 か所に留める（余白へずらさない）。
     * 等倍の中心が画面の中央からずれているときは、写真が画面に届くまで、拡大するにつれて等倍の位置から画面の中央へ移す
     */
    private fun range(photo: Float, view: Float, base: Float, s: Float): Pair<Float, Float> {
        val size = photo * s
        if (size >= view) return ((view - size) / 2 - base) to ((size - view) / 2 - base)
        val t = if (view > photo) ((view - size) / (view - photo)).coerceIn(0f, 1f) else 1f
        // 0 を足すのは、-0 を 0 にするため（Offset.Zero と比べるので）
        val at = -base * (1f - t) + 0f
        return at to at
    }

    fun clamp(o: Offset, s: Float): Offset {
        val (left, right) = rangeX(s)
        val (top, bottom) = rangeY(s)
        return Offset(o.x.coerceIn(left, right), o.y.coerceIn(top, bottom))
    }
}

/** 最後に知らせた拡大の印（知らせるたびに描き直す必要はないので、状態にしない） */
private class ZoomReport {
    var zoomed = false
}

/** 拡大し始めたときの空け（拡大中は変えない） */
private class HeldInsets {
    var value = FitInsets.None
}

/** 枠と絵の比率のずれがこれより小さければ、絵を枠いっぱいに描く */
private const val ASPECT_TOLERANCE = 0.03f

/** 読み込み中の四角を出しているとき、進捗バーをロゴの中心から下へずらす量（ロゴに重ならないように） */
private val LOADING_BAR_BELOW_MARK = 16.dp

/** 読み始めてから、進捗バーを出すまで（ms）。すぐ読める写真では出さない */
private const val LOADING_DELAY_MS = 300L

/** この倍率以上で止まったら、見えている部分を元の解像度で読む */
private const val HIRES_FROM = 5f

/** 止まってから読み始めるまで（ms）。動かし続けているあいだに何度も読まない */
private const val HIRES_DELAY_MS = 150L

/** 細かい部分を重ねるかを決める材料（倍率・位置・動いているか・読み込み済みの絵の幅） */
private data class HiResQuery(val scale: Float, val offset: Offset, val moving: Boolean, val loadedWidth: Float)

/** 高解像度で読んだ写真の一部。位置と大きさは、写真全体に対する割合（0〜1） */
private class HiResTile(val bitmap: ImageBitmap, val x: Float, val y: Float, val w: Float, val h: Float)
private const val MAX_SCALE = 10f
private const val DOUBLE_TAP_SCALE = 2.5f

/** この倍率までの拡大なら、写真の端に来ているときの上下のスワイプで閉じられる（少しだけ拡大したまま閉じられるように） */
private const val SLIGHT_ZOOM = 2f

/** つまんで、この倍率を越えたら拡大し始めたとみなす（指の揺れで上下の表示が消えないように） */
private const val ZOOM_START = 1.05f

/** 限りを越えてつまんだとき、指の動きのどれだけを写真に移すか（越えはじめ。越えるほどさらに重くなる） */
private const val RESIST = 0.5f

/** 限りを越えて見せられる幅（倍率の比の対数）。上は 10 倍の 1.3 倍まで、下は等倍の 0.7 倍まで */
private val OVER_REACH = ln(1.3f)
private val UNDER_REACH = ln(1f / 0.7f)

/** 越えた分 x（倍率の比の対数）を弱める。はじめは RESIST 倍で、reach に近づくほど動かなくなる */
private fun soften(x: Float, reach: Float) = reach * (1f - exp(-RESIST * x / reach))
private fun unsoften(y: Float, reach: Float) = -reach / RESIST * ln(1f - (y / reach).coerceAtMost(0.999f))

/** 指の動きどおりの倍率から、見せる倍率へ（1〜10 倍はそのまま、外は弱める） */
internal fun rubber(raw: Float): Float = when {
    raw > MAX_SCALE -> MAX_SCALE * exp(soften(ln(raw / MAX_SCALE), OVER_REACH))
    raw < 1f -> exp(-soften(-ln(raw), UNDER_REACH))
    else -> raw
}

/** rubber() の逆。動いている途中でつまみ直したときに、今の見た目から続ける */
internal fun unrubber(shown: Float): Float = when {
    shown > MAX_SCALE -> MAX_SCALE * exp(unsoften(ln(shown / MAX_SCALE), OVER_REACH))
    shown < 1f -> exp(-unsoften(-ln(shown), UNDER_REACH))
    else -> shown
}
