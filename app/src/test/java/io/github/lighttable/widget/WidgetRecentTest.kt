package io.github.lighttable.widget

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 最近出した写真の避け方（D-14）。でたらめに引いた候補のうち、最近出していないものから試し、
 * 最近出したものは古い順に後ろへ回す（直前の写真は最後）
 */
class WidgetRecentTest {

    private fun order(found: List<Long>, recent: List<Long>) = WidgetUpdater.avoidRecent(found, recent) { it }

    @Test
    fun 最近出していない写真を先に試す() {
        assertEquals(listOf(3L, 5L, 1L), order(found = listOf(1L, 3L, 5L), recent = listOf(1L)))
    }

    @Test
    fun 最近出した写真しかなければ_古いものから_直前の写真は最後() {
        // recent は新しい順：2 が直前、9 がいちばん古い
        assertEquals(listOf(9L, 4L, 2L), order(found = listOf(2L, 4L, 9L), recent = listOf(2L, 4L, 9L)))
    }

    @Test
    fun 最近出していない写真どうしは_引いた順のまま() {
        assertEquals(listOf(8L, 6L, 7L, 2L), order(found = listOf(8L, 2L, 6L, 7L), recent = listOf(2L)))
    }

    @Test
    fun 出した写真は先頭に足し_前にあれば先頭へ移す() {
        assertEquals(listOf(5L, 1L, 2L), WidgetUpdater.pushRecent(listOf(1L, 2L), 5L))
        assertEquals(listOf(2L, 1L, 3L), WidgetUpdater.pushRecent(listOf(1L, 2L, 3L), 2L))
    }

    @Test
    fun 覚えるのは決まった数まで() {
        val full = (1L..WidgetUpdater.RECENT.toLong()).toList()
        val next = WidgetUpdater.pushRecent(full, 999L)
        assertEquals(WidgetUpdater.RECENT, next.size)
        assertEquals(999L, next.first())
        assertEquals(WidgetUpdater.RECENT.toLong() - 1, next.last())
    }
}
