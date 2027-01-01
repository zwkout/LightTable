package io.github.lighttable.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** 写真を選び直すかの判断（ShuffleTiming。SPEC 4.5） */
class WidgetRulesTest {
    private val zone: ZoneId = ZoneOffset.ofHours(9)
    private val minute = 60_000L

    private fun at(text: String): Long = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    private val off = ScreenState(interactive = false, locked = true)
    private val lockedOn = ScreenState(interactive = true, locked = true)
    private val inUse = ScreenState(interactive = true, locked = false)

    private fun decide(shuffle: WidgetShuffle, last: Long?, now: Long, screen: ScreenState = off, seen: Boolean = false) =
        ShuffleTiming.decide(shuffle, last, now, screen, seen, zone)

    private fun due(shuffle: WidgetShuffle, last: Long?, now: Long, interactive: Boolean = false) =
        decide(shuffle, last, now, if (interactive) inUse else off).reshuffle

    @Test
    fun ロック解除は使っている最中は入れ替えず_解けたのを見たらロック中に1回だけ選び直す() {
        val now = at("2026-11-17T12:00:00")
        assertEquals(
            "使っている最中は選び直さず、解けたのを覚える",
            ShuffleDecision(reshuffle = false, seenUnlocked = true),
            decide(WidgetShuffle.Unlock, now - 120 * minute, now, inUse, seen = false),
        )
        assertEquals(
            "画面が消えて、解けたのを見ていれば、前からすぐでも選び直す",
            ShuffleDecision(reshuffle = true, seenUnlocked = false),
            decide(WidgetShuffle.Unlock, now - 2 * minute, now, off, seen = true),
        )
        assertEquals(
            "画面がついていてもロック中（つけた直後）なら選び直す",
            ShuffleDecision(reshuffle = true, seenUnlocked = false),
            decide(WidgetShuffle.Unlock, now - 30 * minute, now, lockedOn, seen = true),
        )
        assertEquals(
            "選び直したあと、解けるまでは何度見回ってもそのまま",
            ShuffleDecision(reshuffle = false, seenUnlocked = false),
            decide(WidgetShuffle.Unlock, now - 30 * minute, now, off, seen = false),
        )
        assertTrue("解けたのを見逃していても、1 時間たてば選び直す（保険）", decide(WidgetShuffle.Unlock, now - 60 * minute, now, off, seen = false).reshuffle)
        assertFalse("保険でも、使っている最中は入れ替えない", decide(WidgetShuffle.Unlock, now - 600 * minute, now, inUse, seen = true).reshuffle)
        assertTrue("まだ選んでいなくて、ロック中なら", decide(WidgetShuffle.Unlock, null, now, off, seen = false).reshuffle)
        assertFalse("まだ選んでいなくても、使っている最中なら入れ替えない", decide(WidgetShuffle.Unlock, null, now, inUse).reshuffle)
    }

    @Test
    fun 一時間ごと_毎日は解けたのを見たかを変えない() {
        val now = at("2026-11-17T12:00:00")
        assertEquals(ShuffleDecision(false, true), decide(WidgetShuffle.Hourly, now - 10 * minute, now, inUse, seen = true))
        assertEquals(ShuffleDecision(false, true), decide(WidgetShuffle.Daily, now - 10 * minute, now, off, seen = true))
    }

    @Test
    fun 一時間ごとは前から1時間_数分早くてもよい_画面の状態は見ない() {
        val now = at("2026-11-17T12:00:00")
        assertTrue(due(WidgetShuffle.Hourly, now - 60 * minute, now, interactive = true))
        assertTrue("5 分早くても", due(WidgetShuffle.Hourly, now - 55 * minute, now))
        assertFalse("それより早いと選び直さない", due(WidgetShuffle.Hourly, now - 50 * minute, now))
        assertFalse(due(WidgetShuffle.Hourly, now - 15 * minute, now))
        assertTrue("まだ選んでいない", due(WidgetShuffle.Hourly, null, now, interactive = true))
    }

    @Test
    fun 毎日は端末の時刻の日付が変わったら() {
        assertFalse("同じ日のうちは選び直さない", due(WidgetShuffle.Daily, at("2026-11-17T00:10:00"), at("2026-11-17T23:50:00")))
        assertTrue("日付が変われば、たった時間が短くても", due(WidgetShuffle.Daily, at("2026-11-17T23:50:00"), at("2026-11-18T00:05:00"), interactive = true))
        assertTrue(due(WidgetShuffle.Daily, at("2026-11-15T09:00:00"), at("2026-11-17T08:00:00")))
        // 日付は端末の時刻（タイムゾーン）で数える：UTC では日付をまたいでいても（23:30 → 0:30）、+9 時間では同じ日
        assertFalse(due(WidgetShuffle.Daily, at("2026-11-17T08:30:00"), at("2026-11-17T09:30:00")))
    }

    @Test
    fun 時計が戻ったら選び直して数え直す() {
        val now = at("2026-11-17T12:00:00")
        assertTrue(due(WidgetShuffle.Hourly, now + 30 * minute, now))
        assertTrue(due(WidgetShuffle.Daily, now + 30 * minute, now))
        assertTrue(due(WidgetShuffle.Unlock, now + 30 * minute, now))
        assertFalse("ロック解除は、それでも使っている最中は入れ替えない", due(WidgetShuffle.Unlock, now + 30 * minute, now, interactive = true))
    }

    @Test
    fun 見回りの間隔はロック解除があれば15分_なければ60分() {
        assertEquals(15L, ShuffleTiming.tickMinutes(listOf(WidgetShuffle.Daily, WidgetShuffle.Unlock)))
        assertEquals(60L, ShuffleTiming.tickMinutes(listOf(WidgetShuffle.Hourly, WidgetShuffle.Daily)))
        assertEquals(60L, ShuffleTiming.tickMinutes(emptyList()))
    }
}
