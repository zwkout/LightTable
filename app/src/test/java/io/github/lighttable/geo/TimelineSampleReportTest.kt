package io.github.lighttable.geo

import android.app.Application
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 手元の見本（SampleLocation/。個人のデータでコミットしない）で、何枚に位置が付くかを出す。見本がなければ飛ばす。
 * - SampleLocation/タイムライン.json：タイムラインの書き出し
 * - SampleLocation/photo-times.csv：name,dateTimeOriginal（Exif の書式）
 * 出すのは件数だけ（座標は出さない）。結果はテストの標準出力（build/test-results の XML）に出る。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class TimelineSampleReportTest {

    private val dir = File("../SampleLocation")

    @Test
    fun 見本の写真に位置が付く枚数() {
        val timeline = File(dir, "タイムライン.json")
        val photos = File(dir, "photo-times.csv")
        assumeTrue(timeline.exists() && photos.exists())

        val exif = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")
        val local = photos.readLines().drop(1).mapNotNull { line ->
            line.substringAfter(',').takeIf { it.isNotBlank() }?.let { LocalDateTime.parse(it, exif) }
        }
        val t0 = System.nanoTime()
        val log = (timeline.reader().use { TimelineReader.read(it) } as TimelineReader.Result.Ok).log
        println("読み込み：点 ${log.points.size}（${log.points.groupingBy { it.source }.eachCount()}）、滞在 ${log.visits.size}、${(System.nanoTime() - t0) / 1_000_000} ms")

        // カメラの時計の見立て。M262 は UTC で 12 分 45 秒進んでいた（2026-11-04 に時計を撮って確かめた）
        val clocks = listOf(
            "UTC・+765 秒（時計の写真から）" to (ZoneOffset.UTC to 765L),
            "UTC・ずれなし" to (ZoneOffset.UTC to 0L),
            "日本時間・ずれなし" to (ZoneOffset.ofHours(9) to 0L),
        )
        val matcher = LocationMatcher(log)

        // 地図で確かめるための一覧（座標を含むので SampleLocation/ に置く。コミットしない）
        val names = photos.readLines().drop(1).filter { it.substringAfter(',').isNotBlank() }.map { it.substringBefore(',') }
        File(dir, "matches.csv").printWriter().use { out ->
            out.println("name,camera,clock,method,gapSec,lat,lon")
            for ((label, clock) in clocks.take(2)) {
                val (zone, drift) = clock
                names.zip(local).forEach { (name, t) ->
                    val m = matcher.locate((t.toEpochSecond(zone) - drift) * 1000)
                    out.println("$name,$t,${if (drift == 0L) "0" else "765"},${m?.method ?: ""},${m?.gapMs?.div(1000) ?: ""},${m?.lat ?: ""},${m?.lon ?: ""}")
                }
            }
        }

        for ((label, clock) in clocks) {
            val (zone, drift) = clock
            val matches = local.map { matcher.locate((it.toEpochSecond(zone) - drift) * 1000) }
            val byMethod = matches.groupingBy { it?.method?.name ?: "なし" }.eachCount()
            val byMonth = local.zip(matches).groupBy { "%d-%02d".format(it.first.year, it.first.monthValue) }
                .mapValues { (_, v) -> "${v.count { it.second != null }}/${v.size}" }
            println("$label：${matches.count { it != null }}/${local.size} 枚 $byMethod 月ごと $byMonth")
        }
    }
}
