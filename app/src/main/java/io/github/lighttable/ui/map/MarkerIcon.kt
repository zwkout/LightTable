package io.github.lighttable.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap

/** しるしの絵の決まり（px と色）。画面で LtTheme から作る */
internal class MarkerLook(
    /** 写真の一辺 */
    val thumbPx: Int,
    /** 白の縁 */
    val borderPx: Int,
    val border: Int,
    /** 写真が読めないときの面 */
    val empty: Int,
    /** 枚数のピルの地と文字 */
    val badgeFill: Int,
    val badgeText: Int,
    val textSizePx: Float,
    val typeface: Typeface?,
    /** ピルの高さ・左右の余白、写真の角からの距離 */
    val badgeHeightPx: Float,
    val badgePadPx: Float,
    val badgeInsetPx: Float,
)

/**
 * しるしの絵を描く：白の縁の中に、写真を正方形に切り取って入れる。2 枚以上なら、写真の右上に枚数のピル（等幅）。
 * 地図のマーカーは絵（BitmapDescriptor）で渡すので、読み終えた写真から 1 枚の Bitmap を作る
 * （MarkerComposable は中身が後から読み終わっても描き直されないため、使わない）
 */
internal fun drawMarker(thumb: Bitmap?, countLabel: String?, look: MarkerLook): Bitmap {
    val b = look.borderPx
    val size = look.thumbPx + b * 2
    val out = createBitmap(size, size)
    val canvas = Canvas(out)
    canvas.drawColor(look.border)
    val dst = Rect(b, b, b + look.thumbPx, b + look.thumbPx)
    if (thumb != null) {
        val side = minOf(thumb.width, thumb.height)
        val src = Rect((thumb.width - side) / 2, (thumb.height - side) / 2, (thumb.width + side) / 2, (thumb.height + side) / 2)
        canvas.drawBitmap(thumb, src, dst, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    } else {
        canvas.drawRect(dst, Paint().apply { color = look.empty })
    }
    if (countLabel != null) {
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = look.badgeText
            textSize = look.textSizePx
            typeface = look.typeface
            textAlign = Paint.Align.CENTER
        }
        val h = look.badgeHeightPx
        val w = maxOf(h, text.measureText(countLabel) + look.badgePadPx * 2)
        val right = size - look.badgeInsetPx
        val top = look.badgeInsetPx
        val pill = RectF(right - w, top, right, top + h)
        canvas.drawRoundRect(pill, h / 2, h / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.badgeFill })
        // 文字の高さの中央をピルの中央に
        val baseline = pill.centerY() - (text.ascent() + text.descent()) / 2
        canvas.drawText(countLabel, pill.centerX(), baseline, text)
    }
    return out
}

/** 一覧と同じサムネイル（キャッシュした 512px の JPEG）を、しるしの大きさで読む。読めなければ null */
internal suspend fun loadMarkerThumb(context: Context, model: Any, px: Int): Bitmap? {
    val request = ImageRequest.Builder(context).data(model).size(px).allowHardware(false).build()
    val bitmap = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap() ?: return null
    // ハードウェアの Bitmap は Canvas に描けないので写す（記憶キャッシュから出てきたとき）
    return if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
}
