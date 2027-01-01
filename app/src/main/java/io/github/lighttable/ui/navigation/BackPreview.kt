package io.github.lighttable.ui.navigation

import android.view.RoundedCorner
import android.view.View
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.util.lerp
import androidx.navigation.NavBackStackEntry
import androidx.navigationevent.NavigationEvent
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.exp

/**
 * 戻るときの今の画面の動き（SPEC 4.8。新しい X の画面録画を測った値に合わせた。2026-12-28 に利用者が決めた。J-16 の「Android 標準にそろえる」から変える）。
 * - 引いているあいだ：今の画面は不透明のカードになる。引き始めにすばやく 90% まで縮み（中心は指を置いた高さ）、角が丸くなり、
 *   指の動いた分の半分だけ上下左右に付いて動く。後ろの前の画面は動かさず、はじめからそのまま見え、暗くなる
 * - 離して戻りが決まったあと：その大きさと高さのまま薄くせず、どちらの端から引いても右の外へ飛んでいく。暗さも一緒に消える
 * - 取り消し：今の位置から全画面へ戻る
 * - 画面上の ← と戻るキー：全画面から、縮みながら右へ飛んでいく
 *
 * どの画面が退くかは、NavHost の遷移ではなくバックスタックの変化で決める（[BackGesture.onTop]）。画面を開く動きの途中で戻ると、
 * 遷移の「今の画面」はまだ前の画面で、退く画面を取り違える（動きが出ない、前の画面が飛んで真っ白になる。2026-12-28 に直した）。
 *
 * カードと後ろの画面は、どちらも絵（GraphicsLayer）に写し、NavHost の上に重ねて描く。NavHost は離したあとすぐ退く画面を片付け、
 * 取り消したときは前の画面を先に片付け、開く動きの途中なら 2 つの画面を薄くしたりずらしたりしているため。
 * 重ねは描くだけで、触るのは下の画面。ビューアと編集はこれを使わない（それぞれの動きがある）
 */

/**
 * カードの 1 コマ。[scale] は大きさの率、[pivotY] は縮む中心の高さ（px。null は画面の中央。横はいつも中央）、[x]・[y] はずらす量（px）、
 * [corner] は角丸の割合（0〜1。画面の角の半径に掛ける）、[scrim] は後ろの暗さの割合（0〜1。backScrim に掛ける）
 */
internal data class BackFrame(val scale: Float, val x: Float, val y: Float, val corner: Float, val scrim: Float, val pivotY: Float? = null) {
    companion object {
        /** 全画面 */
        val Full = BackFrame(1f, 0f, 0f, 0f, 0f)
    }
}

/** 動きの計算に使う長さ（px）。[width] は画面の幅、[shrink] は縮みの進み方を決める指の距離、[edgeGap] は寄る側の端に残す余白 */
internal data class BackMetrics(val width: Float, val shrink: Float, val edgeGap: Float)

/**
 * 引いているあいだの 1 コマ。[start] は引き始め、[now] は今の指。縮みは戻るジェスチャーの進み具合ではなく、端から内側へ引いた距離で決める。
 * 引く向きへは、指に付く分のほかに、縮んだぶんの寄り（端に [BackMetrics.edgeGap] を残す）が加わる
 */
internal fun dragFrame(start: NavigationEvent, now: NavigationEvent, m: BackMetrics): BackFrame {
    // 右の端から引くと左へ、左の端から引くと右へ。← と戻るキーは指がないので動かない
    val inward = when (start.swipeEdge) {
        NavigationEvent.EDGE_RIGHT -> -1f
        NavigationEvent.EDGE_LEFT -> 1f
        else -> return BackFrame.Full
    }
    val dx = now.touchX - start.touchX
    val e = 1f - exp(-(dx * inward).coerceAtLeast(0f) / m.shrink)
    val shown = (e / LtMotion.BACK_CARD_AT).coerceAtMost(1f)
    val lean = (m.width * (1f - LtMotion.BACK_MIN_SCALE) / 2f - m.edgeGap).coerceAtLeast(0f)
    return BackFrame(
        scale = lerp(1f, LtMotion.BACK_MIN_SCALE, e),
        x = dx * LtMotion.BACK_FOLLOW + inward * lean * e,
        y = (now.touchY - start.touchY) * LtMotion.BACK_FOLLOW,
        corner = shown,
        scrim = shown,
        pivotY = start.touchY,
    )
}

