package io.github.lighttable.ui.folders

import io.github.lighttable.data.media.DeviceFolder
import org.junit.Assert.assertEquals
import org.junit.Test

/** 「フォルダを表示」の選んだ数（棚卸し J-8） */
class FolderPickerStateTest {

    private fun item(path: String) = FolderItem(DeviceFolder(1, path, 3, null), emptyList())

    @Test
    fun 選んだ数は_行に出ているフォルダのうち選んだものだけを数える() {
        // 取り込み先のシートで作ったまだ空の登録アルバム（DCIM/New/）は、端末のフォルダの一覧にない
        val s = FolderPickerState(listOf(item("DCIM/A/"), item("DCIM/B/")), selected = setOf("DCIM/A/", "DCIM/B/", "DCIM/New/"))
        assertEquals(2, s.shownSelected)
    }

    @Test
    fun 読み込み中は_0() {
        assertEquals(0, FolderPickerState(null, selected = setOf("DCIM/A/")).shownSelected)
    }
}
