package io.github.lighttable.ui.format

import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.exif.FileKind
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 写真の撮った所の日時（G-4。一覧・ギャラリー・ビューア・読み上げで同じもの） */
class ShotTimeTest {

    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val paris = ZoneId.of("Europe/Paris")
    private val parisNight = LocalDateTime.of(2026, 10, 26, 23, 30)

    private fun photo(takenAt: Long?, offset: Int? = null, clock: Long? = null) = PhotoEntity(
        id = 1, mediaStoreId = 1, albumId = 1, mediaKind = MediaKind.Image, fileKind = FileKind.JPEG,
        fileName = "P1.JPG", mimeType = "image/jpeg", sizeBytes = 100, dateModified = 0, generation = 0,
        takenAt = takenAt, takenOffsetMinutes = offset, takenClock = clock,
    )

    @Test
    fun 時差のある写真は_日本の端末でも撮った所の日時() {
        // パリ 10/26 23:30 +01:00 の写真。端末の時刻帯（東京）では 10/27 07:30 になっていた
        val at = OffsetDateTime.of(parisNight, ZoneOffset.ofHours(1)).toInstant().toEpochMilli()
        assertEquals(parisNight, photo(at, offset = 60).shotLocalTime(tokyo))
        assertEquals(parisNight, photo(at, offset = 60, clock = parisNight.toEpochSecond(ZoneOffset.UTC) * 1000).shotLocalTime(tokyo))
    }

    @Test
    fun 時差のない写真は_時計の時刻() {
        // 東京で索引に入った（東京の時刻帯でみなした）写真を、パリにいるときに見ても、カメラの時計の時刻のまま
        val at = parisNight.atZone(tokyo).toInstant().toEpochMilli()
        assertEquals(parisNight, photo(at, clock = parisNight.toEpochSecond(ZoneOffset.UTC) * 1000).shotLocalTime(paris))
    }

    @Test
    fun 時計の時刻がなければ端末の時刻帯() {
        // 動画や、Exif を読めない写真（MediaStore の撮影日時）
        val at = parisNight.atZone(tokyo).toInstant().toEpochMilli()
        assertEquals(parisNight, photo(at).shotLocalTime(tokyo))
    }

    @Test
    fun 撮影日時の分からない写真は出さない() {
        assertNull(photo(null).shotLocalTime(tokyo))
        assertNull(photo(null, clock = 0).shotLocalTime(tokyo))
    }
}