/**
 * 離して戻りが決まったあとの 1 コマ。[from] は離したときのカード、[t] は時間の割合（0〜1）、[width] は画面の幅。
 * 出だしが速く、あとで緩む。大きさ・高さ・角丸は離したときのまま、横だけ右へ進み、終わりには画面の外に出る。暗さは、その割合で 0 になる。
 * 全画面のままのとき（← と戻るキー）は、縮みながら飛ぶ
 */
internal fun flyFrame(from: BackFrame, t: Float, width: Float): BackFrame {
    val e = LtMotion.backFlyEasing.transform(t.coerceIn(0f, 1f))
    val whole = from.scale >= 1f
    return from.copy(
        scale = if (whole) lerp(1f, LtMotion.BACK_MIN_SCALE, e) else from.scale,
        x = lerp(from.x, width, e),
        corner = if (whole) e else from.corner,
        scrim = (if (whole) 1f else from.scrim) * (1f - e),
    )
}

/** 取り消したあとの 1 コマ。離したときのカード [from] から全画面へ */
internal fun settleFrame(from: BackFrame, t: Float): BackFrame {
    val e = LtMotion.strongDecelerate.transform(t.coerceIn(0f, 1f))
    return from.copy(scale = lerp(from.scale, 1f, e), x = lerp(from.x, 0f, e), y = lerp(from.y, 0f, e), corner = lerp(from.corner, 0f, e), scrim = lerp(from.scrim, 0f, e))
}

/** 退く画面の段階：指に付いている、全画面へ戻っている（取り消し）、右へ飛んでいる、飛び終わった（NavHost が片付けるまで残る） */
internal enum class BackPhase { Drag, Settle, Fly, Gone }

/** 戻ることで退いている画面 1 つ */
@Stable
internal class BackCard(val id: String) {
    var phase by mutableStateOf(BackPhase.Drag)

    /** 離したときの 1 コマ */
    var from = BackFrame.Full

    /** 離してからの時間の割合（0〜1） */
    var time by mutableFloatStateOf(0f)

    /** 絵を写し終えたので、元の画面を触れなくしてよい（下の画面が触れるように） */
    var detached by mutableStateOf(false)
}

/**
 * 戻るときの動きに要るもの。LtNavHost が 1 つ持ち、いちばん上の画面が替わったことを [onTop]、戻るジェスチャーの指の位置を
 * [onMove]・[onRelease] で知らせる
 */
@Stable
internal class BackGesture(private val scope: CoroutineScope? = null, private val graphics: GraphicsContext? = null) {
    /** 戻ることで退いている画面。続けて 2 回戻ったときに、先の画面の動きが巻き戻らないように、1 つではなく集まりで持つ */
    private val cards = mutableStateMapOf<String, BackCard>()
    private val layers = mutableMapOf<String, GraphicsLayer>()

    /** 絵に写し終えた画面。重ねは、写し終えたものだけを描く */
    private val recorded = mutableStateMapOf<String, Boolean>()

    /** 組み立てられている画面と、そのうち出入りの動きが終わって落ち着いた画面 */
    private val shown = mutableSetOf<String>()
    private val idle = mutableSetOf<String>()

    /** 積まれている画面の id（下から）。いちばん上が替わったとき、戻ったのか進んだのかを見分ける */
    private var stack = listOf<String>()

    private var start by mutableStateOf<NavigationEvent?>(null)
    private var latest by mutableStateOf<NavigationEvent?>(null)

    /** いま引いている画面。引き始めにいちばん上だった画面で、いちばん上が替わったら外す */
    private var pulled: String? = null

    /** カードの後ろに見せる画面。NavHost の中では薄くなったり片付けられたりしているので、絵で出す */
    private var under by mutableStateOf<String?>(null)

    /** 端末の画面の角の半径（px）。まだ読んでいなければ null（描くときに 1 回だけ読む） */
    var screenCorner: Float? = null

    var metrics = BackMetrics(1f, 1f, 0f)

