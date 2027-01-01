package io.github.lighttable.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditNamingTest {

    @Test
    fun 元の名前に_edit_を付けて_拡張子は元の大文字小文字に合わせる() {
        assertEquals("L1004124_edit.JPG", EditNaming.next("L1004124.JPG", emptyList()))
        assertEquals("L1004124_edit.JPG", EditNaming.next("L1004124.DNG", emptyList()))
        assertEquals("img_1_edit.jpg", EditNaming.next("img_1.heic", emptyList()))
    }

    @Test
    fun 重なれば番号を足す_大文字小文字は区別しない() {
        assertEquals("L1_edit2.JPG", EditNaming.next("L1.JPG", listOf("l1_edit.jpg")))
        assertEquals("L1_edit3.JPG", EditNaming.next("L1.JPG", listOf("L1_edit.JPG", "L1_edit2.JPG", "L1.JPG")))
    }

    @Test
    fun 編集済みから作るときも元の名前から数える() {
        assertEquals("L1_edit2.JPG", EditNaming.next("L1_edit.JPG", listOf("L1_edit.JPG")))
    }

    /** C-10：MediaStore が付けた `(1)` の名前は、元の写真と組にならない */
    @Test
    fun 組になる名前か() {
        assertTrue(EditNaming.pairsWith("L1_edit.JPG", "L1.DNG"))
        assertTrue(EditNaming.pairsWith("l1_edit2.jpg", "L1_edit.JPG"))
        assertFalse(EditNaming.pairsWith("L1_edit (1).JPG", "L1.DNG"))
        assertFalse(EditNaming.pairsWith("L2_edit.JPG", "L1.DNG"))
    }
}
