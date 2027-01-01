package io.github.lighttable.ui.importer

import android.app.Application
import android.net.Uri
import io.github.lighttable.importer.ImportCatalog
import io.github.lighttable.importer.ImportJudge.FileStatus
import io.github.lighttable.importer.ImportJudge.Shot
import io.github.lighttable.importer.ImportJudge.ShotStatus
import io.github.lighttable.importer.sd.ImportSource
import io.github.lighttable.importer.sd.SdFile
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** インポートの日付の区切りと全画面表示の日時を、撮った所の時刻で出す（棚卸し G-18。2026-12-08 に利用者が決めた。G-4 と同じ） */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class ImportShotTimeTest {

    private val tokyo = ZoneId.of("Asia/Tokyo")

    private fun file(name: String) = SdFile(Uri.parse("content://sd/$name"), name, "100TEST/$name", null, 100, 1)

    private fun shot(f: SdFile) = Shot(listOf(f), f, ShotStatus.New, mapOf(f to FileStatus.New))

    // パリで 10/26 23:30（+01:00）に撮った写真。日本の時刻帯では 10/27 07:30
    private val paris = file("PARIS.JPG")
    private val parisAt = OffsetDateTime.of(2026, 10, 26, 23, 30, 0, 0, ZoneOffset.ofHours(1)).toInstant().toEpochMilli()
    private val parisClock = LocalDateTime.of(2026, 10, 26, 23, 30).toEpochSecond(ZoneOffset.UTC) * 1000

    // Exif の読めない写真（撮影日時はファイルの更新日時）。端末の時刻帯で読む
    private val plain = file("PLAIN.JPG")
    private val plainAt = OffsetDateTime.of(2026, 10, 25, 20, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()

    private val catalog = ImportCatalog(
        source = ImportSource("1411-C46D", "SD", Uri.parse("content://sd/tree")),
        shots = listOf(shot(paris), shot(plain)),
        takenAt = mapOf(paris to parisAt, plain to plainAt),
        takenClock = mapOf(paris to parisClock),
        durations = emptyMap(), cameraKey = null, existingNames = emptyMap(), metaDone = true,
    )

    @Test
    fun 日付の区切りは撮った所の日付() {
        val sections = importSections(catalog, newOnly = false, zone = tokyo)
        assertEquals(listOf(LocalDate.of(2026, 10, 26)), sections.filter { paris in it.shots.map { s -> s.primary } }.map { it.date })
        // 時計の日時がなければ端末の時刻帯（日本の 10/26 05:00）
        assertEquals(listOf(LocalDate.of(2026, 10, 26)), sections.filter { plain in it.shots.map { s -> s.primary } }.map { it.date })
    }

    @Test
    fun 全画面表示の日時は撮った所の時刻() {
        assertEquals(LocalDateTime.of(2026, 10, 26, 23, 30), catalog.shotLocalTime(paris, tokyo))
        assertEquals(LocalDateTime.of(2026, 10, 26, 5, 0), catalog.shotLocalTime(plain, tokyo))
    }
}
