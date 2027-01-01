package io.github.lighttable.ui.gallery

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import io.github.lighttable.ui.theme.LtMotion
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// ギャラリーで、写真・文字・線が画面に入ったときに 1 回だけ現れる動き（design-system/pages/gallery.md）。
// 4 つの案を作って比べ、案 2「紙」を採った（gallery.md 3.6）：題名と日付は行の枠の中からせり上がり、
// 日付の区切りの罫線は左から右へ引かれ、写真とキャプションは薄く現れる（写真の位置と色は変えない）。

/** 動きの値。既定は LtMotion のトークン。部品カタログの調整画面だけが、ほかの値を渡す */
@Immutable
data class GalleryMotionSpec(
    val reveal: Int = LtMotion.REVEAL,
    val textRise: Int = LtMotion.TEXT_RISE,
    val lineDraw: Int = LtMotion.LINE_DRAW,
    val stagger: Int = LtMotion.STAGGER,
    /** 文字のせり上がり量（行の高さに対して） */
    val textRiseFraction: Float = 1f,
    val subRise: Dp = LtMotion.gallerySubRise,
)

/** 項目の時間の終わり。ここまで進んだ項目は、どの部分も現れ終わっている */
private const val DONE = 100_000f

/** 項目の上端が、画面の下からこの割合だけ入ったら現れ始める（gallery.md 5.2・5.3）。横の画面では、左端が画面の右から */
private const val ENTER_FROM_BOTTOM = 0.1f

/**
 * 縦の画面の日付の区切りは、上端が画面の下からこの割合まで上がってから現れる（55% は待ちすぎて遅く見えたので 30% にした。
 * 2026-11-27 に利用者が決めた。下の端で動くより、少し上がってから日付がせり上がるほうがきれいに見えるため）。
 * 一覧の終わりまで来てそこまで上がれないときは、ほかと同じ ENTER_FROM_BOTTOM で出す
 */
private const val DIVIDER_ENTER_FROM_BOTTOM = 0.3f

internal const val DIVIDER_KEY_PREFIX = "divider-"

/**
 * 1 秒あたり画面の高さのこの倍より速く動いているあいだに入ったものは、動きなしで出す（5.5）。
 * はじめは 3 倍にしていたが、少し速くスクロールしただけで写真がぱっと出たので、強く払ったときと早送りだけにした
 */
private const val FAST_SCREENS = 8f

/** 同じときに入ったものをずらす数の上限。5 つ目からは 4 つ目と同時（5.1） */
private const val MAX_RANK = 3

/** 冒頭の題名のあと、最初の写真が始まるまでの段数（STAGGER × 4 = 280ms。5.1） */
private const val OPENING_PHOTO_STEPS = 4

/** 読み込みがこれより遅いと、写真の場所に地の色を出す（5.3） */
private const val SLOW_LOAD = 300L

/** 速さを測る前のコマから、これより間が空いたら測り直す */
private const val MAX_GAP = 100L

internal const val OPENING_KEY = "opening"

/** いつから、どれだけ待って現れるか。animate が false なら最後の状態をすぐ出す */
@Immutable
internal data class Cue(val at: Long, val delay: Int, val animate: Boolean)

/**
 * 1 つのギャラリーの、現れたものの覚え（5.4）。GalleryContent の rememberSaveable に持つので、
 * ビューアから戻ったとき・回転のあとは残り、グリッドに切り替えたとき・写真一覧を開き直したときは消える。
 */
@Stable
internal class GalleryReveal(saved: List<String>) {
    private val seen = HashSet(saved)

    /** 覚えを戻した直後（ビューアから戻った、回転した）。そのとき見えているものは動かさない */
    private var restoring = saved.isNotEmpty()

    /**
     * 項目ごとの合図。項目は自分の合図だけを読む（1 つの表にすると、1 つ書くたびに、見えている全部の項目が組み立て直される。G-8）。
     * 合図を書く watch も、読む項目の組み立ても、メインスレッドで動く
     */
    private val cues = HashMap<String, MutableState<Cue?>>()

    fun cue(key: String): State<Cue?> = cueState(key)

    private fun cueState(key: String) = cues.getOrPut(key) { mutableStateOf(null) }

    /**
     * 出た写真（id）。一覧が変わって段の組み方が変わると、段のキー（b-先頭の写真）も変わる。すでに出ていた写真だけの段は、
     * 新しいキーでも現れ直させない（消えて薄く現れ直して見えていた。G-6）。保存はしない（戻したあとは、見えているものから覚え直す）
     */
    private val shownPhotos = HashSet<Long>()

