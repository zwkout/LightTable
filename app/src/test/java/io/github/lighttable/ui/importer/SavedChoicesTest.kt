package io.github.lighttable.ui.importer

import android.app.Application
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import io.github.lighttable.data.repo.RawJpgMode
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** インポートで選んだものを、プロセスが終わっても戻す（棚卸し F-9） */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class SavedChoicesTest {

    /** プロセスが終わって作り直したときの SavedStateHandle（入れた値だけが残る） */
    private fun restarted(h: SavedStateHandle) = SavedStateHandle(h.keys().associateWith { h.get<Any?>(it) })

    @Test
    fun 選んだ写真_取り込み先_タグ_機種_絞り込み_取り込み方を戻す() {
        val ch = ImportChoices(
            selected = setOf(Uri.parse("content://sd/A.JPG"), Uri.parse("content://sd/B.DNG")),
            newOnly = true,
            mode = RawJpgMode.JpgOnly,
            destAlbumId = 7,
            destChosen = true,
            tagIds = setOf(3, 5),
            camera = "LEICA M (Typ 262)",
            oneAlbum = true,
            // null は機種の分からない写真
            cameraDests = mapOf("LEICA M (Typ 262)" to 7L, null to 8L),
            source = "1411-C46D",
        )
        val h = SavedStateHandle()
        SavedChoices.write(h, ch)

        assertEquals(ch, SavedChoices.read(restarted(h), ImportChoices()))
    }

    @Test
    fun 取り込み先と機種が決まっていなければ_決まっていないまま戻す() {
        val ch = ImportChoices(mode = RawJpgMode.RawOnly)
        val h = SavedStateHandle()
        SavedChoices.write(h, ch)

        assertEquals(ch, SavedChoices.read(restarted(h), ImportChoices()))
    }

    @Test
    fun 何も残っていなければ初めの値() {
        val initial = ImportChoices(mode = RawJpgMode.Both)
        assertEquals(initial, SavedChoices.read(SavedStateHandle(), initial))
    }
}
