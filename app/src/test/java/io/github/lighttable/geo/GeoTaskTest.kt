package io.github.lighttable.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 位置を書く仕事（前面の仕事）に渡す中身の書き方と読み方（E-1） */
class GeoTaskTest {

    @Test
    fun 書いて読むと同じ中身に戻る() {
        val task = GeoTask(
            listOf(
                GeoTask.Item(35.681236, 139.767125, listOf(
                    GeoTask.File("content://media/external/images/media/12", "L1000123.JPG", 1_700_000_000_123L),
                    GeoTask.File("content://media/external/file/13", "L1000123.DNG", null),
                )),
                GeoTask.Item(-33.8688, -151.2093, listOf(GeoTask.File("content://media/external/images/media/14", "IMG 0001 (1).jpg", 0L))),
            ),
        )
        assertEquals(task, GeoTask.decode(task.encode()))
    }

    @Test
    fun 名前に区切りや改行や日本語があっても読める() {
        val task = GeoTask(listOf(GeoTask.Item(1.0, 2.0, listOf(GeoTask.File("content://x/1", "旅\t行\n%20 + 写真.JPG", 5L)))))
        assertEquals(task, GeoTask.decode(task.encode()))
    }

    @Test
    fun 空の仕事も書いて読める() {
        assertEquals(GeoTask(emptyList()), GeoTask.decode(GeoTask(emptyList()).encode()))
    }

    @Test
    fun 形の違う中身は読めない() {
        assertNull(GeoTask.decode(""))
        assertNull(GeoTask.decode("something else\n"))
        assertNull(GeoTask.decode("LT-GEO 1\nF - x y\n"))
        assertNull(GeoTask.decode("LT-GEO 1\nP abc 2.0\n"))
    }
}
