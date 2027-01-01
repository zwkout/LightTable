package io.github.lighttable.importer.sd

import android.content.ContentResolver
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import androidx.exifinterface.media.ExifInterface
import io.github.lighttable.exif.ExifParser
import io.github.lighttable.exif.FileKind

/** SD 上の 1 ファイル */
data class SdFile(
    val uri: Uri,
    val name: String,
    /** ツリーのルートからの場所（例：100LEICA/L1004120.DNG） */
    val path: String,
    val mimeType: String?,
    /** 大きさ。提供元が返さなければ 0（大きさの分かる 0 バイトのファイルは一覧に出さないので、0 は「分からない」） */
    val sizeBytes: Long,
    /** ファイルの更新日時（ミリ秒）。撮影日時が読めないときに使う */
    val lastModified: Long,
) {
    val kind: FileKind get() = FileKind.of(name, mimeType)

    /** ツリーのルートからのフォルダ（例：100LEICA）。RAW+JPG の組は、この中でまとめる */
    val folder: String get() = path.substringBeforeLast('/', "")
}

/** ファイルから読んだ、撮影日時と機種（ないこともある） */
/**
 * 取り込み元のファイルの撮影情報。takenClock は Exif の時計の日時（時差なし）を UTC とみなしたミリ秒（PhotoEntity.takenClock と同じ。
 * インポートの日付の区切りと全画面表示の日時を、撮った所の時刻で出すのに使う。G-18）
 */
data class SdMeta(val takenAt: Long?, val cameraKey: String?, val durationMs: Long? = null, val takenClock: Long? = null) {
    companion object {
        /** 何も読めなかった（撮影情報のないファイルか、読む途中でカードを抜いた） */
        val EMPTY = SdMeta(null, null)
    }
}

/** 取り込み元のファイルを集め、撮影情報を読む（SdScanner。テストでは作り物に差し替える） */
interface SourceScanner {
    /** ファイルを集める。読めなければ例外 */
    fun scan(tree: Uri, onFound: (Int) -> Unit): List<SdFile>

    /** 撮影日時と機種を読む。読めなければ空 */
    fun readMeta(file: SdFile): SdMeta
}

/** SD のツリーをたどって写真と動画を集め、撮影情報を読む。SD 側のファイルは読むだけ */
class SdScanner(private val resolver: ContentResolver) : SourceScanner {

    override fun scan(tree: Uri, onFound: (Int) -> Unit): List<SdFile> {
        val out = ArrayList<SdFile>()
        walk(tree, DocumentsContract.getTreeDocumentId(tree), "", out, depth = 0, onFound)
        return out
    }

    private fun walk(tree: Uri, docId: String, prefix: String, out: MutableList<SdFile>, depth: Int, onFound: (Int) -> Unit) {
        if (depth > MAX_DEPTH) return
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val dirs = ArrayList<Pair<String, String>>()
        // いちばん上のフォルダが読めない（カードを抜いた、提供元が応答しない）ときは、0 件ではなく失敗にする
        val cursor = resolver.query(children, projection, null, null, null)
            ?: if (depth == 0) throw IllegalStateException("読めない: $tree") else return
        cursor.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                if (name.startsWith('.')) continue // 隠しファイル・カメラの管理用
                val mime = c.getString(2)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    dirs += id to "$prefix$name/"
                } else {
                    val size = if (c.isNull(3)) null else c.getLong(3)
                    if (!isImportable(name, mime, size)) continue
                    out += SdFile(DocumentsContract.buildDocumentUriUsingTree(tree, id), name, prefix + name, mime, size ?: 0L, c.getLong(4))
                    if (out.size % 50 == 0) onFound(out.size)
                }
            }
        }
        dirs.sortedBy { it.second }.forEach { (id, p) -> walk(tree, id, p, out, depth + 1, onFound) }
    }

    /** 撮影日時と機種を読む。静止画は Exif、動画は MediaMetadataRetriever。読めなければ空 */
    override fun readMeta(file: SdFile): SdMeta = runCatching {
        if (file.kind == FileKind.VIDEO) readVideo(file) else readStill(file)
    }.getOrDefault(SdMeta(null, null))

    private fun readStill(file: SdFile): SdMeta =
        resolver.openFileDescriptor(file.uri, "r")?.use { pfd ->
            val exif = ExifInterface(pfd.fileDescriptor)
            val e = ExifParser.parse({ exif.getAttribute(it) })
            SdMeta(e.takenAt, e.cameraKey, takenClock = e.takenClock)
        } ?: SdMeta(null, null)

    private fun readVideo(file: SdFile): SdMeta {
        val r = MediaMetadataRetriever()
        return try {
            resolver.openFileDescriptor(file.uri, "r")?.use { pfd ->
                r.setDataSource(pfd.fileDescriptor)
                SdMeta(null, null, r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull())
            } ?: SdMeta(null, null)
        } finally {
            r.release()
        }
    }

    companion object {
        private const val MAX_DEPTH = 6

        /**
         * 取り込みの一覧に出すファイルか。写真・動画の形式で、中身があるもの。
         * 0 バイトのファイル（書きかけ・壊れたもの）は出さない。大きさが分からない（null）ときは出す
         */
        fun isImportable(name: String, mimeType: String?, sizeBytes: Long?): Boolean =
            FileKind.of(name, mimeType) != FileKind.OTHER && (sizeBytes == null || sizeBytes > 0)
    }
}
