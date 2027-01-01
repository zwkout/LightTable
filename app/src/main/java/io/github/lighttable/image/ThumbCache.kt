package io.github.lighttable.image

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import io.github.lighttable.exif.ExifOrientation
import io.github.lighttable.exif.FileKind
import io.github.lighttable.exif.RawPreviewExtractor
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.security.MessageDigest

/**
 * 一覧用のサムネイル（静止画）。長い辺 512px の JPEG を、アプリのキャッシュに作っておく。
 * 一覧を開くたびに写真を丸ごと読み直さずに済む（数千枚のフォルダでも軽く）。
 * - JPEG・HEIF：写真から縮めて作る（向きは Exif どおり）
 * - RAW：埋め込みのプレビューから作る。小さすぎれば RAW そのものから（CLAUDE.md 方針 6）
 * version には更新日時、size には大きさ（バイト）を入れ、ファイルが変わったら作り直す（更新日時は秒までで、
 * 位置を書くなどで中身が替わっても変わらないことがあるので、大きさも見る。棚卸し E-12）。
 */
data class CachedThumb(val uri: Uri, val kind: FileKind, val version: Long, val size: Long)

class CachedThumbFetcher(
    private val data: CachedThumb,
    private val options: Options,
    private val context: Context,
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val file = ThumbCache.fileFor(context, data)
        if (file.exists() && file.length() > 0) {
            file.setLastModified(System.currentTimeMillis()) // 使ったものを残す（古いものから消す）
            return cached(file)
        }
        // 作るのは同時に数枚まで。取り込んだばかりのフォルダでは一覧の全部が同時に作りに来て、写真を丸ごと
        // 何十枚も同時に読み、メモリが尽きていた
        val bitmap = when (data.kind) {
            FileKind.RAW -> rawThumb()
            else -> ThumbCache.making.withPermit { decodeStill(context.contentResolver, data.uri, ThumbCache.LONG_SIDE) }
        }
        ThumbCache.write(file, bitmap)
        // 出す大きさに縮めるのは Coil に任せる（2 回目からと同じ道）。作った絵（長い辺が最大で 1023px）をそのまま渡すと、
        // 取り込み中のベタ焼きのように小さいマスを 100 枚以上並べたとき、描画のキャッシュ（約 150 MB）に入りきらず、
        // 毎コマ載せ直して 1 コマに 0.8 秒かかった（2026-12-27、エミュレータで 240 枚）
        if (file.length() > 0) return cached(file)
        return ImageFetchResult(bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    private fun cached(file: File) = SourceFetchResult(ImageSource(file.toOkioPath(), options.fileSystem), "image/jpeg", DataSource.DISK)

    /**
     * RAW は埋め込みのプレビューから作る。プレビューが小さすぎるとき（M8・M9 の DNG など）は、ビューアと同じく
     * RAW そのものを読む
     */
    private suspend fun rawThumb(): Bitmap {
        val resolver = context.contentResolver
        val preview = ThumbCache.rawPreviewThumb(resolver, data.uri)
        if (preview != null && preview.longEdge >= ThumbCache.LONG_SIDE) return preview
        // 間引いて読み、長い辺がサムネイルの 2 倍以上ある絵から、なめらかに縮める
        return ThumbCache.rawWhole.withPermit {
            decodeRawWhole(resolver, data.uri, ThumbCache.LONG_SIDE, preview, minDecodeLong = ThumbCache.LONG_SIDE * 2)
        }
    }

    class Factory(private val context: Context) : Fetcher.Factory<CachedThumb> {
        override fun create(data: CachedThumb, options: Options, imageLoader: ImageLoader): Fetcher =
            CachedThumbFetcher(data, options, context.applicationContext)
    }
}

class CachedThumbKeyer : Keyer<CachedThumb> {
    override fun key(data: CachedThumb, options: Options): String = "ct:${data.uri}#${data.version}#${data.size}"
}

object ThumbCache {
    const val LONG_SIDE = 512
    private const val MAX_BYTES = 300L * 1024 * 1024

    /** サムネイルを新しく作る処理を、同時にいくつまで走らせるか */
    val making = Semaphore(4)

    /**
     * RAW そのものを読んでサムネイルを作る処理を、同時にいくつまで走らせるか。M262 の DNG 27 枚で、1 枚ずつは約 20 秒、
     * 2 枚は約 10 秒、3 枚は約 7 秒。ネイティブのメモリの最大は 106・142・167 MB（2026-11-23、Nothing Phone (4a) Pro）
     */
    val rawWhole = Semaphore(3)

    /**
     * RAW のサムネイルの作り方の版。変えたら上げると、前に作ったものを使わずに作り直す
     * （2：プレビューが小さすぎる RAW は、RAW そのものから作る。3：M262 などはメーカーノートのプレビューから作る。4：古い NEF・ORF もメーカーノートから。2026-11-23）
     */
    private const val RAW_RECIPE = 4

    private fun dir(context: Context) = File(context.cacheDir, "thumbs").apply { mkdirs() }

    fun fileFor(context: Context, t: CachedThumb): File = File(dir(context), cacheName(t.uri.toString(), t.kind, t.version, t.size))

    /** サムネイルのファイルの名前。写真の URI・更新日時・大きさ（と RAW の作り方の版）から決める */
    internal fun cacheName(uri: String, kind: FileKind, version: Long, size: Long): String {
        val recipe = if (kind == FileKind.RAW) "#r$RAW_RECIPE" else ""
        val digest = MessageDigest.getInstance("SHA-1").digest("$uri#$version#$size$recipe".toByteArray())
        return digest.joinToString("") { "%02x".format(it) } + ".jpg"
    }

    /** RAW の埋め込みのプレビューからサムネイルの大きさに読む。Leica のメーカーノートの中も探す（M262 の DNG は 1472×976 がそこにある） */
    suspend fun rawPreviewThumb(resolver: ContentResolver, uri: Uri): Bitmap? = making.withPermit {
        runCatching { decodeRawPreview(resolver, uri, LONG_SIDE, leica = true) }.getOrNull()
    }

    /**
     * サムネイルを、RAW そのものを読まずに用意できるか（ビューアで版を切り替えたときのつなぎに、先に読んでおくため）。
     * JPG などと、もう作ってある RAW は true。RAW は埋め込みのプレビューが十分に大きければ、ここで作って true。
     * プレビューが小さすぎる RAW（M8・M9 の DNG など）は、作るのに RAW をまるごと読むので false
     */
    suspend fun preparedWithoutWholeRaw(context: Context, t: CachedThumb): Boolean {
        if (t.kind != FileKind.RAW) return true
        val file = fileFor(context, t)
        if (file.exists() && file.length() > 0) return true
        val preview = rawPreviewThumb(context.contentResolver, t.uri)?.takeIf { it.longEdge >= LONG_SIDE } ?: return false
        write(file, preview)
        return true
    }

    fun write(file: File, bitmap: Bitmap) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        runCatching {
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            tmp.renameTo(file)
        }.onFailure { tmp.delete() }
    }

    /** 大きくなりすぎたら、長く使っていないものから消す（起動時に呼ぶ） */
    fun trim(context: Context) {
        val files = dir(context).listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= MAX_BYTES) break
            total -= f.length()
            f.delete()
        }
    }
}

