package io.github.lighttable.image

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import io.github.lighttable.exif.ExifOrientation

/**
 * 写真の一部だけを、元の解像度で読む（ビューアで大きく拡大したとき）。
 * 座標は、向き（Exif の回転）を直したあとの写真の画素で表す。左右・上下の反転を含む向きの写真は扱わない（open が null）。
 * 使い終わったら close する。
 */
class RegionSource private constructor(private val decoder: BitmapRegionDecoder, private val rotation: Int) {
    /** 向きを直したあとの、元の幅と高さ */
    val width: Int = if (rotation == 90 || rotation == 270) decoder.height else decoder.width
    val height: Int = if (rotation == 90 || rotation == 270) decoder.width else decoder.height

    /**
     * rect（向きを直したあとの画素）を、縦横 1/sample に縮めて読む。sample は 2 のべき乗。
     * 読めなければ null（閉じたあと、壊れたファイルなど）
     */
    fun decode(rect: Rect, sample: Int): Bitmap? = runCatching {
        val sw = decoder.width
        val sh = decoder.height
        // 向きを直す前（ファイルに入っている向き）の範囲に直す
        val stored = when (rotation) {
            90 -> Rect(rect.top, sh - rect.right, rect.bottom, sh - rect.left)
            180 -> Rect(sw - rect.right, sh - rect.bottom, sw - rect.left, sh - rect.top)
            270 -> Rect(sw - rect.bottom, rect.left, sw - rect.top, rect.right)
            else -> Rect(rect)
        }
        val bitmap = decoder.decodeRegion(stored, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        if (rotation == 0) bitmap else {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
                .also { if (it !== bitmap) bitmap.recycle() }
        }
    }.getOrNull()

    fun close() = decoder.recycle()

    companion object {
        /**
         * model はビューアの写真のモデル（MediaStore・SAF の URI、または RAW の埋め込みプレビュー）。
         * 一部だけを読めない形式なら null
         */
        fun open(resolver: ContentResolver, model: Any): RegionSource? = runCatching {
            when (model) {
                is RawPreview -> {
                    val (bytes, rotation) = readRawPreview(resolver, model.uri) ?: return null
                    RegionSource(BitmapRegionDecoder.newInstance(bytes, 0, bytes.size), rotation)
                }
                is Uri -> {
                    val exif = resolver.openInputStream(model)?.use { ExifInterface(it) }
                    if (exif?.isFlipped == true) return null
                    val decoder = resolver.openInputStream(model)?.use { BitmapRegionDecoder.newInstance(it) } ?: return null
                    RegionSource(decoder, ExifOrientation.degrees(exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)) ?: 0)
                }
                else -> null
            }
        }.getOrNull()
    }
}
