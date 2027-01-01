package io.github.lighttable.image

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import java.io.IOException

/** 埋め込みのプレビューの長い辺がこれ以上あれば、大きく表示するときもプレビューで足りるとみなす */
private const val RAW_PREVIEW_ENOUGH = 1024

/**
 * RAW を長い辺 longSide で出すとき、埋め込みのプレビューで足りるか。足りなければ RAW そのもの（ImageDecoder）を読む（CLAUDE.md 方針 6）。
 * ビューア・編集の画面（[decodeRawForView]）と編集の書き出し（[rawPicture]。大きさを決めないので longSide は既定）で、同じ判定にする（C-3）
 */
fun rawPreviewEnough(previewLongEdge: Int, longSide: Int = Int.MAX_VALUE): Boolean = previewLongEdge >= minOf(longSide, RAW_PREVIEW_ENOUGH)

/**
 * ImageDecoder で読んだ RAW を、RAW の向き rotation（度、時計回り）に合わせて回す角度。DNG では ImageDecoder が向き（Orientation）を
 * 使わないため（縦位置の写真が横倒しになっていた。2026-11-10）。正立させたプレビューと縦横が違うときだけ回し、
 * 端末が回してくれた場合に二重に回さない（180° はプレビューと比べられないので、向きのとおりに回す）。
 * previewLandscape は正立させたプレビューが横長か（プレビューがなければ null）、rawLandscape は読んだ RAW が横長か
 */
fun rawTurn(rotation: Int, previewLandscape: Boolean?, rawLandscape: Boolean): Int = when (rotation) {
    90, 270 -> if (previewLandscape == null || previewLandscape != rawLandscape) rotation else 0
    180 -> 180
    else -> 0
}

/**
 * 編集の元にする RAW の絵（C-3）。編集の画面（比率）と書き出しが同じ絵を使う。width・height は正立させた画素数
 */
sealed interface RawPicture {
    val width: Int
    val height: Int

    /** 埋め込みのプレビュー（JPEG）で足りる。bytes を rotation（度、時計回り）だけ回すと正立する */
    class Preview(val bytes: ByteArray, val rotation: Int, override val width: Int, override val height: Int) : RawPicture

    /** プレビューが小さすぎるので RAW そのものを読む。読んだ絵を turn（度）だけ回すと正立する */
    class Whole(val turn: Int, override val width: Int, override val height: Int) : RawPicture
}

/**
 * 編集の元にする RAW の絵を決める。ビューア・編集の画面（[decodeRawForView]）と同じ読み方：埋め込みのプレビューが小さすぎれば
 * RAW そのもの（端末が読めなければプレビューのまま）、向きは RAW の IFD0 を先に見る（[readRawPreview]）
 */
fun rawPicture(resolver: ContentResolver, uri: Uri): RawPicture {
    val preview = runCatching { readRawPreview(resolver, uri) }.getOrNull()
    val previewSize = preview?.let { (bytes, rotation) ->
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth > 0 && o.outHeight > 0) upright(o.outWidth, o.outHeight, rotation) else null
    }
    if (preview != null && previewSize != null && rawPreviewEnough(maxOf(previewSize.first, previewSize.second))) {
        return RawPicture.Preview(preview.first, preview.second, previewSize.first, previewSize.second)
    }
    rawDecodedSize(resolver, uri)?.let { (w, h) ->
        val turn = rawTurn(preview?.second ?: rawRotation(resolver, uri), previewSize?.let { it.first > it.second }, w > h)
        val (uw, uh) = upright(w, h, turn)
        return RawPicture.Whole(turn, uw, uh)
    }
    if (preview != null && previewSize != null) return RawPicture.Preview(preview.first, preview.second, previewSize.first, previewSize.second)
    throw IOException("RAW を読めない: $uri")
}

/** RAW そのものを 1/sample に読み、picture の向きに回す（正立）。メモリが足りなければ OutOfMemoryError を投げる（書き出しが縮めて読み直す） */
fun decodeRawUpright(resolver: ContentResolver, uri: Uri, picture: RawPicture.Whole, sample: Int): Bitmap {
    val raw = decodeRawPixels(resolver, uri) { sample } ?: throw IOException("RAW を読めない: $uri")
    return turned(raw, picture.turn)
}

/** ImageDecoder で RAW そのものを読む（ソフトウェアのビットマップ）。sampleFor は長い辺から間引きを決める。読めなければ null。メモリ不足は投げる */
internal fun decodeRawPixels(resolver: ContentResolver, uri: Uri, sampleFor: (longEdge: Int) -> Int): Bitmap? = try {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val sample = sampleFor(maxOf(info.size.width, info.size.height))
        if (sample > 1) decoder.setTargetSampleSize(sample)
    }
} catch (e: IOException) {
    null
} catch (e: RuntimeException) {
    null
}

/** bitmap を degrees（時計回り）だけ回す（元の絵は捨てる） */
internal fun turned(bitmap: Bitmap, degrees: Int): Bitmap {
    if (degrees % 360 == 0) return bitmap
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
        .also { if (it !== bitmap) bitmap.recycle() }
}

private fun upright(w: Int, h: Int, rotation: Int): Pair<Int, Int> = if (rotation % 180 == 0) w to h else h to w

/** 読み込みを、大きさが分かったところで止める */
private class HeaderOnly(val width: Int, val height: Int) : RuntimeException()

/** 端末の読み込み（ImageDecoder）で読める RAW の、ファイルに入っている幅と高さ（絵は読まない）。読めなければ null */
private fun rawDecodedSize(resolver: ContentResolver, uri: Uri): Pair<Int, Int>? = try {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { _, info, _ -> throw HeaderOnly(info.size.width, info.size.height) }
    null
} catch (h: HeaderOnly) {
    h.width to h.height
} catch (e: IOException) {
    null
} catch (e: RuntimeException) {
    null
}
