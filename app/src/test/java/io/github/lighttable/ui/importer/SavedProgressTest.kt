package io.github.lighttable.ui.importer

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 取り込みを始めたあと、インポートの画面の中に出す進捗を、プロセスが終わっても戻す（予測型の戻る。2026-12-03 に利用者が決めた） */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class SavedProgressTest {

    private fun restarted(h: SavedStateHandle) = SavedStateHandle(h.keys().associateWith { h.get<Any?>(it) })

    @Test
    fun 出している進捗を戻す() {
        val h = SavedStateHandle()
        SavedProgress.write(h, ImportViewModel.Started(12))
        assertEquals(ImportViewModel.Started(12), SavedProgress.read(restarted(h)))
    }

    @Test
    fun 中止して消したら戻さない() {
        val h = SavedStateHandle()
        SavedProgress.write(h, ImportViewModel.Started(12))
        SavedProgress.write(h, null)
        assertNull(SavedProgress.read(restarted(h)))
    }
}
