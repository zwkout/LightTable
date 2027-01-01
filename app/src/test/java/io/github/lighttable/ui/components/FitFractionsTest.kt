package io.github.lighttable.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** 比率そのまま表示の大きさ：長い辺をマスいっぱいにし、比率を保つ */
class FitFractionsTest {

    private fun assertFit(aspect: Float, w: Float, h: Float) {
        val (fw, fh) = fitFractions(aspect)
        assertEquals("幅", w, fw, 0.005f)
        assertEquals("高さ", h, fh, 0.005f)
    }

    @Test
    fun 横長_3対2は_100と67() = assertFit(3f / 2f, 1f, 0.667f)

    @Test
    fun 縦長_2対3は_67と100() = assertFit(2f / 3f, 0.667f, 1f)

    @Test
    fun 正方形はマスいっぱい() = assertFit(1f, 1f, 1f)

    @Test
    fun 比率を保つ() {
        listOf(0.5f, 0.75f, 0.9f, 1f, 1.1f, 1.33f, 1.5f, 1.78f, 3f).forEach { a ->
            val (w, h) = fitFractions(a)
            assert(w <= 1f && h <= 1f) { "aspect=$a" }
            assertEquals("aspect=$a の比率", a, w / h, 0.001f)
        }
    }
}
