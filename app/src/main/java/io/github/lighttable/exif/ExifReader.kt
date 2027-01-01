package io.github.lighttable.exif

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.FileInputStream

/**
 * 読み取りの決まりを変えたら上げる。上がると、全写真の Exif を読み直す。
 * 3：RAW の向き（Orientation）を読む。MediaStore は DNG の向きを持たず、ExifInterface も読めないことがあるので、IFD0 から読む（2026-11-10）
 * 4：撮った場所（GPS の緯度・経度）を読む。地図のタブに並べる（SPEC 8.7。2026-11-20）
 * 5：ImageUniqueID を読む。別フォルダの現像済みを束ねるのに使う（SPEC 3.4）
 * 6：現像の元のファイル名（XMP の crs:RawFileName）と、作られた日時（DateTime）を読む。ショットの束ねと表紙の順に使う（SPEC 3.4）
 * 7：撮影日時の時計の時刻（時差なし。takenClock）を読む。撮影日時の時差は対になる欄からだけ読む（E-7）。
 *    Exif に撮影日時がない写真は撮影日時を空にする（一覧の最後にまとめる。G-16。2026-12-07）
 * 8：FNumber がなければ ApertureValue（カメラが推した絞り）を使う（2026-12-09）
 * 9：編集の書き出しの DateTime が保存した時刻なら、撮影日時に使わない（K-6。2026-12-25）
 */
const val ExifReaderVersion = 9

/**
 * ファイルから Exif を読む（androidx.exifinterface）。JPEG・HEIF・DNG・RAF・CR2・NEF・ARW などに対応。
 * CR3 など読めない形式や、読めないファイルは null。
 * 位置は、ほかのアプリのファイルでは伏せられている（0 で埋まる）。写真の位置を読む権限（ACCESS_MEDIA_LOCATION）があれば、
 * MediaStore の写真は伏せない元のファイル（setRequireOriginal）を開いて読む。権限がなければ、位置のない写真になる（SPEC 8.7）
 */
class ExifReader(
    private val resolver: ContentResolver,
    /** 写真の位置を読む権限があるか（MediaPermission.canReadLocation）。読むたびに確かめる（あとで許可・取り消しされるため） */
    private val canReadLocation: () -> Boolean = { false },
) {

    /** 今、写真の位置を読めるか */
    val locationReadable: Boolean get() = canReadLocation()

    /** @param savedAt アプリの編集の書き出しなら、保存した時刻（ExifParser.parse） */
    fun read(uri: Uri, savedAt: Long? = null): ExifData? = runCatching {
        open(uri)?.use { pfd ->
            // TIFF 系の RAW は、向きを IFD0 から読む（ExifInterface は DNG の向きを読まないことがある）。JPEG などは null
            val tiffOrientation = runCatching {
                FileInputStream(pfd.fileDescriptor).channel.use { RawPreviewExtractor.orientation(RawPreviewExtractor.ChannelSource(it)) }
            }.getOrNull()
            val exif = ExifInterface(pfd.fileDescriptor)
            // XMP（JPEG の APP1 など）。現像の書き出しなら、元のファイル名（crs:RawFileName）が入っている
            val xmp = runCatching { exif.getAttributeBytes(ExifInterface.TAG_XMP)?.toString(Charsets.UTF_8) }.getOrNull()
            ExifParser.parse({ tag -> exif.getAttribute(tag) }, xmp = xmp, savedAt = savedAt).let { e -> tiffOrientation?.let { e.copy(orientation = it) } ?: e }
        }
    }.getOrNull()

    /** 位置を読めるなら、伏せない元のファイルを開く。開けなければ（権限の取り消しなど）ふつうに開く */
    private fun open(uri: Uri): ParcelFileDescriptor? {
        if (uri.authority == MediaStore.AUTHORITY && canReadLocation()) {
            runCatching { resolver.openFileDescriptor(MediaStore.setRequireOriginal(uri), "r") }.getOrNull()?.let { return it }
        }
        return resolver.openFileDescriptor(uri, "r")
    }
}
