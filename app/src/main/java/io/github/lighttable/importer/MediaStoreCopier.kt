package io.github.lighttable.importer

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import io.github.lighttable.data.db.ImportItemEntity
import io.github.lighttable.exif.FileKind
import io.github.lighttable.geo.GeoWriter

/**
 * 取り込み先のフォルダへ、MediaStore 経由でファイルをコピーする（docs/spike-m1.md）。
 * 書き込み中は IS_PENDING で隠し、書き終えたらサイズを照合してから公開する。
 * 位置を渡されたら、照合のあと、公開する前にコピーへ書く（SPEC 8.3）。書けなくても取り込みは続ける。
 * SD 側のファイルは読むだけで、消したり変えたりはしない。
 */
class MediaStoreCopier(
    private val resolver: ContentResolver,
    /** このアプリのパッケージ名（自分が作ったファイルを探すのに使う） */
    private val packageName: String,
    private val geo: GeoWriter = GeoWriter(resolver),
) : ImportCopier {

    sealed interface Result {
        data class Done(val mediaStoreId: Long, val actualName: String, val geoWritten: Boolean = false) : Result
        data class Failed(val reason: String) : Result
    }

    override fun copy(item: ImportItemEntity, relativePath: String): Result {
        val position = item.latitude?.let { lat -> item.longitude?.let { lon -> lat to lon } }
        return copy(Uri.parse(item.sourceUri), item.destFileName, item.mimeType, item.sizeBytes, relativePath, item.takenAt, position)
    }

    /**
     * 取り込み先のフォルダにある、このアプリが作ったファイル（書きかけ IS_PENDING=1 も含む）。
     * 書きかけは、作ったアプリにしか見えない（MATCH_INCLUDE）
     */
    override fun ownFiles(relativePath: String): List<DestFile> {
        val args = Bundle().apply {
            putString(
                ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?",
            )
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(relativePath, packageName))
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        }
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.IS_PENDING,
            MediaStore.MediaColumns.DATE_ADDED,
        )
        return runCatching {
            resolver.query(files, projection, args, null)?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val name = c.getString(1) ?: continue
                        add(DestFile(c.getLong(0), name, c.getLong(2), c.getInt(3) != 0, c.getLong(4)))
                    }
                }
            }
        }.getOrNull().orEmpty()
    }

    override fun delete(mediaStoreId: Long): Boolean =
        runCatching { resolver.delete(ContentUris.withAppendedId(files, mediaStoreId), null, null) > 0 }.getOrDefault(false)

    private val files: Uri get() = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    fun copy(source: Uri, destName: String, mimeType: String?, expectedSize: Long, relativePath: String, takenAt: Long?, position: Pair<Double, Double>? = null): Result {
        val mime = mimeFor(destName, mimeType) ?: return Result.Failed("MIME が分からない")
        val video = mime.startsWith("video/")
        val collection = if (video) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, destName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            if (takenAt != null) put(MediaStore.MediaColumns.DATE_TAKEN, takenAt)
        }
        val uri = try {
            resolver.insert(collection, values)
        } catch (e: Exception) {
            return Result.Failed("登録できない：${e.message}")
        } ?: return Result.Failed("登録できない")

        return try {
            val written = resolver.openOutputStream(uri)!!.use { out ->
                resolver.openInputStream(source)!!.use { it.copyTo(out, BUFFER) }
            }
            if (!sizeMatches(written, expectedSize)) error("サイズが合わない（$written / $expectedSize）")
            // 位置を書くとサイズが変わる（JPEG は数 KB 縮み、RAW は少し増えることがある）
            val geoWritten = position != null && geo.write(uri, destName, position.first, position.second, takenAt) == GeoWriter.Result.Written
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            val actual = resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) to c.getLong(1) else null
            }
            if (actual != null && !geoWritten && !sizeMatches(actual.second, expectedSize)) error("登録後のサイズが合わない")
            Result.Done(uri.lastPathSegment!!.toLong(), actual?.first ?: destName, geoWritten)
        } catch (e: Exception) {
            // 書きかけのファイルは残さない（自分が作った行だけを消す）
            runCatching { resolver.delete(uri, null, null) }
            Result.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /** 拡張子から MIME を決める。MediaStore が受け付けない RAW（CR3 など）は null */
    private fun mimeFor(name: String, sourceMime: String?): String? {
        if (!FileKind.isMediaStoreImportable(name)) return null
        val ext = FileKind.extensionOf(name)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: sourceMime?.takeIf { it.startsWith("image/") || it.startsWith("video/") }
    }

    companion object {
        private const val BUFFER = 1 shl 20

        /**
         * コピーした大きさが、元の大きさと合うか。元の大きさが分からない（0）ときは照合しない（A-5）。
         * SAF が大きさを返さないファイルは、一覧で大きさ 0 になる（SdScanner）。大きさの分かる 0 バイトのファイルは一覧に出さないので、
         * 0 が本当に空のファイルのことはない
         */
        fun sizeMatches(written: Long, expected: Long): Boolean = expected == 0L || written == expected
    }
}
