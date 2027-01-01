package io.github.lighttable.widget

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.data.media.MediaStoreSource
import io.github.lighttable.exif.FileKind
import io.github.lighttable.image.decodeRawForView
import io.github.lighttable.image.decodeStill
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * ウィジェットに出す 1 枚の絵を作る。写真を表示する大きさに合わせて読み、ちょうどの画素数にする
 * （ウィジェットに渡せる絵の量には上限があるので、大きいまま渡さない）。
 * ホーム画面は縦と横の枠の大きさを渡し、向きを変えても絵を作り直さないので、どの枠に出しても縮めるだけで済む大きさで作る
 * （[plan]。枠が 1 つなら枠ちょうど）。
 * - 正方形：枠（短いほうに合わせた正方形。WidgetUpdater.framesPx）いっぱいに、中央を切り取る（どの枠でも切り取る範囲を含む大きさにし、残りはホーム画面の centerCrop が切る）
 * - アスペクト比：いちばん大きく出る枠に収まる大きさに縮める（絵の大きさは写真の比率のまま。小さい枠ではホーム画面が縮める）
 * - モノクロ：彩度 0 で描く（ウィジェットに出す絵だけ）
 * 角丸はレイアウトの側で付ける。元のファイルは読むだけ（CLAUDE.md 方針 4）。
 */
object WidgetRenderer {

    fun render(resolver: ContentResolver, photo: PhotoEntity, frames: List<WidgetFrame>, square: Boolean, monochrome: Boolean): Bitmap? = runCatching {
        val uri = MediaStoreSource.contentUri(photo.mediaKind, photo.mediaStoreId)
        // 高さ 1・幅 aspect の写真に掛ける倍率から、読む大きさ（長い辺）を決める
        val aspect = photo.aspect
        val scale = plan(aspect, 1f, frames, square).scale
        val longSide = ceil(scale * max(aspect, 1f)).toInt().coerceAtLeast(1)
        val source = when (photo.fileKind) {
            FileKind.RAW -> decodeRawForView(resolver, uri, longSide, minDecodeLong = rawMinDecodeLong(longSide), leica = RAW_MAKER_NOTE_PREVIEW)
            else -> decodeStill(resolver, uri, longSide)
        }
        place(source, frames, square, monochrome).also { if (it !== source) source.recycle() }
    }.getOrNull()

    /**
     * プレビューの小さい RAW（M8・M9 の DNG など）を読むときの下限。サムネイルと同じく、出す大きさの 2 倍を下回らないところまで
     * 間引いて読む（元の大きさだと 24MP で約 100 MB・約 3 秒かかり、タップの持ち時間を超えることがある）
     */
    internal fun rawMinDecodeLong(longSide: Int): Int = longSide * 2

    /**
     * RAW のメーカーノートの中のプレビューも探すか（サムネイルと同じ。CLAUDE.md 方針 6）。Leica M (Typ 262) などの DNG は、
     * IFD に 160×120 しかなく、メーカーノートに 1472×976 がある。ウィジェットの絵にはそれで足り、RAW を読まずに済む
     * （探さないと、DNG だけの写真で 1 枚に 1.1〜1.4 秒かかっていた。2026-11-30 にエミュレータで測った）
     */
    internal const val RAW_MAKER_NOTE_PREVIEW = true

    /** 絵の作り方：元の写真に掛ける倍率と、できる絵の大きさ（px） */
    internal data class Plan(val scale: Float, val out: WidgetFrame)

    /**
     * 幅 sw・高さ sh の写真を、frames のどの枠に出しても縮めるだけで済む絵にする作り方。
     * 倍率は、枠ごとに要る倍率（正方形は枠を覆う、アスペクト比は枠に収まる）のうち最大。
     * 正方形は、枠ごとにホーム画面の centerCrop が見せる範囲を合わせた大きさに切る（枠が 1 つなら枠ちょうど）
     */
    internal fun plan(sw: Float, sh: Float, frames: List<WidgetFrame>, square: Boolean): Plan {
        val k = frames.maxOf { f -> if (square) max(f.w / sw, f.h / sh) else min(f.w / sw, f.h / sh) }
        val bw = sw * k
        val bh = sh * k
        if (!square) return Plan(k, WidgetFrame(bw.roundToInt().coerceAtLeast(1), bh.roundToInt().coerceAtLeast(1)))
        var uw = 0f
        var uh = 0f
        for (f in frames) {
            val s = max(f.w / bw, f.h / bh)
            uw = max(uw, f.w / s)
            uh = max(uh, f.h / s)
        }
        return Plan(k, WidgetFrame(min(uw, bw).roundToInt().coerceAtLeast(1), min(uh, bh).roundToInt().coerceAtLeast(1)))
    }

    private fun place(source: Bitmap, frames: List<WidgetFrame>, square: Boolean, monochrome: Boolean): Bitmap {
        val sw = source.width.toFloat()
        val sh = source.height.toFloat()
        val (k, size) = plan(sw, sh, frames, square)
        val outW = size.w
        val outH = size.h
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val matrix = Matrix().apply {
            setScale(k, k)
            postTranslate((outW - sw * k) / 2f, (outH - sh * k) / 2f)
        }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            if (monochrome) colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        }
        Canvas(out).drawBitmap(source, matrix, paint)
        return out
    }
}

/** ウィジェットの写真の入れ物（余白の内側）の大きさ（px）。ホーム画面の縦と横の枠ごと */
data class WidgetFrame(val w: Int, val h: Int)
