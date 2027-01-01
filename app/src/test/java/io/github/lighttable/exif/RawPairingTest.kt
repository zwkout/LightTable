package io.github.lighttable.exif

import io.github.lighttable.exif.RawPairing.EditLink
import io.github.lighttable.exif.RawPairing.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RawPairingTest {

    private fun item(name: String) = Item(name, name, FileKind.of(name))

    @Test
    fun DNG_と_JPG_は_1_組で_JPG_が代表() {
        val r = RawPairing.pair(listOf(item("L1004120.DNG"), item("L1004120.JPG")))
        assertEquals("l1004120", r["L1004120.DNG"]!!.pairKey)
        assertEquals("l1004120", r["L1004120.JPG"]!!.pairKey)
        assertTrue(r["L1004120.JPG"]!!.isPrimary)
        assertFalse(r["L1004120.DNG"]!!.isPrimary)
        assertEquals(2, r["L1004120.DNG"]!!.members.size)
    }

    @Test
    fun 拡張子の大文字小文字は問わない() {
        val r = RawPairing.pair(listOf(item("DSCF0001.RAF"), item("dscf0001.jpg")))
        assertEquals("dscf0001", r["DSCF0001.RAF"]!!.pairKey)
        assertTrue(r["dscf0001.jpg"]!!.isPrimary)
    }

    @Test
    fun HEIF_とも組になり_JPG_があれば_JPG_が代表() {
        val r = RawPairing.pair(listOf(item("A.CR3"), item("A.HIF"), item("A.JPG")))
        assertTrue(r["A.JPG"]!!.isPrimary)
        assertFalse(r["A.HIF"]!!.isPrimary)
        assertFalse(r["A.CR3"]!!.isPrimary)
        val heifOnly = RawPairing.pair(listOf(item("B.ARW"), item("B.HEIC")))
        assertTrue(heifOnly["B.HEIC"]!!.isPrimary)
    }

    @Test
    fun 単独の写真は組にしない() {
        val r = RawPairing.pair(listOf(item("L1004121.DNG"), item("L1004122.JPG")))
        assertNull(r["L1004121.DNG"]!!.pairKey)
        assertTrue(r["L1004121.DNG"]!!.isPrimary)
        assertNull(r["L1004122.JPG"]!!.pairKey)
    }

    @Test
    fun 動画は同じ名前でも組にしない() {
        val r = RawPairing.pair(listOf(item("C0001.JPG"), item("C0001.MP4")))
        assertNull(r["C0001.JPG"]!!.pairKey)
        assertNull(r["C0001.MP4"]!!.pairKey)
        assertTrue(r["C0001.MP4"]!!.isPrimary)
    }

    @Test
    fun RAW_どうしは組にしない() {
        val r = RawPairing.pair(listOf(item("X.DNG"), item("X.RAF")))
        assertNull(r["X.DNG"]!!.pairKey)
        assertTrue(r["X.RAF"]!!.isPrimary)
    }

    @Test
    fun 中身の表し方() {
        assertEquals("DNG+JPG", RawPairing.formatLabel(listOf("L1.JPG", "L1.DNG")))
        assertEquals("RAF+JPG", RawPairing.formatLabel(listOf("a.jpeg", "a.raf")))
        assertEquals("JPG", RawPairing.formatLabel(listOf("a.jpg")))
    }

    @Test
    fun 編集の書き出しは元の組に入って代表になる() {
        val r = RawPairing.pair(listOf(item("L1004124.DNG"), item("L1004124.JPG"), item("L1004124_edit.JPG")))
        assertEquals("l1004124", r["L1004124_edit.JPG"]!!.pairKey)
        assertTrue(r["L1004124_edit.JPG"]!!.isPrimary)
        assertFalse(r["L1004124.JPG"]!!.isPrimary)
        assertFalse(r["L1004124.DNG"]!!.isPrimary)
        assertEquals(3, r["L1004124.DNG"]!!.members.size)
    }

    @Test
    fun JPG_だけの写真も編集の書き出しと組になる() {
        val r = RawPairing.pair(listOf(item("IMG_0001.jpg"), item("IMG_0001_edit.jpg")))
        assertEquals("img_0001", r["IMG_0001.jpg"]!!.pairKey)
        assertTrue(r["IMG_0001_edit.jpg"]!!.isPrimary)
    }

    @Test
    fun RAW_だけの写真も編集の書き出しと組になる() {
        val r = RawPairing.pair(listOf(item("A.NEF"), item("A_edit.JPG")))
        assertEquals("a", r["A.NEF"]!!.pairKey)
        assertTrue(r["A_edit.JPG"]!!.isPrimary)
    }

    @Test
    fun 番号の大きい編集が代表() {
        val r = RawPairing.pair(listOf(item("A.JPG"), item("A_edit.JPG"), item("A_edit3.JPG"), item("A_edit2.JPG")))
        assertTrue(r["A_edit3.JPG"]!!.isPrimary)
        assertFalse(r["A_edit.JPG"]!!.isPrimary)
        assertEquals(4, r["A.JPG"]!!.members.size)
    }

    @Test
    fun 元がない編集の名前は_1_枚のまま() {
        val r = RawPairing.pair(listOf(item("B_edit.JPG"), item("C.JPG")))
        assertNull(r["B_edit.JPG"]!!.pairKey)
        assertTrue(r["B_edit.JPG"]!!.isPrimary)
    }

    /** K-5：PNG・WebP も編集の元になる（前は書き出しが別の 1 枚になり、ビューアに編集前の絵が出た） */
    @Test
    fun PNG_と_WebP_も編集の書き出しと組になる() {
        for (name in listOf("Screenshot_1.png", "Screenshot_1.webp")) {
            val r = RawPairing.pair(listOf(item(name), item("Screenshot_1_edit.jpg"), item("Screenshot_1_edit2.jpg")))
            assertTrue(name, r[name]!!.pairKey != null)
            assertEquals(1, r.values.map { it.pairKey }.distinct().size)
            assertTrue(r["Screenshot_1_edit2.jpg"]!!.isPrimary)
            assertFalse(r[name]!!.isPrimary)
            assertEquals(3, r[name]!!.members.size)
        }
    }

    @Test
    fun PNG_は_同じ名前の_JPG_や_RAW_とは組にしない() {
        val r = RawPairing.pair(listOf(item("A.png"), item("A.JPG"), item("B.png"), item("B.DNG"), item("C.png"), item("C.webp")))
        r.values.forEach { assertNull(it.pairKey); assertTrue(it.isPrimary) }
    }

    /** 同じ名前の PNG と JPG があるときは、編集の設定の元のほうの組に入れる。組どうしは混ざらない */
    @Test
    fun 同じ名前の_PNG_と_RAW_JPG_があれば_編集の設定の元と組になる() {
        fun edit(source: String) = Item("A_edit.jpg", "A_edit.jpg", FileKind.JPEG, editOf = EditLink.Recipe(source = source))
        val files = listOf(item("A.png"), item("A.JPG"), item("A.DNG"))
        val png = RawPairing.pair(files + edit("A.png"))
        assertEquals(setOf("A.png", "A_edit.jpg"), png["A_edit.jpg"]!!.members.toSet())
        assertEquals(setOf("A.JPG", "A.DNG"), png["A.JPG"]!!.members.toSet())
        assertTrue("組の鍵は別", png["A.png"]!!.pairKey != png["A.JPG"]!!.pairKey)
        val jpg = RawPairing.pair(files + edit("A.JPG"))
        assertEquals(setOf("A.JPG", "A.DNG", "A_edit.jpg"), jpg["A_edit.jpg"]!!.members.toSet())
        assertNull(jpg["A.png"]!!.pairKey)
    }

    /** 編集の設定がなければ、どちらの書き出しか分からない。違うほうの写真を裏に隠さないよう、組に入れない */
    @Test
    fun 同じ名前の_PNG_と_JPG_があり_編集の設定がなければ_組に入れない() {
        val r = RawPairing.pair(listOf(item("A.png"), item("A.JPG"), item("A_edit.jpg")))
        r.values.forEach { assertNull(it.pairKey); assertTrue(it.isPrimary) }
    }

    /** ファイル名の中に .png がある JPG（変換したもの）の組と、PNG の組の鍵が重ならない */
    @Test
    fun 名前に_png_の入った_JPG_の組とも混ざらない() {
        val r = RawPairing.pair(listOf(item("a.png"), item("a_edit.jpg"), item("a.png.jpg"), item("a.png_edit.jpg")))
        assertEquals(setOf("a.png", "a_edit.jpg"), r["a.png"]!!.members.toSet())
        assertEquals(setOf("a.png.jpg", "a.png_edit.jpg"), r["a.png.jpg"]!!.members.toSet())
        assertTrue(r["a.png"]!!.pairKey != r["a.png.jpg"]!!.pairKey)
    }

    @Test
    fun PNG_の編集も_撮影日時が合わなければ組に入れない() {
        val photo = Item("A.png", "A.png", FileKind.OTHER, takenAt = 1_009_000L)
        val edit = Item("A_edit.jpg", "A_edit.jpg", FileKind.JPEG, takenAt = 1_000_000L, editOf = EditLink.Recipe(source = "A.png"))
        assertNull(RawPairing.pair(listOf(photo, edit))["A_edit.jpg"]!!.pairKey)
    }

    /** 編集できない形式（GIF など）は元にしない */
    @Test
    fun GIF_とは組にしない() {
        assertNull(RawPairing.pair(listOf(item("A.gif"), item("A_edit.jpg")))["A_edit.jpg"]!!.pairKey)
    }

    @Test
    fun 編集の番号と元の名前() {
        assertEquals(1, RawPairing.editNumber("L1004124_edit.JPG"))
        assertEquals(12, RawPairing.editNumber("L1004124_EDIT12.jpg"))
        assertNull(RawPairing.editNumber("L1004124.JPG"))
        assertNull(RawPairing.editNumber("edited.JPG"))
        assertEquals("l1004124", RawPairing.originalBase("L1004124_edit2.JPG"))
    }
    /**
     * C-19：編集の書き出しは、編集の設定で元とつながっているときだけ、同じ名前の元の組に入る。元を消して同じ名前の別の写真を置いても、
     * 前の写真の書き出しの組には入らない（前は前の書き出しが代表になり、新しい写真が裏に隠れた）
     */
    @Test
    fun 編集の設定の元が違う写真とは組にならない() {
        val photo = Item("L1.JPG", "L1.JPG", FileKind.JPEG, takenAt = 1_000L)
        val edit = Item("L1_edit.JPG", "L1_edit.JPG", FileKind.JPEG, takenAt = 1_000L, editOf = EditLink.Recipe(source = null))
        val r = RawPairing.pair(listOf(photo, edit))
        assertNull(r["L1.JPG"]!!.pairKey)
        assertTrue(r["L1.JPG"]!!.isPrimary)
        assertTrue(r["L1_edit.JPG"]!!.isPrimary)

        val linked = RawPairing.pair(listOf(photo, edit.copy(editOf = EditLink.Recipe(source = "L1.JPG"))))
        assertEquals("l1", linked["L1.JPG"]!!.pairKey)
        assertTrue(linked["L1_edit.JPG"]!!.isPrimary)
    }

    /** C-19：組の RAW から作った書き出しも、組に入る */
    @Test
    fun 編集の設定の元が組の_RAW_でも組に入る() {
        val r = RawPairing.pair(listOf(item("L1.DNG"), item("L1.JPG"), Item("L1_edit.JPG", "L1_edit.JPG", FileKind.JPEG, editOf = EditLink.Recipe(source = "L1.DNG"))))
        assertEquals("l1", r["L1_edit.JPG"]!!.pairKey)
        assertTrue(r["L1_edit.JPG"]!!.isPrimary)
    }

    /** C-19：編集の設定がない書き出し（ほかの端末で作ったものなど）は、撮影日時が合うときだけ組に入る。撮影日時が分からなければ今までどおり入る */
    @Test
    fun 編集の設定がない書き出しは撮影日時が合うときだけ組に入る() {
        val photo = Item("L1.JPG", "L1.JPG", FileKind.JPEG, takenAt = 1_000_000L)
        fun edit(t: Long?) = Item("L1_edit.JPG", "L1_edit.JPG", FileKind.JPEG, takenAt = t)
        assertEquals("l1", RawPairing.pair(listOf(photo, edit(1_000_000L)))["L1_edit.JPG"]!!.pairKey)
        assertNull(RawPairing.pair(listOf(photo, edit(9_000_000L)))["L1_edit.JPG"]!!.pairKey)
        assertEquals("時差の分だけ違う（時差のない Exif を別の時間帯で読んだ）", "l1", RawPairing.pair(listOf(photo, edit(1_000_000L + 9 * 3_600_000L)), sameTime = { a, b -> (a - b) % 3_600_000L == 0L })["L1_edit.JPG"]!!.pairKey)
        assertEquals("l1", RawPairing.pair(listOf(photo, edit(null)))["L1_edit.JPG"]!!.pairKey)
        assertEquals("l1", RawPairing.pair(listOf(photo.copy(takenAt = null), edit(9_000_000L)))["L1_edit.JPG"]!!.pairKey)
    }
    /**
     * C-19：端末で元を消して同じ名前の別の写真を置くと、MediaStore が前と同じ id を付け直すことがある（エミュレータで起きた）。
     * 編集の設定の元が同じ id でも、撮影日時が合わなければ組に入れない
     */
    @Test
    fun 編集の設定の元と同じ_id_でも撮影日時が違えば組にならない() {
        val photo = Item("L1.JPG", "L1.JPG", FileKind.JPEG, takenAt = 1_009_000L)
        val edit = Item("L1_edit.JPG", "L1_edit.JPG", FileKind.JPEG, takenAt = 1_000_000L, editOf = EditLink.Recipe(source = "L1.JPG"))
        assertNull(RawPairing.pair(listOf(photo, edit))["L1_edit.JPG"]!!.pairKey)
        assertEquals("撮影日時が分からなければ設定のとおり", "l1", RawPairing.pair(listOf(photo.copy(takenAt = null), edit))["L1_edit.JPG"]!!.pairKey)
    }
}