    /** 項目 [key]（写真の段なら、その写真 [photos]）は、もう出ているか。出ていれば、動きなしで最初から出す */
    fun isDone(key: String, photos: List<Long> = emptyList()) =
        restoring || key in seen || (photos.isNotEmpty() && photos.all { it in shownPhotos })

    /** 項目が出た（現れ始めた）ことを覚える */
    fun markShown(key: String, photos: List<Long>) {
        seen += key
        shownPhotos += photos
    }

    /**
     * 一覧の見え方を見張り、画面に入った項目に Cue を割り当てる。項目ごとの位置は調べず、layoutInfo だけを見る（6 章）。
     * @param photosOf 項目のキーから、その項目の写真の id（写真の段でなければ空）
     * @param still 選択中・アニメーションなしの設定など、動きなしで出すとき true
     */
    suspend fun watch(list: LazyListState, spec: GalleryMotionSpec, photosOf: (String) -> List<Long>, still: () -> Boolean) {
        var lastTime = 0L
        var lastPos: Map<Any, Int> = emptyMap()
        var speed = 0f
        snapshotFlow { list.layoutInfo }.collect { info ->
            val items = info.visibleItemsInfo
            if (items.isEmpty()) return@collect
            val now = SystemClock.uptimeMillis()
            // 進む向きの長さ（縦の画面は高さ、横の画面は幅）
            val height = (if (info.orientation == Orientation.Vertical) info.viewportSize.height else info.viewportSize.width).toFloat()
            // 速さ：前のコマにも見えていた項目が、どれだけ動いたか
            val ref = items.firstOrNull { it.key in lastPos }
            val dt = now - lastTime
            var moved = 0
            if (ref != null && dt in 1..MAX_GAP) {
                moved = ref.offset - lastPos.getValue(ref.key)
                speed = (speed + abs(moved) * 1000f / dt) / 2f
            } else {
                speed = 0f
            }
            lastTime = now
            lastPos = items.associate { it.key to it.offset }

            val fast = speed > height * FAST_SCREENS
            // 上へ戻るときに上から入ってくるもの（回転のあとなど、まだ覚えていないもの）も動かさない
            val instant = restoring || fast || moved > 0 || still()
            // 速いときは、画面に少しでも入ったらすぐ出す（下の端に空いた帯が見えないように）
            val line = if (fast) info.viewportEndOffset.toFloat() else info.viewportEndOffset - height * ENTER_FROM_BOTTOM
            // 縦の日付の区切りは、画面の中ほどまで上がってから。一覧の終わりが見えていて、もう上がらないときはほかと同じ
            val last = items.last()
            val atEnd = last.index == info.totalItemsCount - 1 && last.offset + last.size <= info.viewportEndOffset
            val dividerLine = if (fast || atEnd || info.orientation != Orientation.Vertical) line else info.viewportEndOffset - height * DIVIDER_ENTER_FROM_BOTTOM
            val opening = items.any { it.key == OPENING_KEY && OPENING_KEY !in seen }
            var rank = 0
            for (item in items) {
                val key = item.key as? String ?: continue
                val photos = photosOf(key)
                // 覚えを戻した直後に見えているもの（もう出ている）も、写真を覚える
                if (key in seen) {
                    shownPhotos += photos
                    continue
                }
                // 一覧が変わって組み直した段でも、出ていた写真だけなら、動きなしで出す（G-6）
                if (photos.isNotEmpty() && photos.all { it in shownPhotos }) {
                    seen += key
                    cueState(key).value = Cue(now, 0, false)
                    continue
                }
                val enter = if (key.startsWith(DIVIDER_KEY_PREFIX)) dividerLine else line
                if (item.offset >= enter) continue
                markShown(key, photos)
                val delay = when {
                    instant -> 0
                    // 冒頭：クロスフェードが半分ほど進んでから、題名 → 期間 · 機種 → 最初の写真の順に
                    opening -> LtMotion.STANDARD / 2 + if (key == OPENING_KEY) 0 else (OPENING_PHOTO_STEPS + min(rank - 1, MAX_RANK)) * spec.stagger
                    else -> min(rank, MAX_RANK) * spec.stagger
                }
                cueState(key).value = Cue(now, delay, !instant)
                rank++
            }
            restoring = false
        }
    }

    companion object {
        val Saver = listSaver<GalleryReveal, String>(save = { it.seen.toList() }, restore = { GalleryReveal(it) })
    }
}