    /**
     * いちばん上の画面が [id] になった。[previous] はそのすぐ下の画面。もう積まれていた画面なら戻った（上にあった画面を飛ばす）、
     * 初めての画面なら進んだ
     */
    fun onTop(id: String, previous: String?) {
        pulled = null
        val at = stack.indexOf(id)
        val popped = if (at >= 0) stack.drop(at + 1) else emptyList()
        val below = when {
            at >= 0 -> stack.take(at)
            previous == null -> emptyList()
            else -> stack.take(stack.indexOf(previous) + 1)
        }
        // 履歴から戻ったあとなど、下の画面をまだ知らないこともある
        stack = (if (previous != null && previous !in below) listOf(previous) else below) + id
        if (at < 0) {
            // 進んだ：後ろの絵が、開いた画面を隠さないように外す。引いていた・戻っていた画面も、もうカードにしない（J-16）
            under = null
            cards.values.filter { it.phase == BackPhase.Drag || it.phase == BackPhase.Settle }.forEach { cards.remove(it.id) }
            trim()
            return
        }
        val leaving = popped.filter { it in shown }
        // すぐ続けて戻ると、間の画面はまだ組み立てられていない。その画面は飛ばさず、飛んでいるカードの後ろを行き先に替える
        if (leaving.isEmpty() && cards.isEmpty()) return
        under = id
        leaving.forEach { fly(cards.getOrPut(it) { BackCard(it) }) }
    }

    fun card(id: String): BackCard? = cards[id]

    /** 指が動いた（引き始めを含む） */
    fun onMove(event: NavigationEvent) {
        if (start == null) {
            start = event
            // 前の画面が組み立てられたら、すぐ絵に写せるように。ビューアと編集を閉じるときは写さない（閉じる動きを隠さないように）
            pulled = stack.lastOrNull()
            if (pulled in shown) under = stack.getOrNull(stack.size - 2)
            // 取り消して戻りきる前に引き直した
            cards.values.filter { it.phase == BackPhase.Settle }.forEach { it.phase = BackPhase.Drag }
        }
        latest = event
    }

    /** 指を離した。戻りが決まった画面は [onTop] がもう飛ばしているので、まだ指に付いている画面は取り消し */
    fun onRelease() {
        if (start == null) return
        val frame = drag()
        pulled = null
        start = null
        latest = null
        cards.values.filter { it.phase == BackPhase.Drag }.forEach { settle(it, frame) }
        trim()
    }

    /**
     * 画面 [id] が、引いているあいだに退き始めた（NavHost が戻るジェスチャーを受けた）。引いている画面だけをカードにする
     * （開く動きの途中では、後ろの画面からも、いちばん上が替わったあとにも届く。ビューアを開いてすぐ戻ると、一覧がカードになって写真が抜けた）。
     * 選択の解除など、画面の中で受ける戻るでは、退き始めないので呼ばれない
     */
    fun onLeaving(id: String) {
        if (id != pulled || id in cards) return
        under = stack.getOrNull(stack.size - 2)
        cards[id] = BackCard(id)
    }

    /** いま指で引いているか */
    val dragging: Boolean get() = start != null

    /** いまの指の位置でのカード */
    private fun drag(): BackFrame {
        return dragFrame(start ?: return BackFrame.Full, latest ?: return BackFrame.Full, metrics)
    }

    private fun fly(card: BackCard) {
        if (card.phase == BackPhase.Fly || card.phase == BackPhase.Gone) return
        // 引いていた画面なら、絵はもう写してある。そうでなければ、写し終えたとき（onRecorded）に外す
        val ready = card.id in recorded
        card.from = if (card.phase == BackPhase.Settle) settleFrame(card.from, card.time) else drag()
        card.time = 0f
        card.phase = BackPhase.Fly
        card.detached = ready
        scope?.launch {
            // 戻るキーなどでは、後ろの画面はこれから組み立てられる。写し終わるまで、今の画面を止めて待つ（待たないと、一瞬真っ白になる）
            var waited = 0
            while (!ready(card) && waited++ < MAX_WAIT_FRAMES) withFrameNanos { }
            runFrames(LtMotion.BACK_FLY) { t -> card.time = t }
            card.detached = true
            card.phase = BackPhase.Gone
            trim()
        }
    }

    /** [card] と、その後ろに見せる画面を、どちらも絵に写し終えたか */
    private fun ready(card: BackCard): Boolean = card.id in recorded && under.let { it == null || it in recorded }

    private fun settle(card: BackCard, from: BackFrame) {
        card.from = from
        card.time = 0f
        card.phase = BackPhase.Settle
        scope?.launch {
            runFrames(LtMotion.BACK_SETTLE) { t -> if (card.phase == BackPhase.Settle) card.time = t }
            trim()
        }
    }

