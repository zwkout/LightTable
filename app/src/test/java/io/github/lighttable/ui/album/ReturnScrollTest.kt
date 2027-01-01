package io.github.lighttable.ui.album

import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.exif.FileKind
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** ビューアから戻ったときの、グリッドとギャラリーの戻り先へのスクロール（棚卸し G-3） */
class ReturnScrollTest {

    private fun photo(id: Long) = PhotoEntity(
        id = id, mediaStoreId = id, albumId = 1, mediaKind = MediaKind.Image, fileKind = FileKind.JPEG,
        fileName = "P$id.JPG", mimeType = "image/jpeg", sizeBytes = 100, dateModified = 0, generation = 0, takenAt = null,
    )

    // 見出し 0、写真 1〜3、見出し 4、写真 5〜7
    private val sections = listOf(
        PhotoSection(LocalDate.ofEpochDay(2), listOf(photo(1), photo(2), photo(3))),
        PhotoSection(LocalDate.ofEpochDay(1), listOf(photo(4), photo(5), photo(6))),
    )

    @Test
    fun 画面の外なら_戻り先の位置を返す() {
        assertEquals(6, ReturnScroll(5L).take(sections, visible = 0..2))
    }

    @Test
    fun 一度だけ() {
        // 一覧の中身が変わったり、ギャラリーから戻したりしても、前に見ていた写真の位置へ飛んで戻らない
        val r = ReturnScroll(5L)
        r.take(sections, visible = 0..2)
        assertNull(r.take(sections, visible = 0..2))
        assertNull(r.take(sections.reversed(), visible = 0..2))
    }

    @Test
    fun 見えていれば動かさず_それで済ませる() {
        val r = ReturnScroll(5L)
        assertNull(r.take(sections, visible = 4..7))
        assertNull("見えていたあとに流しても、あとから飛ばない", r.take(sections, visible = 0..2))
    }

    @Test
    fun 一覧にない写真なら済ませる() {
        // ビューアで最後に見ていた写真をゴミ箱に移したとき
        val r = ReturnScroll(99L)
        assertNull(r.take(sections, visible = 0..2))
        assertNull(r.take(sections + PhotoSection(null, listOf(photo(99))), visible = 0..2))
    }

    /** ギャラリー：位置は写真の段で引く。グリッドで済ませたあとは、ギャラリーでも動かさない（逆も同じ） */
    @Test
    fun ギャラリーも同じ決まりで_グリッドと合わせて一度だけ() {
        val blocks = mapOf(5L to 9)
        assertEquals(9, ReturnScroll(5L).take(visible = 0..3) { blocks[it] })
        assertNull(ReturnScroll(5L).take(visible = 8..10) { blocks[it] })
        val r = ReturnScroll(5L)
        assertEquals(9, r.take(visible = 0..3) { blocks[it] })
        assertNull(r.take(sections, visible = 0..2))
    }

    @Test
    fun 戻り先がなければ動かさない() {
        assertNull(ReturnScroll(null).take(sections, visible = 0..2))
    }
}
