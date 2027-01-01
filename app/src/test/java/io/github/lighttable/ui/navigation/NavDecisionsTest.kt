package io.github.lighttable.ui.navigation

import io.github.lighttable.data.media.MediaAccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 画面の骨組みの判断（棚卸し J-7・J-14・J-19） */
class NavDecisionsTest {

    @Test
    fun 許可を取り消されて写真一覧のまま戻ったら_ライブラリまで戻す() {
        assertTrue(returnsToLibrary(MediaAccess.Denied, topIsHome = false))
    }

    @Test
    fun ライブラリか初回の説明なら_そのまま() {
        assertFalse(returnsToLibrary(MediaAccess.Denied, topIsHome = true))
    }

    @Test
    fun 許可があれば_一部だけでも_そのまま() {
        assertFalse(returnsToLibrary(MediaAccess.Partial, topIsHome = false))
        assertFalse(returnsToLibrary(MediaAccess.Full, topIsHome = false))
    }

    @Test
    fun 取り込みが待っているか動いていれば_インポートの代わりにその進捗を開く() {
        assertEquals(ImportProgressRoute(7), importRouteFor(7))
        assertEquals(ImportRoute, importRouteFor(null))
    }

    @Test
    fun 通知から開くとき_インポートがもう開いていれば_作り直さずそこへ戻る() {
        assertTrue(reusesImport(activeJob = null, importStacked = true))
    }

    @Test
    fun 通知から開くとき_インポートが開いていなければ_新しく開く() {
        assertFalse(reusesImport(activeJob = null, importStacked = false))
    }

    @Test
    fun 通知から開くとき_取り込み中なら_インポートが開いていても進捗を開く() {
        assertFalse(reusesImport(activeJob = 7, importStacked = true))
        assertFalse(reusesImport(activeJob = 7, importStacked = false))
    }

    @Test
    fun 取り込み中の通知から開くとき_インポートの画面が開いていればそこへ戻り_なければ進捗を開く() {
        assertEquals(ProgressOpening.BackToImport, progressOpening(activeJob = 7, importStacked = true))
        assertEquals(ProgressOpening.Open, progressOpening(activeJob = 7, importStacked = false))
    }

    @Test
    fun 取り込み中の通知から開くとき_もう終わっていれば何も開かない() {
        assertEquals(ProgressOpening.Nothing, progressOpening(activeJob = null, importStacked = true))
        assertEquals(ProgressOpening.Nothing, progressOpening(activeJob = null, importStacked = false))
    }
}