/** JPEG・HEIF を、長い辺が longSide 前後になるよう縮めて読む。ImageDecoder が Exif の向きを反映する */
fun decodeStill(resolver: ContentResolver, uri: Uri, longSide: Int): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
        val w = info.size.width
        val h = info.size.height
        var sample = 1
        while (maxOf(w, h) / (sample * 2) >= longSide) sample *= 2
        decoder.setTargetSampleSize(sample)
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }

/**
 * RAW の埋め込みプレビュー JPEG のバイト列と、RAW の向き（Exif の回転、度）。見つからなければ null。
 * 見つからない形式（ORF、CR3 など）は Exif の小さなサムネイルで代える
 */
fun readRawPreview(resolver: ContentResolver, uri: Uri, leica: Boolean = false): Pair<ByteArray, Int>? =
    resolver.openFileDescriptor(uri, "r")?.use { pfd ->
        var rotation: Int? = null
        var preview = FileInputStream(pfd.fileDescriptor).channel.use { ch ->
            val src = RawPreviewExtractor.ChannelSource(ch)
            // 向きは RAW の IFD0 を先に見る（ExifInterface は DNG の向きを読まないことがある）
            rotation = RawPreviewExtractor.orientation(src)
            RawPreviewExtractor.extract(src, leica)
        }
        // ExifInterface は、見つからなかったときだけ読む。RAW では読んだところをすべてメモリに抱えるため
        // （DNG 1 枚で数十 MB。取り込んだ DNG の一覧で何枚も同時に読み、メモリが尽きて固まっていた。2026-11-23）
        if (preview == null || rotation == null) {
            val exif = runCatching { ExifInterface(pfd.fileDescriptor) }.getOrNull()
            if (preview == null) preview = exif?.thumbnailBytes
            if (rotation == null) rotation = exif?.let { ExifOrientation.degrees(it.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)) }
        }
        preview?.let { it to (rotation ?: 0) }
    }

/** RAW の向き（回す角度）。IFD0 の Orientation を先に見て、なければ ExifInterface。角度の決め方は索引と同じ（[ExifOrientation]） */
fun rawRotation(resolver: ContentResolver, uri: Uri): Int =
    runCatching {
        resolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).channel.use { RawPreviewExtractor.orientation(RawPreviewExtractor.ChannelSource(it)) }
                ?: ExifOrientation.degrees(ExifInterface(pfd.fileDescriptor).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        }
    }.getOrNull() ?: 0

