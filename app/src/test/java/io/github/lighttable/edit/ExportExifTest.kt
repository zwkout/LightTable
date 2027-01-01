package io.github.lighttable.edit

import io.github.lighttable.exif.ExifParser
import io.github.lighttable.exif.ShotLinking
import java.time.OffsetDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 編集の書き出しに書く Exif（C-5。DateTime は保存した時刻、撮影日時は元のまま） */
class ExportExifTest {
    private val zone = ZoneOffset.ofHours(9)
    private val saveAt = OffsetDateTime.parse("2026-12-03T15:04:05.678+09:00").toInstant().toEpochMilli()

    @Test
    fun DateTime_は保存した時刻にし_撮影日時と撮影の時差は元のまま() {
        val original = mapOf(
            "Make" to "LEICA CAMERA AG",
            "DateTime" to "2026:11:01 10:00:00",
            "SubSecTime" to "12",
            "OffsetTime" to "+01:00",
            "DateTimeOriginal" to "2026:11:01 10:00:00",
            "DateTimeDigitized" to "2026:11:01 10:00:00",
            "SubSecTimeOriginal" to "34",
            "OffsetTimeOriginal" to "+01:00",
            "OffsetTimeDigitized" to "+01:00",
        )
        val out = ExportExif.tags(original::get, saveAt, zone)
        assertEquals("2026:12:03 15:04:05", out["DateTime"])
        assertEquals("678", out["SubSecTime"])
        assertEquals("+09:00", out["OffsetTime"])
        for (tag in listOf("Make", "DateTimeOriginal", "DateTimeDigitized", "SubSecTimeOriginal", "OffsetTimeOriginal", "OffsetTimeDigitized")) {
            assertEquals(tag, original[tag], out[tag])
        }
    }

    /** K-6：撮影日時を DateTime にしか持たない写真。DateTime は保存した時刻に替わるので、元の値を DateTimeOriginal に移して撮影日時を保つ */
    @Test
    fun DateTime_だけの写真は_撮影日時を_DateTimeOriginal_に移す() {
        for (extra in listOf(emptyMap(), mapOf("DateTimeOriginal" to "0000:00:00 00:00:00"))) {
            val original = extra + mapOf("DateTime" to "2026:11:01 10:00:00", "SubSecTime" to "12", "OffsetTime" to "+01:00")
            val out = ExportExif.tags(original::get, saveAt, zone)
            assertEquals("2026:12:03 15:04:05", out["DateTime"])
            assertEquals("2026:11:01 10:00:00", out["DateTimeOriginal"])
            assertEquals("12", out["SubSecTimeOriginal"])
            assertEquals(ExifParser.parse(original::get, zone).takenAt, ExifParser.parse(out::get, zone, savedAt = saveAt).takenAt)
        }
    }

    @Test
    fun 撮影日時のない写真の書き出しは_撮影日時がないまま() {
        val out = ExportExif.tags({ null }, saveAt, zone)
        assertEquals(null, out["DateTimeOriginal"])
        assertEquals(null, ExifParser.parse(out::get, zone, savedAt = saveAt).takenAt)
        // 元のなくなった編集の書き出しを、もう一度編集するとき：元の DateTime は前に保存した時刻なので移さない
        val edited = mapOf("DateTime" to "2026:11:01 10:00:00", "OffsetTime" to "+09:00")
        val before = java.time.OffsetDateTime.parse("2026-11-01T10:00:02+09:00").toInstant().toEpochMilli()
        assertEquals(null, ExportExif.tags(edited::get, saveAt, zone, sourceSavedAt = before)["DateTimeOriginal"])
    }

    @Test
    fun 時差が_UTC_なら_00_00_と書く() {
        assertEquals("+00:00", ExportExif.tags({ null }, saveAt, ZoneOffset.UTC)["OffsetTime"])
    }

    /**
     * OffsetTime だけを持つ写真：撮影日時（DateTimeOriginal）の時差は OffsetTimeOriginal だけから読むので（E-7）、
     * OffsetTime を保存した時刻の時差に替えても撮影日時はずれない。OffsetTimeOriginal は足さない（足すと元と撮影日時が食い違う）
     */
    @Test
    fun 撮影の時差を_OffsetTime_にしか持たない写真も撮影日時がずれない() {
        val original = mapOf("DateTimeOriginal" to "2026:11:01 10:00:00", "OffsetTime" to "-05:00")
        val out = ExportExif.tags(original::get, saveAt, zone)
        assertEquals(null, out["OffsetTimeOriginal"])
        assertEquals(ExifParser.parse(original::get, zone).takenAt, ExifParser.parse(out::get, zone).takenAt)
    }

    /**
     * 別のフォルダに現像の書き出し（Lightroom）がある写真を編集すると、編集の書き出しがショットの表紙になる
     * （表紙は作られた日時＝Exif の DateTime のいちばん新しいもの。SPEC 3.4・4.3.3）。前は元の DateTime を写していたので、
     * 撮影の日時のままの編集の書き出しより、現像の書き出しが新しく、表紙のままだった
     */
    @Test
    fun 現像の書き出しがあっても編集の書き出しが表紙になる() {
        val shot = mapOf(
            "Make" to "LEICA CAMERA AG",
            "Model" to "LEICA M (Typ 262)",
            "DateTimeOriginal" to "2026:11:01 10:00:00",
            "ImageUniqueID" to "00000000000000000000000000000abc",
        )
        val original = shot + ("DateTime" to "2026:11:01 10:00:00")
        val developed = shot + ("DateTime" to "2026:11:20 12:00:00")
        val export = ExportExif.tags(original::get, saveAt, zone)

        fun item(id: Long, albumId: Long, name: String, tags: Map<String, String>): ShotLinking.Item {
            val e = ExifParser.parse(tags::get, zone)
            return ShotLinking.Item(
                id = id, albumId = albumId, cameraKey = e.cameraKey!!, clock = e.takenClock!!, takenAt = e.takenAt,
                imageUniqueId = e.imageUniqueId, dateModified = 0, isRaw = false, fileName = name, madeAt = e.madeAt,
            )
        }
        // 編集の書き出しは元の写真と組になり、組の代表としてショットの候補になる
        val links = ShotLinking.link(listOf(item(1, 10, "L1_edit.JPG", export), item(2, 20, "L1.jpg", developed)))

        assertTrue("同じショット", links[1]!!.shotKey != null && links[1]!!.shotKey == links[2]!!.shotKey)
        assertTrue("編集の書き出しが表紙", links[1]!!.isPrimary)
        assertTrue(!links[2]!!.isPrimary)
    }
}
