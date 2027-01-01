package io.github.lighttable.edit

import android.app.Application
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** C-9：書き出しでビットマップを確保できないときは、1/2 に縮めて読み直し、それでも駄目なら保存の失敗にする */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class HalveOnOutOfMemoryTest {

    @Test
    fun 確保できればそのまま() {
        val tried = mutableListOf<Int>()
        assertEquals("1", PhotoEditor.halveOnOutOfMemory(1) { s -> tried += s; "$s" })
        assertEquals(listOf(1), tried)
    }

    @Test
    fun 確保できなければ_1_2_に縮めて読み直す() {
        val tried = mutableListOf<Int>()
        val r = PhotoEditor.halveOnOutOfMemory(2) { s ->
            tried += s
            if (s < 4) throw OutOfMemoryError() else "$s"
        }
        assertEquals("4", r)
        assertEquals(listOf(2, 4), tried)
    }

    @Test
    fun 縮めても駄目なら保存の失敗() {
        val tried = mutableListOf<Int>()
        assertThrows(IOException::class.java) {
            PhotoEditor.halveOnOutOfMemory(1) { s -> tried += s; throw OutOfMemoryError() }
        }
        assertEquals(listOf(1, 2), tried)
    }
}
