package io.github.lighttable.geo

import io.github.lighttable.geo.GeoWriter.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 書く許可がなくて位置を書けなかった写真の続き（E-19）。強制停止・再起動のあとのやり直しで書けなかったファイルを残し、
 * ライブラリのお知らせの「続ける」で、許可を取り直して書く
 */
class GeoResumeTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun file(uri: String) = GeoTask.File(uri, "$uri.JPG", 1L)
    private fun item(vararg uris: String, lat: Double = 35.0) = GeoTask.Item(lat, 139.0, uris.map(::file))

    @Test
    fun 許可がなくて書けなかったファイルだけを残す() {
        val shot = item("a", "b", "c")
        assertEquals(item("b"), GeoResume.leftover(shot, listOf(Result.Written, Result.NoPermission, Result.AlreadyHas)))
        // 書けた・位置がもうある・書けない形・ほかの失敗は残さない
        assertNull(GeoResume.leftover(shot, listOf(Result.Written, Result.Failed, Result.Unsupported)))
    }

    @Test
    fun やり直しで同じファイルが来たら新しいほうだけを残す() {
        val old = GeoTask(listOf(item("a", "b", lat = 1.0), item("c", lat = 2.0)))
        val merged = GeoResume.merge(old, listOf(item("b", "c", lat = 3.0)))
        assertEquals(GeoTask(listOf(item("a", lat = 1.0), item("b", "c", lat = 3.0))), merged)
    }

    @Test
    fun ファイルに残し_起動し直しても読め_取り出したら消える() {
        val f = tmp.root.resolve("geo-resume.txt")
        val first = GeoResume(f)
        first.load()
        assertNull(first.task.value)
        first.add(listOf(item("a")))
        first.add(listOf(item("b")))

        val again = GeoResume(f)
        again.load()
        assertEquals(GeoTask(listOf(item("a"), item("b"))), again.task.value)
        assertEquals(GeoTask(listOf(item("a"), item("b"))), again.take())
        assertNull(again.task.value)
        assertFalse(f.exists())
    }

    @Test
    fun 起動時に読む前に足しても_前の中身は消えない() {
        val f = tmp.root.resolve("geo-resume.txt")
        GeoResume(f).add(listOf(item("a")))
        val next = GeoResume(f)
        next.add(listOf(item("b")))
        assertEquals(GeoTask(listOf(item("a"), item("b"))), next.task.value)
    }
}
