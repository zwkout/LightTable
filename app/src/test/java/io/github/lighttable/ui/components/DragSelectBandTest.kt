package io.github.lighttable.ui.components

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** なぞって選ぶときの自動スクロールと、指の下の写真を拾う位置（I-2） */
class DragSelectBandTest {
    // 高さ 1000 のグリッドの下 200 が、操作バーとナビゲーションバーの裏
    private val band = DragSelectBand(top = 0f, bottom = 800f, edge = 100f, maxSpeed = 10f)

    @Test
    fun 見えている最後の行の近くで流れ始める() {
        // 前はグリッドの枠の下端（1000）から測っていたので、800 の手前では流れなかった
        assertTrue(band.speed(750f, armed = true) > 0f)
        assertEquals(5f, band.speed(750f, armed = true), 0.001f)
        assertEquals(0f, band.speed(650f, armed = true), 0.001f)
    }

    @Test
    fun 操作バーの裏では最も速く流す() {
        assertEquals(10f, band.speed(800f, armed = true), 0.001f)
        assertEquals(10f, band.speed(950f, armed = true), 0.001f)
    }

    @Test
    fun 上の端では上へ流す() {
        assertEquals(-5f, band.speed(50f, armed = true), 0.001f)
        assertEquals(-10f, band.speed(-20f, armed = true), 0.001f)
    }

    @Test
    fun 指を動かすまでは流さない() {
        assertEquals(0f, band.speed(790f, armed = false), 0.001f)
        assertEquals(0f, band.speed(10f, armed = false), 0.001f)
    }

    @Test
    fun 裏に隠れた写真は拾わず_見えている端の写真を拾う() {
        assertEquals(799f, band.pick(900f), 0.001f)
        assertEquals(500f, band.pick(500f), 0.001f)
        assertEquals(0f, band.pick(-30f), 0.001f)
    }

    @Test
    fun グリッドがずれても動いた量は0() {
        // 写真一覧で選び始めるとヘッダーが出て、グリッドが 117dp（ここでは 300px）下がる。指は止まったまま、
        // グリッドの中の指の位置だけが 300 上へ変わる。前は位置の差で「動かした」としていたので、上の帯で流れ始めた（I-1）
        val begin = Offset(200f, 120f)
        val now = Offset(200f, 120f - 300f)
        assertEquals(0f, fingerTravel(begin, Offset(0f, 400f), now, Offset(0f, 700f)), 0.001f)
        // ±2px の揺れも touchSlop（約 8dp）には届かない
        assertEquals(2f, fingerTravel(begin, Offset(0f, 400f), now + Offset(0f, 2f), Offset(0f, 700f)), 0.001f)
    }

    @Test
    fun 指を本当に動かすまでは範囲を変えない() {
        // 選び始めにグリッドが下がり、指がグリッドの上（ヘッダーの上）に出ても、帯の上端へ寄せて拾わない。
        // 前は ±2px の揺れで、見えている先頭の行までが範囲に入った（I-1 の残り）
        assertEquals(null, band.pickWhileDragging(-120f, armed = false))
        assertEquals(null, band.pickWhileDragging(300f, armed = false))
        // 動かしたあとは、今までどおり帯の端へ寄せて拾う（自動スクロール中に端の写真を拾う）
        assertEquals(0f, band.pickWhileDragging(-120f, armed = true))
        assertEquals(300f, band.pickWhileDragging(300f, armed = true))
    }

    @Test
    fun 指を動かした量はそのまま() {
        val origin = Offset(0f, 400f)
        assertEquals(50f, fingerTravel(Offset(10f, 10f), origin, Offset(40f, 50f), origin), 0.001f)
    }

    @Test
    fun 下の余白がなければ枠の下端まで() {
        val plain = DragSelectBand(top = 0f, bottom = 1000f, edge = 100f, maxSpeed = 10f)
        assertEquals(0f, plain.speed(850f, armed = true), 0.001f)
        assertEquals(5f, plain.speed(950f, armed = true), 0.001f)
        assertEquals(999f, plain.pick(1000f), 0.001f)
    }
}