/**
 * 1 つの項目（冒頭・日付の区切り・写真の段）の現れ。経過時間（ms）を 1 つの Animatable で進め、
 * 部分（題名、写真、キャプション…）ごとに、自分の始まりと長さから割合を出す（6 章）。
 */
@Stable
internal class RevealItem(done: Boolean, private val images: Int) {
    val time = Animatable(if (done) DONE else 0f)
    private var loaded by mutableIntStateOf(0)

    /** 読み込みが遅いとき、写真の場所に地の色を出す */
    var slow by mutableStateOf(false)

    val ready: Boolean get() = loaded.countOneBits() >= images

    fun markLoaded(index: Int) {
        loaded = loaded or (1 shl index)
    }

    /** 部分の進み具合（0〜1、緩急を付けたもの）。graphicsLayer の中で読み、コマごとに作り直さない */
    fun progress(start: Int, duration: Int, easing: Easing): Float {
        val t = time.value
        if (t >= DONE) return 1f
        if (duration <= 0) return if (t >= start) 1f else 0f
        return easing.transform(((t - start) / duration).coerceIn(0f, 1f))
    }
}

/**
 * 項目の現れを作り、Cue が来たら動かす。
 * 写真のある項目は、「画面に入った」と「読み込みが済んだ」の遅いほうから始める（5.3）。
 * @param total 項目の中の最後の部分が現れ終わるまでの長さ（ms）
 * @param photos 写真の段の、写真の id
 */
@Composable
internal fun rememberRevealItem(reveal: GalleryReveal, key: String, total: Int, images: Int = 0, photos: List<Long> = emptyList()): RevealItem {
    // 出ていた写真だけの段は、組み直してキーが変わっても、はじめから出しておく（1 コマも消えないように。G-6）
    val item = remember(key) { RevealItem(reveal.isDone(key, photos), images) }
    // 自分の合図だけを読む（G-8）
    val cue = remember(reveal, key) { reveal.cue(key) }.value
    LaunchedEffect(item, cue) {
        if (cue == null || item.time.value >= DONE) return@LaunchedEffect
        if (!cue.animate) {
            item.time.snapTo(DONE)
            return@LaunchedEffect
        }
        if (!item.ready) {
            val slow = launch {
                delay(SLOW_LOAD)
                item.slow = true
            }
            snapshotFlow { item.ready }.first { it }
            slow.cancel()
        }
        val wait = (cue.delay - (SystemClock.uptimeMillis() - cue.at)).coerceAtLeast(0L).toInt()
        item.time.animateTo(total.toFloat(), tween(total, delayMillis = wait, easing = LinearEasing))
        item.time.snapTo(DONE)
    }
    return item
}

/**
 * 写真・キャプションを薄く出す（start ms から duration ms で）。
 * 始めをゆっくり立ち上げる（始めに速い緩急だと、一瞬でぱっと出たように見える）。
 * 写真では sharedPhoto を付けた画像の外側にかけて、共有要素の動きと値を奪い合わない（6 章）
 */
internal fun Modifier.revealFade(item: RevealItem, start: Int, duration: Int): Modifier =
    graphicsLayer { alpha = item.progress(start, duration, LtMotion.standardEasing) }

/** 題名と日付：行の枠の中を、下からせり上がる（枠の外は切る） */
internal fun Modifier.revealRise(item: RevealItem, spec: GalleryMotionSpec, start: Int): Modifier =
    clipToBounds().graphicsLayer {
        translationY = (1f - item.progress(start, spec.textRise, LtMotion.emphasizedDecelerate)) * size.height * spec.textRiseFraction
    }

/** 期間 · 機種（小さい文字）：せり上がりではなく、薄く出ながら少しだけ上がる */
internal fun Modifier.revealSub(item: RevealItem, spec: GalleryMotionSpec, start: Int): Modifier =
    graphicsLayer {
        alpha = item.progress(start, spec.reveal, LtMotion.standardEasing)
        translationY = (1f - item.progress(start, spec.reveal, LtMotion.emphasizedDecelerate)) * spec.subRise.toPx()
    }

/** 日付の区切りの罫線：左から右へ引く */
internal fun Modifier.revealLine(item: RevealItem, spec: GalleryMotionSpec): Modifier =
    graphicsLayer {
        scaleX = item.progress(0, spec.lineDraw, LtMotion.emphasizedDecelerate)
        transformOrigin = TransformOrigin(0f, 0.5f)
    }
