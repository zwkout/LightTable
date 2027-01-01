package io.github.lighttable.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** いちばん上まで開いたシートを、さらに上へ引いたときの伸び（2027-01-01 に利用者の指摘で直した） */
class SheetPullTest {

    @Test
    fun 引き始めから付いて動き_引くほど重くなり_上限を越えない() {
        val limit = 288f
        val at = (0..3000 step 10).map { rubberBand(it.toFloat(), limit) }
        assertEquals(0f, at.first(), 0f)
        assertTrue("引き始めは半分ほど付く", at[1] in 5f..5.5f)
        assertTrue("戻ることなく増える", at.zipWithNext().all { (a, b) -> b > a })
        assertTrue("だんだん重くなる", at.zipWithNext { a, b -> b - a }.zipWithNext().all { (a, b) -> b <= a + 0.001f })
        assertTrue(at.last() < limit)
    }

    @Test
    fun 上に余地のないシートは動かさない() {
        assertEquals(0f, rubberBand(500f, 0f), 0f)
    }
}
