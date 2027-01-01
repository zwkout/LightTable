package io.github.lighttable.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** ライブラリの行の写真：どの行も同じ高さで、行の幅いっぱいに並べるときの枚数（SPEC 4.1） */
class StripFitTest {
    private fun fit(vararg aspects: Float, width: Float = 372f) = stripFit(aspects.toList(), width, gap = 3f, height = 116f)

    /** 並べた写真の、切り取られる割合 */
    private fun cropped(aspects: List<Float>, width: Float = 372f): Float {
        val f = stripFit(aspects, width, gap = 3f, height = 116f)
        val stretch = (width - 3f * (f.count - 1)) / (116f * aspects.take(f.count).sum())
        return 1f - minOf(stretch, 1f / stretch)
    }

    private val l = 3f / 2f
    private val p = 2f / 3f

    @Test
    fun 横長は_2_枚_縦長は_5_枚で行がうまる() {
        assertEquals(StripFit(2, fills = true), fit(l, l, l, l, l))
        assertEquals(StripFit(5, fills = true), fit(p, p, p, p, p, p))
    }

    @Test
    fun 向きが混ざるときは_切り取りの少ない枚数を選ぶ() {
        assertEquals(StripFit(3, fills = true), fit(p, l, l, p))
        // 4 枚では横が 24% 切れるので、上下が 10% 切れる 3 枚にする
        assertEquals(StripFit(3, fills = true), fit(p, p, l, l))
    }

    @Test
    fun 縦横_3_2_の写真なら_どの並びでも切り取りは_15_パーセントまで() {
        repeat(1 shl 6) { bits ->
            val aspects = List(6) { if (bits shr it and 1 == 0) l else p }
            assertTrue("$aspects", cropped(aspects) <= 0.15f)
        }
    }

    @Test
    fun 写真が足りなければ_切り取らずに左から並べる() {
        assertEquals(StripFit(1, fills = false), fit(l))
        assertEquals(StripFit(2, fills = false), fit(p, p))
        assertEquals(StripFit(2, fills = false), fit(p, l))
    }

    @Test
    fun 足りない幅がわずかなら_行の幅いっぱいに広げる() {
        assertEquals(StripFit(2, fills = true), fit(l, l))
        assertEquals(StripFit(3, fills = true), fit(p, p, l))
    }

    @Test
    fun 行の広い窓では_枚数が増える() {
        assertTrue(fit(l, l, l, l, l, l, l, l, width = 1179f).count > 5)
    }

    @Test
    fun 極端な比率は_限りに収める() {
        assertEquals(3f, stripAspect(8f), 0f)
        assertEquals(0.4f, stripAspect(0.1f), 0f)
        assertEquals(1.5f, stripAspect(Float.NaN), 0f)
        assertEquals(l, stripAspect(l), 0f)
    }
}