/**
 * RAW を大きく表示するときに読む（ビューア、インポートの全画面表示）。長い辺が longSide 前後。
 * ふつうは埋め込みのプレビューを使う。プレビューが小さすぎる RAW（M262 の DNG は 160×120 しかない）は、
 * 端末の画像の読み込み（ImageDecoder。DNG を読める）で RAW そのものを読み、画面の大きさに縮めて使う。
 * アプリでは現像の処理を持たない（端末の標準の読み方のまま。CLAUDE.md 方針 6）。読めなければプレビューのまま。
 * 一覧のサムネイルも、プレビューが小さすぎれば RAW を読む（CachedThumbFetcher。こちらは間引いて読む）。
 * ウィジェットの絵のように小さく出すときは、メーカーノートの中のプレビューも探し（leica）、RAW を読むなら間引いて読む
 * （minDecodeLong。[decodeRawWhole] と同じ。0 は元の大きさ）
 */
fun decodeRawForView(resolver: ContentResolver, uri: Uri, longSide: Int, minDecodeLong: Int = 0, leica: Boolean = false): Bitmap {
    val preview = runCatching { decodeRawPreview(resolver, uri, longSide, leica) }.getOrNull()
    if (preview != null && rawPreviewEnough(preview.longEdge, longSide)) return preview
    return decodeRawWhole(resolver, uri, longSide, preview, minDecodeLong)
}

/** 絵の長い辺（px） */
val Bitmap.longEdge: Int get() = maxOf(width, height)

/**
 * 端末の読み込み（ImageDecoder）で RAW そのものを読み、長い辺 longSide に縮めて RAW の向きに回す。
 * 読めたら preview は捨てる。読めなければ preview を返す（それもなければ失敗）。
 * minDecodeLong が 0 なら元の大きさで読む（1 枚で 100 MB ほど。24MP）。0 より大きければ、長い辺がそれを下回らない
 * ところまで 1/2 ずつ間引いて読む（M262 の DNG で、元の大きさは約 2.8 秒、1/4 は約 0.6 秒。2026-11-23 に実機で測った）
 */
fun decodeRawWhole(resolver: ContentResolver, uri: Uri, longSide: Int, preview: Bitmap?, minDecodeLong: Int = 0): Bitmap {
    // 端末の読み込みに小さい大きさを頼むと、RAW を間引いてから色を作るため、細かい模様に色のにじみやギザギザが出る
    // （看板の文字のふちが虹色になっていた。2026-11-14）。大きく見せるときは元の大きさで読んでから、なめらかに縮める。
    // サムネイル（512px）は、間引いて読んでから縮めても、元の大きさから縮めたものと見分けがつかなかった
    val full = runCatching { decodeRawPixels(resolver, uri) { long -> rawSampleSize(long, minDecodeLong) } }.getOrNull()?.let { shrinkSmooth(it, longSide) }?.let { orientRaw(resolver, uri, it, preview) }
    if (full != null) {
        preview?.recycle()
        return full
    }
    return preview ?: throw IOException("RAW を読めない: $uri")
}

/** RAW を読むときの間引き（1/2 のべき乗）。長い辺が minDecodeLong を下回らないところまで。minDecodeLong が 0 なら 1（元の大きさ） */
internal fun rawSampleSize(longEdge: Int, minDecodeLong: Int): Int {
    if (minDecodeLong <= 0) return 1
    var sample = 1
    while (longEdge / (sample * 2) >= minDecodeLong) sample *= 2
    return sample
}

/** ImageDecoder で読んだ RAW を、RAW の向きに回す（回す角度の決め方は [rawTurn]。編集の書き出しと同じ） */
private fun orientRaw(resolver: ContentResolver, uri: Uri, bitmap: Bitmap, preview: Bitmap?): Bitmap =
    turned(bitmap, rawTurn(rawRotation(resolver, uri), preview?.let { it.width > it.height }, bitmap.width > bitmap.height))

/**
 * 長い辺が longSide になるよう、なめらかに縮める（元の絵は捨てる）。ちょうど半分ずつ縮めてから最後に端数を縮める。
 * 一度に大きく縮めると、線形補間では間の画素を飛ばしてギザギザが出るため
 */
private fun shrinkSmooth(bitmap: Bitmap, longSide: Int): Bitmap {
    var b = bitmap
    if (longSide <= 0) return b
    while (maxOf(b.width, b.height) / 2 >= longSide) {
        val half = Bitmap.createScaledBitmap(b, (b.width / 2).coerceAtLeast(1), (b.height / 2).coerceAtLeast(1), true)
        if (half !== b) b.recycle()
        b = half
    }
    val long = maxOf(b.width, b.height)
    if (long <= longSide) return b
    val k = longSide.toFloat() / long
    val out = Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
    if (out !== b) b.recycle()
    return out
}

/**
 * RAW の埋め込みプレビューを、長い辺が longSide 前後になるよう縮めて読み、RAW の向き（Exif）に回す。
 * プレビュー JPEG 自体には向きが入っていないことが多いため、RAW 側の値を使う。longSide が 0 なら縮めない。
 */
fun decodeRawPreview(resolver: ContentResolver, uri: Uri, longSide: Int, leica: Boolean = false): Bitmap {
    val (bytes, rotation) = readRawPreview(resolver, uri, leica) ?: throw IOException("RAW のプレビューが見つからない: $uri")

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    if (longSide > 0) while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= longSide) sample *= 2
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: throw IOException("RAW のプレビューを読めない: $uri")
    return if (rotation == 0) decoded else {
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
    }
}
