package io.github.lighttable.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** 横に流れるチップの行で、フォーカスの枠まで見えるように流す量（MASTER 4.1） */
class RingScrollTest {
    @Test
    fun 枠まで見えていれば動かさない() {
        assertEquals(0f, ringScrollDistance(offset = 8f, size = 100f, containerSize = 200f, room = 8f), 0f)
    }

    @Test
    fun 右端では枠の分だけ余分に流す() {
        assertEquals(8f, ringScrollDistance(offset = 100f, size = 100f, containerSize = 200f, room = 8f), 0f)
    }

    @Test
    fun 左端では枠の分だけ余分に戻す() {
        assertEquals(-8f, ringScrollDistance(offset = 0f, size = 100f, containerSize = 200f, room = 8f), 0f)
    }

    @Test
    fun 行より長いチップは先頭をそろえる() {
        assertEquals(42f, ringScrollDistance(offset = 50f, size = 300f, containerSize = 200f, room = 8f), 0f)
    }
}
