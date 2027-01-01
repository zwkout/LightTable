package io.github.lighttable.data.media

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.exif.FileKind
import io.github.lighttable.exif.RawPairing

/** MediaStore の 1 行（写真か動画） */
data class MediaRow(
    val id: Long,
    val bucketId: Long,
    val relativePath: String,
    val fileName: String,
    val mimeType: String?,
    val mediaKind: MediaKind,
    val sizeBytes: Long,
    /** ミリ秒。MediaStore が Exif などから決めたもの。ないこともある */
    val dateTaken: Long?,
    /** 秒 */
    val dateModified: Long,
    val generation: Long,
    val width: Int,
    val height: Int,
    val orientation: Int,
    val durationMs: Long?,
)

/** 端末内のフォルダ（「フォルダを表示」の一覧） */
data class DeviceFolder(
    val bucketId: Long,
    val relativePath: String,
    val count: Int,
    val latestTaken: Long?,
) {
    val folderName: String get() = relativePath.trimEnd('/').substringAfterLast('/')
}

/** MediaStore を読む口。テストで差し替えられるように interface にする */
interface MediaSource {
    fun currentGeneration(): Long
    fun listFolders(): List<DeviceFolder>
    fun queryFolder(relativePath: String): List<MediaRow>

    /** フォルダの新しい順に limit 件（登録前のフォルダのサムネイル列） */
    fun folderHead(relativePath: String, limit: Int): List<MediaRow>

    /** MediaStore の id で引く（どのフォルダにあっても）。ないものは返さない。登録フォルダの名前の変更を察知するのに使う */
    fun queryByIds(ids: Collection<Long>): List<MediaRow> = emptyList()

    /**
     * 大文字と小文字だけが違う綴りのフォルダの写真（端末のフォルダは大文字と小文字を区別しないので、そのフォルダは 1 つしかない）。
     * 行の relativePath が端末の綴り。登録したフォルダが空のときに、綴りの違いを見つけるのに使う（C-17）
     */
    fun queryFolderIgnoringCase(relativePath: String): List<MediaRow> = emptyList()
}

/** 端末の MediaStore（内部共有ストレージだけ。SD やカードリーダーは対象にしない） */
class MediaStoreSource(private val context: Context) : MediaSource {

    private val volume = MediaStore.VOLUME_EXTERNAL_PRIMARY
    private val files: Uri = MediaStore.Files.getContentUri(volume)
    private val mediaTypes = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (" +
        "${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}, ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO})"

    override fun currentGeneration(): Long = MediaStore.getGeneration(context, volume)

    /** フォルダごとの枚数。RAW+JPG は 1 枚と数える（ライブラリの数え方と同じ） */
    override fun listFolders(): List<DeviceFolder> {
        val projection = arrayOf(
            MediaStore.MediaColumns.BUCKET_ID,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
        )
        class Acc(val bucketId: Long) {
            val items = ArrayList<RawPairing.Item<Int>>()
            var latest: Long? = null
        }
        val acc = LinkedHashMap<String, Acc>()
        context.contentResolver.query(files, projection, mediaTypes, null, null)?.use { c ->
            while (c.moveToNext()) {
                val path = c.getString(1) ?: continue
                val a = acc.getOrPut(path) { Acc(c.getLong(0)) }
                val name = c.getString(3) ?: ""
                a.items += RawPairing.Item(a.items.size, name, FileKind.of(name, c.getString(4)))
                if (!c.isNull(2)) a.latest = maxOf(a.latest ?: 0, c.getLong(2)).takeIf { it > 0 }
            }
        }
        return acc.map { (path, a) ->
            DeviceFolder(a.bucketId, path, RawPairing.pair(a.items).values.count { it.isPrimary }, a.latest)
        }
    }

    override fun queryFolder(relativePath: String): List<MediaRow> = query(relativePath, limit = null)

    override fun folderHead(relativePath: String, limit: Int): List<MediaRow> = query(relativePath, limit)

    override fun queryByIds(ids: Collection<Long>): List<MediaRow> = ids.distinct().chunked(ID_CHUNK).flatMap { chunk ->
        val args = Bundle().apply {
            putString(
                ContentResolver.QUERY_ARG_SQL_SELECTION,
                "$mediaTypes AND ${MediaStore.MediaColumns._ID} IN (${chunk.joinToString(",") { "?" }})",
            )
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, chunk.map { it.toString() }.toTypedArray())
        }
        read(args)
    }

    override fun queryFolderIgnoringCase(relativePath: String): List<MediaRow> {
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "$mediaTypes AND ${MediaStore.MediaColumns.RELATIVE_PATH} $LIKE_EXACT")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(likeExact(relativePath)))
        }
        return read(args).filter { it.relativePath.equals(relativePath, ignoreCase = true) }
    }

    private fun query(relativePath: String, limit: Int?): List<MediaRow> {
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "$mediaTypes AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(relativePath))
            if (limit != null) {
                putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_MODIFIED))
                putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
                putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
            }
        }
        return read(args)
    }

    private fun read(args: Bundle): List<MediaRow> {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.BUCKET_ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.GENERATION_MODIFIED,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.ORIENTATION,
            MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.RELATIVE_PATH,
        )
        val out = ArrayList<MediaRow>()
        context.contentResolver.query(files, projection, args, null)?.use { c ->
            while (c.moveToNext()) {
                val type = c.getInt(4)
                out += MediaRow(
                    id = c.getLong(0),
                    bucketId = c.getLong(1),
                    relativePath = c.getString(13) ?: continue,
                    fileName = c.getString(2) ?: continue,
                    mimeType = c.getString(3),
                    mediaKind = if (type == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) MediaKind.Video else MediaKind.Image,
                    sizeBytes = c.getLong(5),
                    dateTaken = if (c.isNull(6)) null else c.getLong(6).takeIf { it > 0 },
                    dateModified = c.getLong(7),
                    generation = c.getLong(8),
                    width = c.getInt(9),
                    height = c.getInt(10),
                    orientation = c.getInt(11),
                    durationMs = if (c.isNull(12)) null else c.getLong(12),
                )
            }
        }
        return out
    }

    companion object {
        /** 列が引数と、大文字と小文字を区別せずに一致する（引数は [likeExact] で作る）。フォルダの綴りの違いを見るのに使う（C-17） */
        const val LIKE_EXACT = "LIKE ? ESCAPE '\\'"

        /** LIKE で、そのままの文字として比べる形（`_`・`%` を文字として扱う。フォルダの名前には `_` がよくある） */
        fun likeExact(text: String): String = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

        /** id で引くときに、1 回の問い合わせに入れる数（SQLite の変数の上限より小さく） */
        private const val ID_CHUNK = 500

        /** 写真・動画の content URI */
        fun contentUri(mediaKind: MediaKind, mediaStoreId: Long): Uri {
            val base = when (mediaKind) {
                MediaKind.Image -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                MediaKind.Video -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            return ContentUris.withAppendedId(base, mediaStoreId)
        }
    }
}
