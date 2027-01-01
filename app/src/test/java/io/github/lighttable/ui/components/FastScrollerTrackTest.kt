package io.github.lighttable.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** 早送りのつまみの位置と、その逆（I-3） */
class FastScrollerTrackTest {
    // 高さ 1000 の帯。上 24 がステータスバー、下 120 がナビゲーションバーと操作バーの裏。つまみは 48
    private val track = ScrollerTrack(top = 24f, bottom = 880f, thumb = 48f)

    @Test
    fun つまみは上下の余白の内側だけを動く() {
        assertEquals(24f, track.thumbTop(0f), 0.001f)
        // 末尾でもつまみの下端は 880（操作バーの上）。前は帯の下端 1000 まで下りて裏に入っていた
        assertEquals(880f - 48f, track.thumbTop(1f), 0.001f)
    }

    @Test
    fun 余白の外へ引いても端で止まる() {
        assertEquals(0f, track.fractionAt(0f), 0.001f)
        assertEquals(1f, track.fractionAt(990f), 0.001f)
    }

    @Test
    fun 位置からつまみへ_つまみから位置へで同じ項目に戻る() {
        val total = 5_000
        val visible = 36
        for (first in listOf(0, 1, 17, 2_500, 4_963, total - visible)) {
            val f = scrollerFraction(first, total, visible)
            val back = scrollerIndex(track.fractionAt(track.thumbTop(f)), total, visible)
            assertEquals(first, back)
        }
    }

    @Test
    fun 一覧が画面に収まるときは先頭() {
        assertEquals(0f, scrollerFraction(0, 10, 12), 0.001f)
        assertEquals(0, scrollerIndex(0.7f, 10, 12))
    }

    @Test
    fun 帯がつまみより短いときは先頭に置く() {
        val short = ScrollerTrack(top = 24f, bottom = 60f, thumb = 48f)
        assertEquals(24f, short.thumbTop(1f), 0.001f)
        assertEquals(0f, short.fractionAt(100f), 0.001f)
    }
}