    /**
     * [millis] のあいだ、コマごとに [onFrame]（時間の割合）を呼ぶ。最初のコマから 1 コマ分進める
     * （0 から始めると、離した直後に 1 コマ止まって見える）。アニメーションを切った設定では、すぐ終わりにする
     */
    private suspend fun runFrames(millis: Int, onFrame: (Float) -> Unit) {
        val scale = scope?.coroutineContext?.get(MotionDurationScale)?.scaleFactor ?: 1f
        val nanos = millis * scale * 1_000_000f
        var first: Long? = null
        var t = if (nanos <= 0f) 1f else 0f
        while (t < 1f) {
            withFrameNanos { now ->
                val from = first ?: now.also { first = it }
                t = ((now - from + FIRST_STEP_NANOS) / nanos).coerceAtMost(1f)
                onFrame(t)
            }
        }
        onFrame(1f)
    }

    /** 画面 [id] を絵に写し終えた。重ねに知らせ、飛んでいる画面なら、もう触れなくする */
    fun onRecorded(id: String) {
        if (id in recorded) return
        recorded[id] = true
        cards[id]?.let { if (it.phase == BackPhase.Fly) it.detached = true }
    }

    /** 画面 [id] を絵に写すか：カードか、カードの後ろに見せる画面 */
    fun captures(id: String): Boolean = id in cards || under == id

    /** 画面 [id] を写した絵。まだ写し終えていなければ null */
    private fun layer(id: String): GraphicsLayer? = if (id in recorded) layers[id]?.takeIf { !it.isReleased } else null

    /** 画面 [id] を写す絵。なければ作る */
    fun layerOf(id: String): GraphicsLayer? = layers[id] ?: graphics?.createGraphicsLayer()?.also { layers[id] = it }

    fun enter(id: String) {
        shown += id
    }

    /** 画面 [id] の出入りの動きが終わって落ち着いたか */
    fun setIdle(id: String, now: Boolean) {
        if (if (now) idle.add(id) else idle.remove(id)) trim()
    }

    fun leave(id: String) {
        shown -= id
        idle -= id
        trim()
    }

    /** 終わったカードと、もう使わない絵を片づける */
    private fun trim() {
        cards.values.toList().forEach { card ->
            val done = when (card.phase) {
                // 引いているあいだに画面が片付いた（まとめて閉じたなど）
                BackPhase.Drag -> card.id !in shown
                // NavHost の側でも元へ戻りきってから外す（開く動きの途中で引いて取り消したときは、まだ薄い）
                BackPhase.Settle -> card.time >= 1f && (card.id in idle || card.id !in shown)
                BackPhase.Fly -> false
                BackPhase.Gone -> card.id !in shown
            }
            if (done) cards.remove(card.id)
        }
        // 後ろの画面も、NavHost の側で落ち着くまで絵で出しておく（開く動きの途中で戻ると、まだ薄い）
        val busy = start != null || cards.values.any { it.phase != BackPhase.Gone }
        if (!busy && under.let { it == null || it in idle || it !in shown }) under = null
        val gone = layers.keys.filter { it !in cards && it != under }
        gone.forEach { id ->
            recorded.remove(id)
            layers.remove(id)?.let { graphics?.releaseGraphicsLayer(it) }
        }
    }

    /**
     * 後ろの画面と、指に付いている・戻っている・飛んでいるカード。NavHost の上に描く。
     * 続けて 2 回戻ったときは、先に戻った画面が手前
     */
    fun DrawScope.drawCards(corner: Float, scrim: Color) {
        val active = cards.values.filter { it.phase != BackPhase.Gone }
        if (active.isEmpty() && (start != null || under == null)) return
        // 引き始めなど、カードをまだ写し終えていないコマでは、元の場所に描いてある画面をそのまま見せる
        if (active.any { layer(it.id) == null }) return
        under?.let(::layer)?.let { drawLayer(it) }
        val (flying, held) = active.partition { it.phase == BackPhase.Fly }
        held.forEach { drawFrame(it, if (it.phase == BackPhase.Drag) drag() else settleFrame(it.from, it.time), corner, scrim) }
        flying.sortedBy { it.time }.forEach { drawFrame(it, flyFrame(it.from, it.time, size.width), corner, scrim) }
    }

    private fun DrawScope.drawFrame(card: BackCard, frame: BackFrame, corner: Float, scrim: Color) {
        val layer = layer(card.id) ?: return
        if (frame.scrim > 0f) drawRect(scrim.copy(alpha = scrim.alpha * frame.scrim))
        layer.pivotOffset = Offset(size.width / 2f, frame.pivotY ?: (size.height / 2f))
        layer.scaleX = frame.scale
        layer.scaleY = frame.scale
        layer.translationX = frame.x
        layer.translationY = frame.y
        // 角丸は縮める前の大きさで描かれるので、縮みの分だけ大きくして、見た目の半径を合わせる
        layer.setRoundRectOutline(cornerRadius = corner * frame.corner / frame.scale)
        layer.clip = frame.corner > 0f
        drawLayer(layer)
    }

