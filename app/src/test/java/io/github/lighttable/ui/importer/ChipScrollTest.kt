package io.github.lighttable.ui.importer

import org.junit.Assert.assertEquals
import org.junit.Test

/** 選んだ機種のチップを見えるところへ流す位置（SPEC 4.2） */
class ChipScrollTest {
    @Test
    fun 全部見えていれば動かさない() {
        assertEquals(50, chipScrollTarget(current = 50, viewport = 400, start = 50, end = 450, peek = 24))
    }

    @Test
    fun 右に切れていれば_隣がのぞくところまで流す() {
        assertEquals(124, chipScrollTarget(current = 0, viewport = 400, start = 380, end = 500, peek = 24))
    }

    @Test
    fun 左に切れていれば戻す() {
        assertEquals(76, chipScrollTarget(current = 200, viewport = 400, start = 100, end = 260, peek = 24))
    }

    @Test
    fun 左端より前へは戻さない() {
        assertEquals(0, chipScrollTarget(current = 200, viewport = 400, start = 10, end = 90, peek = 24))
    }

    @Test
    fun 行より長いチップは先頭をそろえる() {
        assertEquals(276, chipScrollTarget(current = 0, viewport = 400, start = 300, end = 900, peek = 24))
    }

    @Test
    fun 行とほぼ同じ長さのチップでも先頭は切らない() {
        assertEquals(300, chipScrollTarget(current = 0, viewport = 400, start = 300, end = 695, peek = 24))
    }
}
