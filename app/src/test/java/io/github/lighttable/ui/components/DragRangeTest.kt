package io.github.lighttable.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** なぞって選ぶ範囲の決め方（I-14、I-16） */
class DragRangeTest {
    private val order = (1..10).toList()
    private val all: (Int) -> Boolean = { true }

    @Test
    fun 下へなぞると始めた写真から今の写真までを選ぶ() {
        val r = DragRange(3, emptySet(), all)
        assertEquals(setOf(3), r.selectionTo(3, order, all))
        assertEquals(setOf(3, 4, 5, 6), r.selectionTo(6, order, all))
    }

    @Test
    fun 逆向きになぞっても範囲になる() {
        val r = DragRange(6, setOf(9), all)
        assertEquals(setOf(4, 5, 6, 9), r.selectionTo(4, order, all))
    }

    @Test
    fun 範囲から外れた写真はなぞる前に戻る() {
        val r = DragRange(3, setOf(5, 9), all)
        assertEquals(setOf(3, 4, 5, 6, 7, 9), r.selectionTo(7, order, all))
        // 戻ると、6・7 は外れ、前から選んでいた 5 は残る
        assertEquals(setOf(3, 4, 5, 9), r.selectionTo(4, order, all))
    }

    @Test
    fun 選ばれた写真から始めると外す() {
        val r = DragRange(3, setOf(2, 3, 4, 5), all)
        assertEquals(setOf(2), r.selectionTo(5, order, all))
    }

    @Test
    fun 選べない写真は範囲に入っても変えない() {
        val newOnes: (Int) -> Boolean = { it % 2 == 1 }
        val r = DragRange(1, emptySet(), newOnes)
        assertEquals(setOf(1, 3, 5), r.selectionTo(6, order, newOnes))
    }

    @Test
    fun 選べない写真から始めると選ぶ側になる() {
        val none: (Int) -> Boolean = { it != 2 }
        val r = DragRange(2, setOf(2), none)
        assertEquals(setOf(2, 3, 4), r.selectionTo(4, order, none))
    }

    @Test
    fun 同じ写真の上で動いても作り直さない() {
        val r = DragRange(3, emptySet(), all)
        r.selectionTo(5, order, all)
        assertNull(r.selectionTo(5, order, all))
        assertEquals(setOf(3, 4, 5, 6), r.selectionTo(6, order, all))
    }

    @Test
    fun 並びにない写真では知らせない() {
        val r = DragRange(3, emptySet(), all)
        assertNull(r.selectionTo(42, order, all))
    }
}
