package io.github.lighttable.geo

import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.system.Os
import android.system.OsConstants
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import io.github.lighttable.exif.FileKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 写真のファイルに位置を書く（SPEC 8.3、docs/spike-geotag.md）。
 * - JPEG：androidx.exifinterface で GPS の欄を書く。Exif が縮んだぶん元の末尾が残らないよう、書き終えた位置で切り詰める
 * - TIFF 系の RAW：RawGpsWriter（中のデータは動かさない）
 * - そのほか（HEIF、RAF・CR3、動画など）は書かない
 * すでに位置が入っている写真には書かない。GPS の日時には撮影時刻（UTC）を書く。
 *
 * journal を渡すと、書き換える前に元を退避し、書き終えたら消す（棚卸し E-1）。途中でアプリが終わっても、
 * 次の起動の [recover] で元に戻す。取り込みのコピー（書きかけのまま公開する前）は、落ちたらコピーごと消して入れ直すので渡さない。
 */
class GeoWriter(private val resolver: ContentResolver, private val journal: GeoJournal? = null) {

    /**
     * NoPermission：書く許可がない（ほかのアプリの写真で、端末の確認 createWriteRequest を取っていない。
     * 強制停止や再起動のあとのやり直しで起きる。E-19）
     */
    enum class Result { Written, AlreadyHas, Unsupported, Failed, NoPermission }

    /** 書き込みと書き戻しを 1 つずつにする（書いている最中の退避を、起動時の書き戻しが拾わないように） */
    private val lock = Any()

