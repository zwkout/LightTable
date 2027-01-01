package io.github.lighttable.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 拡大の限りを越えてつまんだときの重さ（SPEC 4.8 のピンチ） */
class ZoomRubberTest {

    @Test
    fun 等倍から_10_倍まではそのまま() {
        for (s in listOf(1f, 2.5f, 7f, 10f)) {
            assertEquals(s, rubber(s), 0f)
            assertEquals(s, unrubber(s), 0f)
        }
    }

    @Test
    fun 越えるほど重くなり_上は_10_倍の_1_3_倍_下は等倍の_0_7_倍を越えない() {
        val over = listOf(11f, 15f, 30f, 1000f).map(::rubber)
        over.zipWithNext().forEach { (a, b) -> assertTrue(a < b) }
        over.forEach { assertTrue(it > 10f && it < 13f) }
        val under = listOf(0.9f, 0.5f, 0.1f, 0.001f).map(::rubber)
        under.zipWithNext().forEach { (a, b) -> assertTrue(a > b) }
        under.forEach { assertTrue(it < 1f && it > 0.7f) }
    }

    @Test
    fun 弱めた倍率から元の倍率へ戻せる() {
        for (raw in listOf(0.3f, 0.8f, 12f, 20f)) {
            assertEquals(raw, unrubber(rubber(raw)), raw * 1e-3f)
        }
    }
}
