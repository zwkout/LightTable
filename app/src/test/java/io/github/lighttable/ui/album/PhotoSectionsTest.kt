package io.github.lighttable.ui.album

import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.exif.FileKind
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 写真一覧とギャラリーの、撮影日ごとの分け方（撮影日の分からない写真は見出しなしで最後） */
class PhotoSectionsTest {

    private val zone = ZoneOffset.UTC
    private val day = 24L * 60 * 60 * 1000

    private fun photo(id: Long, takenAt: Long?) = PhotoEntity(
        id = id, mediaStoreId = id, albumId = 1, mediaKind = MediaKind.Image, fileKind = FileKind.JPEG,
        fileName = "P$id.JPG", mimeType = "image/jpeg", sizeBytes = 100, dateModified = 0, generation = 0, takenAt = takenAt,
    )

    @Test
    fun 撮影日のない写真は_見出しなしで最後にまとめる() {
        // 渡す順がばらばらでも、撮影日のない写真は最後のまとまりになる
        val list = listOf(photo(1, null), photo(2, 20 * day + 5), photo(3, 10 * day), photo(4, null), photo(5, 20 * day))
        val sections = photoSections(list, zone)

        assertEquals(listOf(LocalDate.ofEpochDay(20), LocalDate.ofEpochDay(10), null), sections.map { it.date })
        assertEquals("日の中は渡した順のまま", listOf(2L, 5L), sections[0].photos.map { it.id })
        assertEquals(listOf(1L, 4L), sections.last().photos.map { it.id })
    }

    @Test
    fun ギャラリーは_日は新しい順で_日の中は古い順() {
        // 一覧と同じ新しい順で渡す（Daos の NEWEST_FIRST）
        val list = listOf(photo(1, 20 * day + 9), photo(2, 20 * day + 5), photo(3, 10 * day + 7), photo(4, 10 * day + 2))
        val sections = gallerySections(list, zone)

        assertEquals(listOf(LocalDate.ofEpochDay(20), LocalDate.ofEpochDay(10)), sections.map { it.date })
        assertEquals(listOf(listOf(2L, 1L), listOf(4L, 3L)), sections.map { s -> s.photos.map { it.id } })
    }

    @Test
    fun ギャラリーに並べるのは静止画だけで_順はそのまま() {
        // ギャラリー・ギャラリーから開いたビューア・ギャラリーの「すべて選択」が同じ関数で数える（G-9）
        val video = photo(2, 20 * day).copy(mediaKind = MediaKind.Video, fileKind = FileKind.VIDEO)
        val list = listOf(photo(3, 30 * day), video, photo(1, 10 * day))
        assertEquals(listOf(3L, 1L), galleryPhotos(list).map { it.id })
    }

    @Test
    fun 日付は撮った所の日付() {
        // パリ 10/26 23:30 +01:00 の写真は、日本の端末でも 10/26 に入る（G-4）
        val tokyo = java.time.ZoneId.of("Asia/Tokyo")
        val at = java.time.OffsetDateTime.of(2026, 10, 26, 23, 30, 0, 0, ZoneOffset.ofHours(1)).toInstant().toEpochMilli()
        val sections = photoSections(listOf(photo(1, at).copy(takenOffsetMinutes = 60)), tokyo)
        assertEquals(LocalDate.of(2026, 10, 26), sections.single().date)
    }

    @Test
    fun すべて撮影日がなければ_日付のないまとまりが_1_つ() {
        val sections = photoSections(listOf(photo(1, null), photo(2, null)), zone)
        assertEquals(1, sections.size)
        assertNull(sections.single().date)
    }
}
