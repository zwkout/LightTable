package io.github.lighttable.debug

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.system.Os
import android.system.OsConstants
import androidx.exifinterface.media.ExifInterface
import io.github.lighttable.geo.RawGpsWriter
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 位置情報の書き込み（SPEC 8.3）の検証。デバッグビルドだけ。試すファイルは Pictures/LtGeoTest/ に作ったコピーに限る。
 *
 *   geoCopy  --es name L1004190.JPG [--ef lat 35.0 --ef lon 135.7]   名前の写真を LtGeoTest にコピー（lat を渡すと、公開前に位置を書く）
 *   geoWrite --es name L1004190.JPG [--es path Pictures/LtGeoTest/] [--ef lat --ef lon] [--ez trunc false]   位置を書いて、サイズなどの変化を出す（trunc false は切り詰めない）
 *   geoRaw   --es name L1004190.DNG [--es path ...] [--ez relocate true]   RAW に GPS の欄を書く（RawGpsWriter。relocate は IFD0 を写す手順を試す）
 *   geoSaf   --es name GPS.JPG   SAF で許可済みのフォルダの直下にある写真を、取り込みと同じ経路で開いて位置を出す
 *   geoRead  --es name L1004190.JPG [--es path ...]   そのまま開いたときと setRequireOriginal で開いたときの位置を出す
 *   geoXmp   [--es path Pictures/LtGeoTest/]   .xmp を MediaStore に置けるか（MIME を変えて試し、できた行は消す）
 *   geoClean   LtGeoTest のうち、このアプリが作ったファイルを消す
 */
class GeoProbe(private val context: Context, private val truncate: Boolean, private val log: (String) -> Unit) {

