package io.github.lighttable.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.lighttable.LightTableApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * デバッグビルドだけの受け口。画面ができる前に、実機の写真で索引を試すために使う。写真ファイルは読むだけ。
 *
 *   adb shell am broadcast -n io.github.lighttable/.debug.DebugReceiver --es cmd folders
 *   adb shell am broadcast -n io.github.lighttable/.debug.DebugReceiver --es cmd register --es path Pictures/M262/
 *   adb shell am broadcast -n io.github.lighttable/.debug.DebugReceiver --es cmd sync
 *   adb shell am broadcast -n io.github.lighttable/.debug.DebugReceiver --es cmd report
 *
 * 結果は logcat のタグ LtDebug に出る。
 */
class DebugReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val c = (context.applicationContext as LightTableApp).container
        val pending = goAsync()
        c.appScope.launch {
            try {
                when (intent.getStringExtra("cmd")) {
                    "folders" -> c.albums.deviceFolders().forEach { log("${it.relativePath}  ${it.count} 件  bucket=${it.bucketId}") }
                    "register" -> {
                        val path = intent.getStringExtra("path") ?: error("path がない")
                        val folder = c.albums.deviceFolders().firstOrNull { it.relativePath == path } ?: error("フォルダがない: $path")
                        log("登録：${c.albums.register(folder)} $path")
                    }
                    "sync" -> {
                        val t0 = System.nanoTime()
                        val r = c.indexer.sync()
                        val t1 = System.nanoTime()
                        val n = c.indexer.readExif()
                        val t2 = System.nanoTime()
                        log("索引：$r（${(t1 - t0) / 1_000_000} ms）")
                        log("Exif：$n 枚（${(t2 - t1) / 1_000_000} ms）")
                    }
                    "report" -> report(c)
                    "widget" -> {
                        // 置いてあるウィジェットすべてに、登録中のアルバム（album があればその名前のものだけ）を出す設定を付けて、
                        // 写真を選び直す（表示・モノクロ・シャッフルの見比べ用）。shuffle は unlock / hourly / daily
                        val album = intent.getStringExtra("album")
                        val shuffle = intent.getStringExtra("shuffle")?.let { s ->
                            io.github.lighttable.widget.WidgetShuffle.entries.first { it.name.equals(s, ignoreCase = true) }
                        } ?: io.github.lighttable.widget.WidgetShuffle.Unlock
                        val config = io.github.lighttable.widget.WidgetConfig(
                            albumIds = c.albums.observeSummaries().first().filter { album == null || it.title == album }.map { it.id },
                            square = intent.getBooleanExtra("square", false),
                            monochrome = intent.getBooleanExtra("mono", false),
                            shuffle = shuffle,
                        )
                        val ids = io.github.lighttable.widget.WidgetUpdater.widgetIds(context)
                        ids.forEach { c.widgets.put(it, config) }
                        io.github.lighttable.widget.WidgetWork.schedule(context)
                        io.github.lighttable.widget.WidgetUpdater.refresh(context)
                        log("ウィジェット ${ids.toList()}：$config")
                    }
                    "widgetTick" -> {
                        // 見回りを今すぐ 1 回（選び直すかの判断は logcat の LtWidget）。force は画面の状態を無視して、消えてロック中のものとして判断する。
                        // ago（分）を渡すと、先に「前に選び直した時刻」をその分だけ前にずらす（1 時間ごと・毎日の確かめ用）
                        val ago = intent.getIntExtra("ago", -1)
                        if (ago >= 0) {
                            io.github.lighttable.widget.WidgetUpdater.widgetIds(context).forEach {
                                c.widgets.setLastShuffledAt(it, System.currentTimeMillis() - ago * 60_000L)
                            }
                        }
                        io.github.lighttable.widget.WidgetUpdater.tick(context, "debug", force = intent.getBooleanExtra("force", false))
                    }
                    "photo" -> {
                        // 指定した名前の写真の、索引の行をそのまま出す
                        val name = intent.getStringExtra("name") ?: error("name がない")
                        c.albums.observeSummaries().first().flatMap { c.db.photos().allInAlbum(it.id) }.filter { it.fileName == name }.forEach { log("  $it") }
                    }
                    "exif" -> {
                        // 指定した名前の写真の、Exif のタグをすべて出す（値のあるものだけ）
                        val name = intent.getStringExtra("name") ?: error("name がない")
                        val p = c.albums.observeSummaries().first().flatMap { c.db.photos().allInAlbum(it.id) }.first { it.fileName == name }
                        val uri = io.github.lighttable.data.media.MediaStoreSource.contentUri(p.mediaKind, p.mediaStoreId)
                        context.contentResolver.openFileDescriptor(uri, "r")!!.use { pfd ->
                            val exif = androidx.exifinterface.media.ExifInterface(pfd.fileDescriptor)
                            androidx.exifinterface.media.ExifInterface::class.java.fields
                                .filter { it.name.startsWith("TAG_") && it.type == String::class.java }
                                .mapNotNull { f -> (f.get(null) as String).let { t -> exif.getAttribute(t)?.let { v -> "$t=$v" } } }
                                .distinct().sorted().forEach { log("  $it") }
                        }
                    }
                    "geoCopy", "geoWrite", "geoRaw", "geoSaf", "geoRead", "geoXmp", "geoClean" -> {
                        // 位置情報の書き込みの検証（GeoProbe）
                        val geo = GeoProbe(context, intent.getBooleanExtra("trunc", true), ::log)
                        val name = intent.getStringExtra("name")
                        val path = intent.getStringExtra("path")
                        val lat = intent.getFloatExtra("lat", Float.NaN).toDouble().takeIf { !it.isNaN() }
                        val lon = intent.getFloatExtra("lon", Float.NaN).toDouble().takeIf { !it.isNaN() }
                        when (intent.getStringExtra("cmd")) {
                            "geoCopy" -> geo.copy(name ?: error("name がない"), lat, lon)
                            "geoWrite" -> geo.write(name ?: error("name がない"), path ?: GeoProbe.TEST_PATH, lat ?: 35.0116, lon ?: 135.7681)
                            "geoRaw" -> geo.writeRaw(name ?: error("name がない"), path ?: GeoProbe.TEST_PATH, lat ?: 35.0116, lon ?: 135.7681, intent.getBooleanExtra("relocate", false))
                            "geoSaf" -> geo.readSaf(name ?: error("name がない"))
                            "geoRead" -> geo.read(name ?: error("name がない"), path)
                            "geoXmp" -> geo.xmp(path ?: GeoProbe.TEST_PATH)
                            "geoClean" -> geo.clean()
                        }
                    }
                    else -> log("cmd は folders / register / sync / report / exif / widget / widgetTick / geoCopy / geoWrite / geoRead / geoXmp / geoClean")
                }
            } catch (e: Exception) {
                Log.w(TAG, "失敗", e)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun report(c: io.github.lighttable.AppContainer) {
        val zone = ZoneId.systemDefault()
        fun date(ms: Long?) = ms?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime().toString() } ?: "-"
        c.albums.observeSummaries().first().forEach { a ->
            log("アルバム ${a.title}：${a.count} 枚、最新 ${date(a.latestTakenAt)}")
            val all = c.db.photos().allInAlbum(a.id)
            log("  ファイル ${all.size}、種類 ${all.groupingBy { it.fileKind }.eachCount()}、組 ${all.count { it.pairKey != null } / 2}、消えた ${all.count { it.missingSince != null }}")
            all.filter { it.isPairPrimary }.sortedByDescending { it.takenAt }.take(3).forEach { p ->
                log("  ${p.fileName} ${p.width}x${p.height} 回転${p.orientation} 撮影 ${date(p.takenAt)} TZ=${p.takenOffsetMinutes} | ${p.cameraKey} / ${p.lens} F=${p.fNumber} SS=${p.exposureTime} ISO=${p.iso} f=${p.focalLength} 組=${p.pairKey}")
            }
        }
        c.cameras.observeSummaries().first().forEach { s ->
            log("カメラ ${s.cameraKey ?: "（不明）"}：${s.count} 枚、最終 ${date(s.latestTakenAt)}")
        }
    }

    private fun log(s: String) = Log.i(TAG, s)

    private companion object {
        const val TAG = "LtDebug"
    }
}
