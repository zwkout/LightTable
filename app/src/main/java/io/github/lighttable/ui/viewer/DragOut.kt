package io.github.lighttable.ui.viewer

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Point
import android.view.View
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.toBitmap
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.ui.theme.LtTheme
import kotlin.math.roundToInt

/**
 * 写真を長押しすると持ち上がり、そのまま分割画面やフローティングの窓のほかのアプリへ落とせる（SPEC 4.10 の B）。
 * 渡すのは共有と同じファイル（組の表紙。SPEC 4.3.4）で、読む許可だけを付ける。
 *
 * 長押しは、指 1 本を動かさずに（touchSlop の内）長押しの時間だけ置いたときだけ。そのあいだに、
 * 2 本目の指が触れた（つまむ）・指が動いた・ほかの操作（めくり・上下で閉じる・拡大）が指の動きを受けたときは何もしない。
 * 指の動きは受けない（消費しない）ので、拡大・めくり・閉じる・タップ・ダブルタップは今までどおり、遅れずに動く。
 * ドラッグが始まると、端末がこの窓への指の流れを取り消すので、タップとしても扱われない。
 *
 * Compose の dragAndDropSource は、長押しの判定を自分で持ち（2 本指のつまみ始めを除けない）、持ち上げた絵が
 * 部品の大きさ（写真の枠そのもの）になるため、View の startDragAndDrop を直に呼ぶ。
 *
 * @param shadowKeys 持ち上げた絵に使う、記憶キャッシュの絵のキー（先にあるものから）。どれもなければ地の色の四角
 * @param enabled 長押しを受けるか（拡大中、今のページでないときは受けない）
 */
@Composable
fun Modifier.dragOutOnLongPress(photo: PhotoEntity, shadowKeys: () -> List<String>, enabled: () -> Boolean): Modifier {
    val view = LocalView.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val shadowSide = with(LocalDensity.current) { LtTheme.dimens.dragShadow.roundToPx() }
    val fill = LtTheme.colors.surfaceVariant.toArgb()
    val current by rememberUpdatedState(photo)
    val keys by rememberUpdatedState(shadowKeys)
    val on by rememberUpdatedState(enabled)
    return pointerInput(Unit) {
        awaitEachGesture {
            // 写真のタップの判定が先に押した指を受けるので、受けられたあとの指も見る
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!on()) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            // 長押しの時間のうちに止めたか（止めたら true。時間が来たら null）
            val stopped = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    // ほかの操作が受けたかは、すべての操作が見終えたあと（Final）に見る
                    val e = awaitPointerEvent(PointerEventPass.Final)
                    val c = e.changes.firstOrNull { it.id == down.id }
                    // 押した瞬間の回（の Final）は飛ばす。タップの判定が押した指を受けている（消費済み）ため
                    if (c != null && c.pressed && !c.previousPressed && e.changes.count { it.pressed } == 1) continue
                    if (c == null || !c.pressed || c.isConsumed || e.changes.count { it.pressed } > 1 ||
                        (c.position - down.position).getDistance() > slop
                    ) break
                }
                true
            }
            if (stopped != null || !on()) return@awaitEachGesture
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            startDragOut(view, context, current, keys(), shadowSide, fill)
        }
    }
}

/** 写真をほかのアプリへドラッグし始める。読む許可だけを付けて、ほかのアプリ（ほかの窓）へ渡せるようにする */
private fun startDragOut(view: View, context: Context, p: PhotoEntity, keys: List<String>, side: Int, fill: Int) {
    val uri = shareUri(p)
    val clip = ClipData(ClipDescription(p.fileName, arrayOf(shareMimeType(p))), ClipData.Item(uri))
    val cache = SingletonImageLoader.get(context).memoryCache
    val image = keys.firstNotNullOfOrNull { cache?.get(MemoryCache.Key(it))?.image }
    val shadow = PhotoShadow(image?.toBitmap()?.let { shadowBitmap(it, side) }, side, if (p.aspect > 0f) p.aspect else 1.5f, fill)
    view.startDragAndDrop(clip, shadow, null, View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ)
}

/** 長い辺を side にした、持ち上げた絵（ソフトウェアのビットマップ。ハードウェアのビットマップは影の面に描けないことがある） */
private fun shadowBitmap(source: Bitmap, side: Int): Bitmap? = runCatching {
    val soft = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
    val k = side.toFloat() / maxOf(soft.width, soft.height)
    Bitmap.createScaledBitmap(soft, (soft.width * k).roundToInt().coerceAtLeast(1), (soft.height * k).roundToInt().coerceAtLeast(1), true)
}.getOrNull()

/** 持ち上げた写真。指の位置を絵の中央にする。絵がなければ、写真の比率の地の色の四角 */
private class PhotoShadow(private val bitmap: Bitmap?, side: Int, aspect: Float, private val fill: Int) : View.DragShadowBuilder() {
    private val w = bitmap?.width ?: if (aspect >= 1f) side else (side * aspect).roundToInt().coerceAtLeast(1)
    private val h = bitmap?.height ?: if (aspect >= 1f) (side / aspect).roundToInt().coerceAtLeast(1) else side

    override fun onProvideShadowMetrics(outShadowSize: Point, outShadowTouchPoint: Point) {
        outShadowSize.set(w, h)
        outShadowTouchPoint.set(w / 2, h / 2)
    }

    override fun onDrawShadow(canvas: Canvas) {
        if (bitmap != null) canvas.drawBitmap(bitmap, 0f, 0f, null) else canvas.drawColor(fill)
    }
}
