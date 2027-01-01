package io.github.lighttable.data.media

import org.junit.Assert.assertEquals
import org.junit.Test

/** アプリが裏にいるあいだの索引の更新の依頼（SPEC 3.3） */
class ForegroundGateTest {
    private var sent = 0
    private val gate = ForegroundGate { sent++ }

    @Test
    fun 裏にいるあいだの依頼は貯めて_前に出たときに_1_回だけ渡す() {
        gate.request()
        gate.request()
        assertEquals(0, sent)
        gate.setForeground(true)
        assertEquals(1, sent)
        // 渡したあとは貯めていない
        gate.setForeground(false)
        gate.setForeground(true)
        assertEquals(1, sent)
    }

    @Test
    fun 前にいるあいだの依頼はすぐ渡す() {
        gate.setForeground(true)
        gate.request()
        gate.request()
        assertEquals(2, sent)
        gate.setForeground(false)
        gate.request()
        assertEquals(2, sent)
    }
}
