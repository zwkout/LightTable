package io.github.lighttable.ui.components

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** 索引を作っているあいだの進捗バー：短い索引では出さない（一瞬だけ光らないように） */
class DelayedProgressBarTest {

    @Test
    fun 少し待っても続いているときだけ出し_終わったらすぐ消す() = runTest {
        val busy = MutableStateFlow(false)
        val shown = ArrayList<Boolean>()
        val job = launch { busy.shownAfter(500).collect { shown += it } }
        runCurrent()
        assertEquals(listOf(false), shown)

        // 短い索引：待つあいだに終わったので出さない
        busy.value = true
        advanceTimeBy(300); runCurrent()
        busy.value = false
        advanceTimeBy(1_000); runCurrent()
        assertEquals(listOf(false), shown)

        // 長い索引：待ったあとに出し、終わったら消す
        busy.value = true
        advanceTimeBy(499); runCurrent()
        assertEquals(listOf(false), shown)
        advanceTimeBy(2); runCurrent()
        assertEquals(listOf(false, true), shown)
        busy.value = false
        runCurrent()
        assertEquals(listOf(false, true, false), shown)
        job.cancel()
    }
}
