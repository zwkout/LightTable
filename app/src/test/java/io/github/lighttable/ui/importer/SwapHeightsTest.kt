package io.github.lighttable.ui.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 取り込み先のシートの、中身を切り替えたときの高さ（半分の高さは 500） */
class SwapHeightsTest {

    private val h = swapHeights(cameras = 300, one = 900, folder = 850, half = 500)

    @Test
    fun 少ない中身は半分の高さまでで_多い中身は全部の高さまで引き上げられる() {
        assertEquals(500, h.at(toOne = 0f, toFolder = 0f))
        assertEquals(900, h.at(toOne = 1f, toFolder = 0f))
        assertEquals(850, h.at(toOne = 0f, toFolder = 1f))
        assertTrue(h.isShort(oneAlbum = false, choosing = false))
        assertFalse(h.isShort(oneAlbum = true, choosing = false))
        assertFalse(h.isShort(oneAlbum = false, choosing = true))
    }

    @Test
    fun どちらも半分に収まるなら_高いほうにそろえて変えない() {
        val low = swapHeights(cameras = 300, one = 420, folder = 0, half = 500)
        assertEquals(420, low.at(0f, 0f))
        assertEquals(420, low.at(1f, 0f))
    }

    @Test
    fun 入れ替わりの途中は_行き過ぎずにつながる() {
        val at = (0..20).map { h.at(it / 20f, 0f) }
        assertTrue(at.zipWithNext().all { (a, b) -> b >= a })
    }
}
