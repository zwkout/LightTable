package io.github.lighttable.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 取り込み中の通知の出し直しの間引き */
class ProgressThrottleTest {

    @Test
    fun 最初はすぐ出す() {
        assertTrue(ProgressThrottle().shouldNotify(0, 10, now = 0))
    }

    @Test
    fun 速く進むあいだは_間を空けて出す() {
        val t = ProgressThrottle(intervalMs = 1_000)
        val shown = (0..9).filter { t.shouldNotify(it, 100, now = it * 300L) }
        // 0 ms、1200 ms（4 枚目）、2400 ms（8 枚目）
        assertEquals(listOf(0, 4, 8), shown)
    }

    @Test
    fun 遅いときは_1_枚ごとに出す() {
        val t = ProgressThrottle(intervalMs = 1_000)
        assertTrue((0..3).all { t.shouldNotify(it, 10, now = it * 2_000L) })
    }

    @Test
    fun 全部済んだら_間を待たずに出す() {
        val t = ProgressThrottle(intervalMs = 1_000)
        t.shouldNotify(0, 3, now = 0)
        assertFalse(t.shouldNotify(2, 3, now = 100))
        assertTrue(t.shouldNotify(3, 3, now = 200))
    }

    @Test
    fun 済んだ数が変わらなければ出さない() {
        val t = ProgressThrottle(intervalMs = 1_000)
        t.shouldNotify(2, 10, now = 0)
        // 失敗した 1 枚のあとの知らせ（済んだ数は同じ）
        assertFalse(t.shouldNotify(2, 10, now = 5_000))
        // 全部済んだあとの知らせも、2 回目は出さない
        assertTrue(t.shouldNotify(10, 10, now = 6_000))
        assertFalse(t.shouldNotify(10, 10, now = 6_100))
    }
}
