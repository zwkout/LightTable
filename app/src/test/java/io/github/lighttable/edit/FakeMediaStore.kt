package io.github.lighttable.edit

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.media.DeviceFolder
import io.github.lighttable.data.media.MediaRow
import io.github.lighttable.data.media.MediaSource
import java.io.File
import java.nio.file.Files

/**
 * 編集のテストに使う、ファイルを本当に読み書きする作り物の MediaStore。
 * 行はメモリに、中身は一時フォルダのファイルに持つ。同じフォルダに同じ名前があると、MediaStore と同じく `名前 (1).jpg` に変える。
 */
class FakeMediaStore : ContentProvider() {

    data class Row(val path: String, var name: String, var pending: Boolean, val takenAt: Long?)

    val dir: File = Files.createTempDirectory("fake-media").toFile()
    val rows = LinkedHashMap<Long, Row>()
    private var nextId = 1L
    var generation = 1L
        private set

    /** 索引の読み取りを失敗させる */
    var failIndex = false

    /** 一覧（query）に出さない名前。名前を決めたときに見えなかったファイル（C-10） */
    val hiddenNames = HashSet<String>()

    fun file(id: Long) = File(dir, id.toString())

    /** フォルダにファイルを置く（ほかのアプリやカメラが置いたもの） */
    fun put(path: String, name: String, bytes: ByteArray, takenAt: Long? = null): Long {
        val id = nextId++
        rows[id] = Row(path, name, pending = false, takenAt = takenAt)
        file(id).writeBytes(bytes)
        generation++
        return id
    }

    override fun onCreate() = true

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        val v = values ?: return null
        val path = v.getAsString(MediaStore.MediaColumns.RELATIVE_PATH) ?: return null
        val wanted = v.getAsString(MediaStore.MediaColumns.DISPLAY_NAME) ?: return null
        // 本物と同じく、画像は DCIM と Pictures の中にしか入れられない（C-6）
        val primary = path.substringBefore('/')
        if (IMAGE_DIRS.none { it.equals(primary, ignoreCase = true) }) {
            throw IllegalArgumentException("Primary directory $primary not allowed for $uri; allowed directories are $IMAGE_DIRS")
        }
        // 本物と同じく、大文字と小文字だけが違うフォルダがあればそこに入る（/sdcard は区別しない。C-17）
        val folder = rows.values.firstOrNull { it.path.equals(path, ignoreCase = true) }?.path ?: path
        val id = nextId++
        rows[id] = Row(folder, uniqueName(folder, wanted), v.getAsInteger(MediaStore.MediaColumns.IS_PENDING) == 1, v.getAsLong(MediaStore.MediaColumns.DATE_TAKEN))
        file(id).createNewFile()
        generation++
        return ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), id)
    }

    private fun uniqueName(path: String, wanted: String, except: Long? = null): String {
        val taken = rows.filter { it.key != except && it.value.path == path }.map { it.value.name.lowercase() }.toSet()
        if (wanted.lowercase() !in taken) return wanted
        val stem = wanted.substringBeforeLast('.')
        val ext = wanted.substringAfterLast('.', "")
        var n = 1
        while ("$stem ($n).$ext".lowercase() in taken) n++
        return "$stem ($n).$ext"
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
        val id = ContentUris.parseId(uri)
        val row = rows[id] ?: return 0
        values?.getAsInteger(MediaStore.MediaColumns.IS_PENDING)?.let { row.pending = it == 1 }
        values?.getAsString(MediaStore.MediaColumns.DISPLAY_NAME)?.let { row.name = uniqueName(row.path, it, except = id) }
        generation++
        return 1
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        val id = ContentUris.parseId(uri)
        rows.remove(id) ?: return 0
        file(id).delete()
        generation++
        return 1
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val cols = projection ?: arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)
        val c = MatrixCursor(cols)
        val id = runCatching { ContentUris.parseId(uri) }.getOrDefault(-1L)
        val picked = when {
            id >= 0 -> listOfNotNull(rows[id]?.let { id to it })
            // LIKE（エスケープを外し、大文字と小文字を区別しない）と = の両方に応える
            selection?.contains(" LIKE ") == true -> rows.filter { r -> r.value.path.equals(unlike(selectionArgs!![0]), ignoreCase = true) }
                .filter { it.value.name !in hiddenNames }.map { it.key to it.value }
            else -> rows.filter { r -> selectionArgs.isNullOrEmpty() || r.value.path == selectionArgs[0] }
                .filter { it.value.name !in hiddenNames }.map { it.key to it.value }
        }
        for ((rid, r) in picked) {
            c.addRow(cols.map<String, Any?> { col ->
                when (col) {
                    MediaStore.MediaColumns._ID -> rid
                    MediaStore.MediaColumns.DISPLAY_NAME -> r.name
                    MediaStore.MediaColumns.RELATIVE_PATH -> r.path
                    MediaStore.MediaColumns.SIZE -> file(rid).length()
                    else -> null
                }
            }.toTypedArray())
        }
        return c
    }

    private fun unlike(pattern: String) = pattern.replace("\\%", "%").replace("\\_", "_").replace("\\\\", "\\")

    override fun getType(uri: Uri): String = "image/jpeg"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val f = file(ContentUris.parseId(uri))
        if (!f.exists()) throw java.io.FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode))
    }

    /** 索引から見た MediaStore（書き込み中の行は出さない） */
    inner class Source : MediaSource {
        override fun currentGeneration() = generation
        override fun listFolders() = rows.values.map { it.path }.distinct().map { DeviceFolder(it.hashCode().toLong(), it, 0, null) }
        override fun queryFolder(relativePath: String): List<MediaRow> = if (failIndex) throw IllegalStateException("索引を読めない") else rows.filter { it.value.path == relativePath && !it.value.pending }.map { (id, r) -> row(id, r) }
        override fun queryFolderIgnoringCase(relativePath: String) = rows.filter { it.value.path.equals(relativePath, ignoreCase = true) && !it.value.pending }.map { (id, r) -> row(id, r) }
        override fun folderHead(relativePath: String, limit: Int) = queryFolder(relativePath).take(limit)
        override fun queryByIds(ids: Collection<Long>) = rows.filter { it.key in ids && !it.value.pending }.map { (id, r) -> row(id, r) }

        private fun row(id: Long, r: Row) =
            MediaRow(id, r.path.hashCode().toLong(), r.path, r.name, if (r.name.endsWith(".png", ignoreCase = true)) "image/png" else "image/jpeg", MediaKind.Image, file(id).length(), r.takenAt, file(id).lastModified() / 1000, generation, 0, 0, 0, null)
    }

    private companion object {
        val IMAGE_DIRS = listOf("DCIM", "Pictures")
    }
}
