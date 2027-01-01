package io.github.lighttable.ui.album

import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.exif.FileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 位置を付けるとき、ショットのどれかの版にある位置を残りの版に書く（棚卸し E-6。2026-12-08 に利用者が決めた） */
class GeoTargetTest {

    private fun photo(id: Long, kind: FileKind = FileKind.JPEG, lat: Double? = null, lon: Double? = null, missingSince: Long? = null) = PhotoEntity(
        id = id, mediaStoreId = id, albumId = 1, mediaKind = MediaKind.Image, fileKind = kind,
        fileName = "P$id.${if (kind == FileKind.RAW) "DNG" else "JPG"}", mimeType = null, sizeBytes = 1, dateModified = 1, generation = 1,
        takenAt = 1_000, latitude = lat, longitude = lon, missingSince = missingSince,
    )

    private val timeline = 10.0 to 20.0

    @Test
    fun どの版にも位置がなければタイムラインの位置を全部の版に書く() {
        val t = geoTarget(listOf(listOf(photo(1), photo(2, FileKind.RAW)), listOf(photo(3)))) { timeline }
        assertEquals(Triple(listOf(1L, 2L, 3L), 10.0, 20.0), t?.ids())
    }

    @Test
    fun どれかの版に位置があればその位置を位置のない版に書く() {
        // 位置を入れた現像の書き出し（3）がある。元の写真（1・2）にはタイムラインではなく、その位置を書く
        val t = geoTarget(listOf(listOf(photo(1), photo(2, FileKind.RAW)), listOf(photo(3, lat = 35.0, lon = 139.0)))) { timeline }
        assertEquals(Triple(listOf(1L, 2L), 35.0, 139.0), t?.ids())
    }

    @Test
    fun 版どうしで位置が違えば表紙の順で最初に位置を持つ版の位置() {
        val t = geoTarget(listOf(listOf(photo(1)), listOf(photo(2, lat = 35.0, lon = 139.0)), listOf(photo(3, lat = 48.0, lon = 2.0)))) { timeline }
        assertEquals(Triple(listOf(1L), 35.0, 139.0), t?.ids())
    }

    @Test
    fun 版に位置があればタイムラインで照合できなくても書く() {
        val t = geoTarget(listOf(listOf(photo(1)), listOf(photo(2, lat = 35.0, lon = 139.0)))) { null }
        assertEquals(Triple(listOf(1L), 35.0, 139.0), t?.ids())
    }

    @Test
    fun 全部の版に位置があれば書かない() {
        assertNull(geoTarget(listOf(listOf(photo(1, lat = 35.0, lon = 139.0)), listOf(photo(2, lat = 48.0, lon = 2.0)))) { timeline })
    }

    @Test
    fun 照合できず版にも位置がなければ書かない() {
        assertNull(geoTarget(listOf(listOf(photo(1)))) { null })
    }

    @Test
    fun 消えたファイルと位置を書けない形は書かない() {
        val t = geoTarget(listOf(listOf(photo(1), photo(2, FileKind.HEIF), photo(3, missingSince = 5)))) { timeline }
        assertEquals(Triple(listOf(1L), 10.0, 20.0), t?.ids())
    }

    private fun GeoTarget.ids() = Triple(files.map { it.id }, lat, lon)

    private val located = listOf(listOf(photo(1, lat = 35.0, lon = 139.0), photo(2, FileKind.RAW, lat = 35.0, lon = 139.0)))

    @Test
    fun 選んだ写真のすべてに位置があるときだけ_すでにあるとみなす() {
        assertTrue(allLocated(listOf(located)))
        assertFalse(allLocated(listOf(located, listOf(listOf(photo(3))))))
        // 組の片方にだけ位置がある：残りに書くので、すでにあるとはしない
        assertFalse(allLocated(listOf(listOf(listOf(photo(1, lat = 35.0, lon = 139.0), photo(2, FileKind.RAW))))))
        // 位置を書けない形で、位置もない
        assertFalse(allLocated(listOf(listOf(listOf(photo(4, FileKind.HEIF))))))
        assertFalse(allLocated(emptyList()))
    }

    @Test
    fun 位置を書ける写真があるのに_1_枚も合わなければ_時期が合わない() {
        val photos = listOf(located, listOf(listOf(photo(3))))
        assertTrue(outOfPeriod(photos, emptyList()))
        assertFalse(outOfPeriod(photos, listOf(GeoTarget(listOf(photo(3)), 1.0, 2.0))))
        assertFalse(outOfPeriod(listOf(listOf(listOf(photo(4, FileKind.HEIF)))), emptyList()))
    }
}
