package io.github.lighttable.ui.format

import org.junit.Assert.assertEquals
import org.junit.Test

/** 動画の長さの札（SPEC 4.2・4.3） */
class DurationTest {
    @Test
    fun 分と秒() {
        assertEquals("0:08", formatDuration(8_900))
        assertEquals("12:05", formatDuration(725_000))
    }

    @Test
    fun 一時間を超えたら時間も出す() {
        assertEquals("1:02:03", formatDuration(3_723_000))
    }
}