    private val resolver = context.contentResolver
    private val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    private data class Row(val id: Long, val name: String, val path: String, val owner: String?, val size: Long, val generation: Long, val modified: Long, val mime: String?) {
        val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), id)
        override fun toString() = "$path$name 持ち主=$owner サイズ=$size 世代=$generation 更新=$modified MIME=$mime"
    }

    fun copy(name: String, lat: Double?, lon: Double?) {
        val src = find(name, null) ?: error("見つからない: $name")
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, src.mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, TEST_PATH)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(images, values) ?: error("登録できない")
        resolver.openOutputStream(uri)!!.use { out -> resolver.openInputStream(src.uri)!!.use { it.copyTo(out) } }
        if (lat != null && lon != null) {
            // 取り込みと同時に書く場合：公開する前（IS_PENDING のまま）に書く
            val r = runCatching { writeGps(uri, lat, lon) }
            log("公開前の書き込み：${r.exceptionOrNull()?.let { "失敗 $it" } ?: "成功（${r.getOrNull()} ms）"}")
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        log("コピー：${find(name, TEST_PATH)}")
    }

    fun write(name: String, path: String, lat: Double, lon: Double) {
        val before = find(name, path) ?: error("見つからない: $path$name")
        log("前：$before")
        if (before.owner != context.packageName) {
            // ほかのアプリのファイルは書かない。"rw" で開けるかだけを見る（開いても中身は変わらない）
            val r = runCatching { resolver.openFileDescriptor(before.uri, "rw")?.close() }
            log("ほかのアプリのファイルを rw で開く：${r.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" } ?: "開けた"}")
            return
        }
        require(writable(path)) { "書くのは $TEST_PATH のコピーだけ: $path" }
        val hash = sha256(before.uri)
        val r = runCatching { writeGps(before.uri, lat, lon) }
        log("書き込み：${r.exceptionOrNull()?.let { "失敗 ${it.javaClass.simpleName}: ${it.message}" } ?: "成功（${r.getOrNull()} ms）"}")
        if (r.isFailure) log("失敗したときに中身が変わったか：${if (sha256(before.uri) == hash) "変わっていない" else "変わった"}")
        log("後：${find(name, path)}")
        read(name, path)
    }

    /** RAW に GPS の欄を書く（RawGpsWriter）。アプリが作ったファイルだけ */
    fun writeRaw(name: String, path: String, lat: Double, lon: Double, relocate: Boolean) {
        val before = find(name, path) ?: error("見つからない: $path$name")
        require(before.owner == context.packageName) { "アプリのファイルではない: $before" }
        require(writable(path)) { "書くのは $TEST_PATH のコピーだけ: $path" }
        log("前：$before")
        val t0 = System.nanoTime()
        val r = resolver.openFileDescriptor(before.uri, "rw")!!.use { pfd ->
            val fd = pfd.fileDescriptor
            val io = object : RawGpsWriter.Io {
                override fun size() = Os.fstat(fd).st_size
                override fun read(pos: Long, n: Int) = ByteArray(n).also { b ->
                    var done = 0
                    while (done < n) { val k = Os.pread(fd, b, done, n - done, pos + done); if (k <= 0) error("読めない"); done += k }
                }
                override fun write(pos: Long, bytes: ByteArray) {
                    var done = 0
                    while (done < bytes.size) done += Os.pwrite(fd, bytes, done, bytes.size - done, pos + done)
                }
            }
            RawGpsWriter.write(io, lat, lon, Instant.now(), relocate)
        }
        log("RAW の書き込み：$r（${(System.nanoTime() - t0) / 1_000_000} ms）")
        log("後：${find(name, path)}")
        read(name, path)
    }

    /** SAF（取り込みの経路）で読んだときに、位置が伏せられるか。許可済みのフォルダの直下から name を探す */
    fun readSaf(name: String) {
        val granted = context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED
        log("ACCESS_MEDIA_LOCATION：${if (granted) "あり" else "なし"}")
        val trees = resolver.persistedUriPermissions.map { it.uri }
        trees.forEach { log("  許可済み：$it") }
        for (tree in trees) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val id = resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                generateSequence { if (c.moveToNext()) c.getString(0) to c.getString(1) else null }.firstOrNull { it.second == name }?.first
            } ?: continue
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
            log("  SAF で開く（$uri）：${gps(uri)}")
            return
        }
        log("  見つからない：$name")
    }

    fun read(name: String, path: String?) {
        val row = find(name, path) ?: error("見つからない: $name")
        val granted = context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED
        log("ACCESS_MEDIA_LOCATION：${if (granted) "あり" else "なし"}、持ち主=${row.owner}")
        log("  そのまま開く：${gps(row.uri)}")
        log("  setRequireOriginal：${runCatching { gps(MediaStore.setRequireOriginal(row.uri)) }.getOrElse { "${it.javaClass.simpleName}: ${it.message}" }}")
    }

    fun xmp(path: String) {
        val body = """<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description xmlns:exif="http://ns.adobe.com/exif/1.0/" exif:GPSLatitude="35,0.0N" exif:GPSLongitude="135,42.0E"/></rdf:RDF></x:xmpmeta>"""
        for (mime in listOf("application/rdf+xml", "application/octet-stream", "text/xml", "text/plain")) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "LtGeoProbe.xmp")
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, path)
            }
            val r = runCatching {
                val uri = resolver.insert(files, values) ?: error("null")
                val actual = resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(1) + c.getString(0) else "?"
                }
                runCatching { resolver.openOutputStream(uri)!!.use { it.write(body.toByteArray()) } }.onFailure { log("    書けない：$it") }
                resolver.delete(uri, null, null)
                actual
            }
            log("  $path へ $mime：${r.exceptionOrNull()?.let { "失敗 ${it.javaClass.simpleName}: ${it.message}" } ?: "置けた（${r.getOrNull()}。消した）"}")
        }
    }

    fun clean() {
        query("${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf(TEST_PATH)).filter { it.owner == context.packageName }.forEach {
            log("消す：${it.name} ${resolver.delete(it.uri, null, null)}")
        }
    }

    /** 位置と GPS の日時（今の UTC）を書く。かかった時間（ms）を返す */
    private fun writeGps(uri: Uri, lat: Double, lon: Double): Long {
        val t0 = System.nanoTime()
        resolver.openFileDescriptor(uri, "rw")!!.use { pfd ->
            val exif = ExifInterface(pfd.fileDescriptor)
            exif.setLatLong(lat, lon)
            val now = Instant.now().atOffset(ZoneOffset.UTC)
            exif.setAttribute(ExifInterface.TAG_GPS_DATESTAMP, now.format(DateTimeFormatter.ofPattern("yyyy:MM:dd")))
            exif.setAttribute(ExifInterface.TAG_GPS_TIMESTAMP, now.format(DateTimeFormatter.ofPattern("HH:mm:ss")))
            exif.saveAttributes()
            // Exif が縮むと、"rw" ではファイルが切り詰められず、元の末尾が残る。書き終えた位置で切る
            if (truncate) Os.ftruncate(pfd.fileDescriptor, Os.lseek(pfd.fileDescriptor, 0, OsConstants.SEEK_CUR))
        }
        return (System.nanoTime() - t0) / 1_000_000
    }

    private fun gps(uri: Uri): String = resolver.openFileDescriptor(uri, "r")!!.use { pfd ->
        val exif = ExifInterface(pfd.fileDescriptor)
        val ll = exif.latLong
        "latLong=${ll?.joinToString()} 日付=${exif.getAttribute(ExifInterface.TAG_GPS_DATESTAMP)} 時刻=${exif.getAttribute(ExifInterface.TAG_GPS_TIMESTAMP)}"
    }

    private fun find(name: String, path: String?): Row? {
        val sel = buildString {
            append("${MediaStore.MediaColumns.DISPLAY_NAME} = ?")
            if (path != null) append(" AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?")
        }
        return query(sel, listOfNotNull(name, path).toTypedArray()).firstOrNull()
    }

    private fun query(selection: String, args: Array<String>): List<Row> {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.OWNER_PACKAGE_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.GENERATION_MODIFIED,
            MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.MIME_TYPE,
        )
        return resolver.query(images, projection, selection, args, null)?.use { c ->
            buildList { while (c.moveToNext()) add(Row(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4), c.getLong(5), c.getLong(6), c.getString(7))) }
        }.orEmpty()
    }

    private fun sha256(uri: Uri): String = resolver.openInputStream(uri)!!.use { input ->
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 16)
        while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val TEST_PATH = "Pictures/LtGeoTest/"

        /** 書いてよいフォルダか。試すためのコピー（TEST_PATH）だけ。取り込んだ本物の写真に GPS を書いて末尾を切り詰めないように（J-13） */
        fun writable(path: String): Boolean = path == TEST_PATH
    }
}
