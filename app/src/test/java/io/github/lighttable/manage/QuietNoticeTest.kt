package io.github.lighttable.manage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 3 秒以内に終わる作業は、進み具合も完了も通知を出さない（棚卸し G-20。2026-12-08 に利用者が決めた） */
class QuietNoticeTest {

    @Test
    fun 三秒以内に終われば進み具合も完了も出さない() {
        val q = QuietNotice(startedAt = 10_000)
        assertFalse(q.progress(now = 11_000))
        assertFalse(q.progress(now = 13_000))
        assertFalse(q.finished(now = 13_000))
    }

    @Test
    fun 三秒を超えたら進み具合を出し_終わったら完了を出す() {
        val q = QuietNotice(startedAt = 10_000)
        assertFalse(q.progress(now = 12_000))
        assertTrue(q.progress(now = 13_001))
        assertTrue(q.finished(now = 20_000))
    }

    @Test
    fun 進み具合の知らせがなくても三秒を超えて終われば完了を出す() {
        // 1 枚が大きくて、3 秒のあいだ済んだ数が変わらなかった
        assertTrue(QuietNotice(startedAt = 10_000).finished(now = 14_000))
    }

    @Test
    fun 一度出した進み具合は_そのあと出し続けて完了も出す() {
        val q = QuietNotice(startedAt = 10_000)
        assertTrue(q.progress(now = 13_500))
        // 時計が戻っても（同じ作業のうちは）出したまま
        assertTrue(q.progress(now = 12_000))
        assertTrue(q.finished(now = 12_000))
    }
}
