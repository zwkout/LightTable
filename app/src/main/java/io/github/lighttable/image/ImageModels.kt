package io.github.lighttable.image

import android.content.ContentResolver
import android.net.Uri
import android.util.Size
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import coil3.request.crossfade
import coil3.size.pxOrElse

// Coil で描く画像の種類。version には更新日時を入れ、ファイルが変わったらキャッシュを使わない

/**
 * MediaStore のサムネイル。動画だけに使う。
 * 静止画では使わない：端末は、カメラが Exif に入れた 160×120 のサムネイル（3:2 の写真では上下に黒い帯）を
 * そのまま使って小さな画像を作り、キャッシュしてしまうことがあるため。
 */
data class MediaThumbnail(val uri: Uri, val version: Long)

/**
 * RAW を大きく表示するときのモデル（ビューア、SD 上の RAW）。MediaStore の URI でも SAF の URI でもよい。
 * 埋め込みのプレビュー JPEG を使い、小さすぎれば RAW そのものを読む（decodeRawForView）
 */
data class RawPreview(val uri: Uri, val version: Long)

class MediaThumbnailFetcher(
    private val data: MediaThumbnail,
    private val options: Options,
    private val resolver: ContentResolver,
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val w = options.size.width.pxOrElse { DEFAULT_PX }.coerceIn(MIN_PX, MAX_PX)
        val h = options.size.height.pxOrElse { DEFAULT_PX }.coerceIn(MIN_PX, MAX_PX)
        val bitmap = resolver.loadThumbnail(data.uri, Size(w, h), null)
        return ImageFetchResult(image = bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    class Factory : Fetcher.Factory<MediaThumbnail> {
        override fun create(data: MediaThumbnail, options: Options, imageLoader: ImageLoader): Fetcher =
            MediaThumbnailFetcher(data, options, options.context.contentResolver)
    }

    private companion object {
        const val DEFAULT_PX = 512

        const val MIN_PX = 96
        const val MAX_PX = 1024
    }
}

class RawPreviewFetcher(
    private val data: RawPreview,
    private val options: Options,
    private val resolver: ContentResolver,
) : Fetcher {
    /** 頼まれた大きさに縮めて読む。大きさの指定がなければ長い辺 2560px（大きすぎるビットマップを作らない） */
    override suspend fun fetch(): FetchResult {
        val w = options.size.width.pxOrElse { DEFAULT_LONG_SIDE }
        val h = options.size.height.pxOrElse { DEFAULT_LONG_SIDE }
        val longSide = maxOf(w, h).coerceAtMost(MAX_LONG_SIDE)
        val key = "${data.uri}#${data.version}#$longSide"
        // 読み終えた RAW は手元に残しておき、JPG と切り替えて見比べるときに読み直さない
        // （記憶から出したときは、ふわっと出さずにすぐ替える）
        RawViewCache.get(key)?.let {
            return ImageFetchResult(image = it.asImage(), isSampled = true, dataSource = DataSource.MEMORY_CACHE)
        }
        // プレビューが小さすぎる RAW（DNG など）は、RAW そのものを読む
        val bitmap = decodeRawForView(resolver, data.uri, longSide)
        RawViewCache.put(key, bitmap)
        return ImageFetchResult(image = bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    class Factory : Fetcher.Factory<RawPreview> {
        override fun create(data: RawPreview, options: Options, imageLoader: ImageLoader): Fetcher =
            RawPreviewFetcher(data, options, options.context.contentResolver)
    }

    private companion object {
        const val DEFAULT_LONG_SIDE = 2560
        const val MAX_LONG_SIDE = 4096
    }
}

/**
 * 大きく表示するために読んだ RAW の絵を、新しいものから数枚だけ持っておく。
 * RAW（とくに埋め込みのプレビューが小さく、RAW そのものを読む DNG）は読むのに 1 秒ほどかかる。Coil の記憶キャッシュは
 * 一覧のサムネイルや前後の写真の原寸と共用で、JPG に切り替えている間に押し出されることがあるため、別に持つ。
 * 長い辺 2560px の絵で 1 枚 17 MB ほど。アプリが裏に回って、端末のメモリが足りなくなったら捨てる（LightTableApp）
 */
object RawViewCache {
    private const val MAX_BYTES = 64 * 1024 * 1024

    private val cache = object : android.util.LruCache<String, android.graphics.Bitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap): Int = value.allocationByteCount
    }

    fun get(key: String): android.graphics.Bitmap? = cache.get(key)?.takeUnless { it.isRecycled }

    fun put(key: String, bitmap: android.graphics.Bitmap) {
        cache.put(key, bitmap)
    }

    fun clear() = cache.evictAll()
}

class MediaThumbnailKeyer : Keyer<MediaThumbnail> {
    override fun key(data: MediaThumbnail, options: Options): String = "thumb:${data.uri}#${data.version}"
}

class RawPreviewKeyer : Keyer<RawPreview> {
    override fun key(data: RawPreview, options: Options): String = "raw:${data.uri}#${data.version}"
}

/** アプリ全体の ImageLoader。読めた写真は 220ms で現れる（ぱっと出ないように。MASTER 3.7 の standard） */
fun buildImageLoader(context: android.content.Context): ImageLoader =
    ImageLoader.Builder(context)
        .crossfade(io.github.lighttable.ui.theme.LtMotion.STANDARD)
        .components {
            add(CachedThumbFetcher.Factory(context))
            add(MediaThumbnailFetcher.Factory())
            add(RawPreviewFetcher.Factory())
            add(CachedThumbKeyer())
            add(MediaThumbnailKeyer())
            add(RawPreviewKeyer())
        }
        .build()
