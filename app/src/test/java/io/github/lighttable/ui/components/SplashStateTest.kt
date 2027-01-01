package io.github.lighttable.ui.components

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 開いてすぐの動きが、起動画面の消え始めを待つ（MASTER 3.7） */
@OptIn(ExperimentalCoroutinesApi::class)
class SplashStateTest {
    @Test
    fun 起動画面が消え始めるまで待つ() = runTest {
        val splash = SplashState()
        var started = false
        launch { splash.awaitLeaving(); started = true }
        advanceTimeBy(100)
        splash.phase.value = SplashState.Phase.Covering
        advanceTimeBy(700)
        runCurrent()
        assertFalse(started)
        splash.phase.value = SplashState.Phase.Leaving
        runCurrent()
        assertTrue(started)
    }

    @Test
    fun 起動画面が出なければ_少し待って進む() = runTest {
        SplashState().awaitLeaving()
        assertEquals(300L, currentTime)
    }

    @Test
    fun もう消えていれば待たない() = runTest {
        SplashState().apply { phase.value = SplashState.Phase.Leaving }.awaitLeaving()
        assertEquals(0L, currentTime)
    }
}
