package io.github.lighttable.ui.album

import io.github.lighttable.data.db.AlbumSummary
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.exif.FileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** アルバムに移す先の候補（SPEC 4.3.5。選んだ写真がすべて入っているアルバムは除く。棚卸し G-7） */
class MoveTargetsTest {

    private fun photo(id: Long, album: Long) = PhotoEntity(
        id = id, mediaStoreId = id, albumId = album, mediaKind = MediaKind.Image, fileKind = FileKind.JPEG,
        fileName = "P$id.JPG", mimeType = "image/jpeg", sizeBytes = 100, dateModified = 0, generation = 0, takenAt = null,
    )

    private fun album(id: Long, path: String = "DCIM/A$id/") = AlbumSummary(id, path, null, id.toInt(), 1, null)

    private val list = listOf(photo(1, 10), photo(2, 10), photo(3, 20))

    @Test
    fun 選んだ写真のアルバムは_手元の一覧から引く() {
        assertEquals(setOf(10L), selectedAlbums(setOf(1L, 2L), list))
        assertEquals(setOf(10L, 20L), selectedAlbums(setOf(1L, 3L), list))
        assertNull("選んでいなければ候補を作らない", selectedAlbums(emptySet(), list))
        assertNull(selectedAlbums(null, list))
    }

    @Test
    fun 選んだ写真がすべて入っているアルバムは除く() {
        val all = listOf(album(10), album(20), album(30))
        assertEquals(listOf(20L, 30L), moveTargets(all, setOf(10L)).map { it.id })
        assertEquals("2 つのアルバムにまたがれば、どちらにも移せる", listOf(10L, 20L, 30L), moveTargets(all, setOf(10L, 20L)).map { it.id })
    }

    /** K-4：前は `Download/` などのアルバムも出て、選ぶと端末の確認のあとで必ず失敗していた */
    @Test
    fun 写真を入れられない場所のアルバムは出さない() {
        val all = listOf(album(10), album(20, "Download/"), album(30, "Pictures/B/"), album(40, "Documents/C/"))
        assertEquals(listOf(30L), moveTargets(all, setOf(10L)).map { it.id })
        assertEquals("外のアルバムの写真も、入れられるアルバムへは移せる", listOf(10L, 30L), moveTargets(all, setOf(20L)).map { it.id })
    }
}
