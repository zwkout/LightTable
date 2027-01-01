package io.github.lighttable.ui.edit

import org.junit.Assert.assertEquals
import org.junit.Test

/** 編集を開いたまま、ほかの画面へ移るよう頼まれたとき（SD の通知からインポートを開く。J-1） */
class EditLeaveTest {

    @Test
    fun 変更があれば_破棄の確認を出す() {
        assertEquals(EditLeave.Confirm, editLeave(loaded = true, changed = true, saving = false))
    }

    @Test
    fun 変更がなければ_すぐ移る() {
        assertEquals(EditLeave.Leave, editLeave(loaded = true, changed = false, saving = false))
    }

    @Test
    fun 保存中なら_すぐ移る_保存は最後まで走る() {
        assertEquals(EditLeave.Leave, editLeave(loaded = true, changed = true, saving = true))
    }

    @Test
    fun 写真を読み終えるまでは待つ_戻した編集の途中を確かめずに捨てない() {
        assertEquals(EditLeave.Wait, editLeave(loaded = false, changed = false, saving = false))
    }
}