    private companion object {
        /** 最初のコマで進めておく時間（60Hz の 1 コマ） */
        const val FIRST_STEP_NANOS = 16_666_667L

        /** 後ろの画面を待つ、いちばん長いコマ数 */
        const val MAX_WAIT_FRAMES = 12
    }
}

/** 端末の画面の角の半径（px）。丸くない・分からないときは 0 */
private fun readScreenCorner(view: View): Float? {
    val insets = view.rootWindowInsets ?: return null
    return intArrayOf(
        RoundedCorner.POSITION_TOP_LEFT,
        RoundedCorner.POSITION_TOP_RIGHT,
        RoundedCorner.POSITION_BOTTOM_LEFT,
        RoundedCorner.POSITION_BOTTOM_RIGHT,
    ).maxOf { insets.getRoundedCorner(it)?.radius ?: 0 }.toFloat()
}

/** カードの角の半径（px）。端末の画面の角と同じ。丸くない端末は [LtMotion.backCorner] */
private fun BackGesture.cornerPx(view: View, scope: DrawScope): Float {
    val screen = screenCorner ?: readScreenCorner(view)?.also { screenCorner = it } ?: 0f
    return screen.takeIf { it > 0f } ?: with(scope) { LtMotion.backCorner.toPx() }
}

internal val LocalBackGesture = staticCompositionLocalOf { BackGesture() }

/** NavHost の上に、カードとその後ろの画面を重ねて描く（描くだけで、触るのは下の画面） */
internal fun Modifier.backCards(gesture: BackGesture, view: View, scrim: Color): Modifier = drawWithContent {
    gesture.metrics = BackMetrics(size.width, LtMotion.backShrink.toPx(), LtMotion.backEdgeGap.toPx())
    drawContent()
    with(gesture) { drawCards(cornerPx(view, this@drawWithContent), scrim) }
}

/** 画面の地（不透明）。カードか、その後ろの画面になるときは、画面を地ごと絵に写す（描くのは [backCards]） */
@Composable
internal fun AnimatedVisibilityScope.BackPreviewScreen(entry: NavBackStackEntry, content: @Composable () -> Unit) {
    val gesture = LocalBackGesture.current
    val id = entry.id
    DisposableEffect(gesture, id) {
        gesture.enter(id)
        onDispose { gesture.leave(id) }
    }
    val leaving = transition.targetState != EnterExitState.Visible
    val still = !leaving && transition.currentState == EnterExitState.Visible
    SideEffect { gesture.setIdle(id, still) }
    // 引いているあいだに退き始めた。開く動きの途中なら、NavHost の遷移では「まだ見えていない」へ戻る形になる（PostExit ではない）
    val dragged = leaving && gesture.dragging
    LaunchedEffect(gesture, id, dragged) { if (dragged) gesture.onLeaving(id) }
    // NavHost に、カードになって退く画面を片付けるまでの長さを伝えるためだけの動き（見た目には使わない）
    val card = gesture.card(id) != null
    transition.animateFloat({ tween(LtMotion.BACK_HOLD, easing = LinearEasing) }, label = "back") { if (card && it != EnterExitState.Visible) 1f else 0f }
    val background = LtTheme.colors.background
    // 絵に写すかは、組み立てではなく描くときに見る（絵を捨てたコマで、元の描き方にすぐ戻るように）
    Box(
        Modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                val p = measurable.measure(constraints)
                // 飛んでいる画面は、画面の外へ置いて触れなくする（絵はもう写してある）。下の画面がその場で触れる。
                // 置かないと、中の層（AnimatedContent など）が絵から消え、カードが白くなった
                layout(p.width, p.height) { p.place(if (gesture.card(id)?.detached == true) p.width * 2 else 0, 0) }
            }
            // 中身が変わらないあいだは写し直さない
            .graphicsLayer { }
            .drawWithContent {
                val layer = if (gesture.captures(id)) gesture.layerOf(id) else null
                if (layer == null) {
                    drawContent()
                } else {
                    layer.record { this@drawWithContent.drawContent() }
                    gesture.onRecorded(id)
                    // 元の場所にも描く。重ねを描くまでの 1 コマ、画面が抜けないように。
                    // 重ねを描いているあいだは、その後ろの画面で隠れて見えない（ここで描かないと、中の層が描かれずカードが白くなった）
                    drawLayer(layer)
                }
            }
            .background(background),
    ) { content() }
}
