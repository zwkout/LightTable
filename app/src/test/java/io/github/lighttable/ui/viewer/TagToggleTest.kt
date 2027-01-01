package io.github.lighttable.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

/** ビューアのタグの付け外し（H-1） */
class TagToggleTest {

    @Test
    fun 付いているタグは外し_付いていないタグは付ける() {
        assertEquals(TagToggle(photoId = 1, tagId = 7, attach = false), tagToggle(1, 7, attached = listOf(7, 8)))
        assertEquals(TagToggle(photoId = 1, tagId = 9, attach = true), tagToggle(1, 9, attached = listOf(7, 8)))
    }

    @Test
    fun シートを開いた写真から外したタグを_もう一度押すと同じ写真に付け直す() {
        // タグの一覧から開いたビューアで、写真 1 からタグ 7 を外すと、写真 1 は一覧から消えてビューアは写真 2 へ移る。
        // シートは写真 1 に結びついたままなので、もう一度押すと写真 1 に付け直す（写真 2 から外さない）
        val sheetPhoto = 1L
        val removed = tagToggle(sheetPhoto, 7, attached = listOf(7))
        assertEquals(TagToggle(1, 7, attach = false), removed)
        val again = tagToggle(sheetPhoto, 7, attached = emptyList())
        assertEquals(TagToggle(1, 7, attach = true), again)
    }
}
