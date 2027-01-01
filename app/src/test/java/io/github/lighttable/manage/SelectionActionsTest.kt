package io.github.lighttable.manage

import io.github.lighttable.exif.FileKind
import io.github.lighttable.manage.SelectionActions.DeleteKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionActionsTest {

    @Test
    fun 両方残すときは組の全員に同じ番号を付ける() {
        assertEquals(listOf("L1_2.DNG", "L1_2.JPG"), SelectionActions.numbered(listOf("L1.DNG", "L1.JPG"), setOf("l1.jpg")))
        assertEquals(listOf("L1_3.DNG", "L1_3.JPG"), SelectionActions.numbered(listOf("L1.DNG", "L1.JPG"), setOf("l1.jpg", "l1_2.dng")))
    }

    @Test
    fun 編集の書き出しは番号を_edit_の前に入れる() {
        assertEquals(
            listOf("L1_2.JPG", "L1_2_edit.JPG", "L1_2_edit2.JPG"),
            SelectionActions.numbered(listOf("L1.JPG", "L1_edit.JPG", "L1_edit2.JPG"), setOf("l1.jpg")),
        )
    }

    private fun kinds(vararg names: String) = names.toList()

    @Test
    fun 組がなければ削除のシートは出さない() {
        assertTrue(SelectionActions.deleteChoices(listOf(kinds("A.JPG"), kinds("B.JPG")), FileKind::of).isEmpty())
    }

    @Test
    fun 組があれば_すべて_JPG_だけ_RAW_だけ() {
        val c = SelectionActions.deleteChoices(listOf(kinds("A.DNG", "A.JPG", "A_edit.JPG"), kinds("B.JPG")), FileKind::of)
        assertEquals(listOf(DeleteKind.All, DeleteKind.JpgOnly, DeleteKind.RawOnly), c.map { it.kind })
        assertEquals(4, c[0].files.size)
        assertEquals(listOf("A.JPG", "A_edit.JPG", "B.JPG"), c[1].files)
        assertEquals(listOf("A.DNG"), c[2].files)
    }

    /** K-3：RAW がなければ「JPG だけ」は「すべて」と同じ中身か、動画だけを残す選び方になるので出さない */
    @Test
    fun RAW_がなければ_すべて_だけ() {
        val c = SelectionActions.deleteChoices(listOf(kinds("A.JPG", "A_edit.JPG")), FileKind::of)
        assertEquals(listOf(DeleteKind.All), c.map { it.kind })
        assertEquals(listOf(DeleteKind.All), SelectionActions.deleteChoices(listOf(kinds("A.JPG", "A_edit.JPG"), kinds("C.MP4")), FileKind::of).map { it.kind })
    }

    /** K-3：前は「JPG だけ」で、選んだ動画もゴミ箱に移っていた */
    @Test
    fun 動画は_JPG_だけにも_RAW_だけにも入らない() {
        val c = SelectionActions.deleteChoices(listOf(kinds("A.DNG", "A.JPG"), kinds("B.JPG"), kinds("C.MP4")), FileKind::of)
        assertEquals(listOf(DeleteKind.All, DeleteKind.JpgOnly, DeleteKind.RawOnly), c.map { it.kind })
        assertEquals(listOf("A.DNG", "A.JPG", "B.JPG", "C.MP4"), c[0].files)
        assertEquals(listOf("A.JPG", "B.JPG"), c[1].files)
        assertEquals(listOf("A.DNG"), c[2].files)
    }
}
