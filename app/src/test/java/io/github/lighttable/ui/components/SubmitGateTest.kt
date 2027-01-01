package io.github.lighttable.ui.components

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1 行のダイアログの決定を続けて押したとき（I-5） */
class SubmitGateTest {

    @Test
    fun 処理中に押しても_もう一度は走らない() = runTest {
        val gate = SubmitGate()
        var runs = 0
        var finished = 0
        val confirm: suspend () -> Boolean = { runs++; delay(100); finished++; false }
        gate.submit(this, confirm)
        runCurrent()
        assertTrue(gate.busy)
        gate.submit(this, confirm)
        advanceUntilIdle()
        // 前の作りでは 2 回目が 1 回目を取り消してもう一度走った（1 回目は終わらない）
        assertEquals(1, runs)
        assertEquals(1, finished)
        assertFalse(gate.busy)
    }

    @Test
    fun エラーで閉じなかったら_もう一度押せる() = runTest {
        val gate = SubmitGate()
        var runs = 0
        gate.submit(this) { runs++; false }
        advanceUntilIdle()
        gate.submit(this) { runs++; false }
        advanceUntilIdle()
        assertEquals(2, runs)
    }

    @Test
    fun 閉じると決まったあとは何もしない() = runTest {
        val gate = SubmitGate()
        var runs = 0
        gate.submit(this) { runs++; true }
        advanceUntilIdle()
        gate.submit(this) { runs++; true }
        advanceUntilIdle()
        assertEquals(1, runs)
        assertTrue(gate.busy)
    }
}