    fun write(uri: Uri, fileName: String, lat: Double, lon: Double, takenAt: Long?): Result = try {
        synchronized(lock) {
            resolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                val target = FdTarget(pfd)
                val guard = journal?.guard(target, uri.toString())
                try {
                    when (FileKind.of(fileName)) {
                        FileKind.JPEG -> writeJpeg(pfd, target, guard, lat, lon, takenAt)
                        FileKind.RAW -> writeRaw(target, guard, lat, lon, takenAt)
                        else -> Result.Unsupported
                    }.also { guard?.finish() }
                } catch (e: Exception) {
                    // 書きかけを元に戻す。戻せなければ退避を残し、次の起動で戻す
                    runCatching { guard?.rollback() }.onFailure { Log.w(TAG, "元に戻せない（次の起動で戻す）: $fileName", it) }
                    throw e
                }
            } ?: Result.Failed
        }
    } catch (e: SecurityException) {
        // 開くところで断られた（RecoverableSecurityException も含む）。書きかけはないので、退避もない
        Log.w(TAG, "書く許可がない: $fileName", e)
        Result.NoPermission
    } catch (e: Exception) {
        Log.w(TAG, "位置を書けない: $fileName", e)
        Result.Failed
    }

    /**
     * 書く許可がなくて書き戻せない写真（ほかのアプリの写真で、強制停止や再起動で許可が消えたもの）。[recover] のたびに決め直す。
     * 空でないあいだ、ライブラリにお知らせを出し、押すと端末の確認（createWriteRequest）を出して書き戻す（2026-12-08 に利用者が決めた。E-1）
     */
    private val _needsPermission = MutableStateFlow<List<Uri>>(emptyList())
    val needsPermission: StateFlow<List<Uri>> = _needsPermission

    /** 書いている途中で終わった写真を、退避から元に戻す（起動したときと、書く許可を取り直したときに、裏のスレッドで呼ぶ） */
    fun recover() {
        val j = journal ?: return
        val outcomes = synchronized(lock) {
            j.recover { key -> FdTarget(resolver.openFileDescriptor(Uri.parse(key), "rw") ?: throw IOException("開けない: $key")) }
        }
        outcomes.forEach { Log.i(TAG, "位置の書きかけ: $it") }
        _needsPermission.value = GeoJournal.needsPermission(outcomes).map(Uri::parse)
    }

    /**
     * ほかのアプリのファイル（書く前に端末の確認 createWriteRequest が要るもの）。MediaStore の URI だけを渡す。
     * 持ち主はまとめて裏のスレッドで引く（E-13）。引けないファイルは、ほかのアプリのものとみる
     */
    suspend fun foreign(uris: List<Uri>, packageName: String): List<Uri> = withContext(Dispatchers.IO) {
        GeoBatch.foreign(uris, id = { runCatching { ContentUris.parseId(it) }.getOrDefault(-1L) }, packageName = packageName) { ids ->
            runCatching {
                val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val selection = "${MediaStore.MediaColumns._ID} IN (${ids.joinToString(",") { "?" }})"
                resolver.query(files, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.OWNER_PACKAGE_NAME), selection, ids.map(Long::toString).toTypedArray(), null)?.use { c ->
                    buildMap { while (c.moveToNext()) put(c.getLong(0), c.getString(1)) }
                }
            }.getOrNull().orEmpty()
        }
    }

    private fun writeJpeg(pfd: ParcelFileDescriptor, target: FdTarget, guard: GeoJournal.Guard?, lat: Double, lon: Double, takenAt: Long?): Result {
        val fd = pfd.fileDescriptor
        val exif = ExifInterface(fd)
        if (exif.latLong?.let { (a, b) -> a != 0.0 || b != 0.0 } == true) return Result.AlreadyHas
        exif.setLatLong(lat, lon)
        takenAt?.let { t ->
            val utc = Instant.ofEpochMilli(t).atOffset(ZoneOffset.UTC)
            exif.setAttribute(ExifInterface.TAG_GPS_DATESTAMP, utc.format(DATE))
            exif.setAttribute(ExifInterface.TAG_GPS_TIMESTAMP, utc.format(TIME))
        }
        // saveAttributes はファイルを頭から書き直すので、まるごと退避する
        guard?.protect(0, target.size())
        Os.lseek(fd, 0, OsConstants.SEEK_SET)
        exif.saveAttributes()
        // "rw" では切り詰められないので、書き終えた位置で切る（docs/spike-geotag.md 1 章）
        Os.ftruncate(fd, Os.lseek(fd, 0, OsConstants.SEEK_CUR))
        return Result.Written
    }

    private fun writeRaw(target: FdTarget, guard: GeoJournal.Guard?, lat: Double, lon: Double, takenAt: Long?): Result {
        val io = object : RawGpsWriter.Io {
            override fun size() = target.size()
            override fun read(pos: Long, n: Int) = target.read(pos, n)
            override fun write(pos: Long, bytes: ByteArray) = guard?.write(pos, bytes) ?: target.write(pos, bytes)
        }
        return when (RawGpsWriter.write(io, lat, lon, takenAt?.let(Instant::ofEpochMilli))) {
            is RawGpsWriter.Result.InPlace, is RawGpsWriter.Result.Appended -> Result.Written
            RawGpsWriter.Result.AlreadyHas -> Result.AlreadyHas
            is RawGpsWriter.Result.Unsupported -> Result.Unsupported
        }
    }

    /** 開いたファイルの、位置を指定した読み書き */
    private class FdTarget(private val pfd: ParcelFileDescriptor) : GeoJournal.Target {
        private val fd get() = pfd.fileDescriptor
        override fun size() = Os.fstat(fd).st_size
        override fun read(pos: Long, n: Int) = ByteArray(n).also { b ->
            var done = 0
            while (done < n) {
                val k = Os.pread(fd, b, done, n - done, pos + done)
                if (k <= 0) throw IOException("読めない")
                done += k
            }
        }
        override fun write(pos: Long, bytes: ByteArray) {
            var done = 0
            while (done < bytes.size) {
                val k = Os.pwrite(fd, bytes, done, bytes.size - done, pos + done)
                if (k <= 0) throw IOException("書けない")
                done += k
            }
        }
        override fun truncate(size: Long) = Os.ftruncate(fd, size)
        override fun sync() = Os.fsync(fd)
        override fun close() = pfd.close()
    }

    private companion object {
        const val TAG = "LtGeo"
        val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy:MM:dd")
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    }
}
