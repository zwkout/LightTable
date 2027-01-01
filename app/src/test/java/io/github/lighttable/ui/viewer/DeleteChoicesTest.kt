package io.github.lighttable.ui.viewer

import io.github.lighttable.exif.FileKind
import io.github.lighttable.ui.viewer.DeleteChoices.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeleteChoicesTest {

    private fun of(vararg names: String) = DeleteChoices.of(names.toList(), { it }, { FileKind.of(it) })

    @Test
    fun 一枚だけの写真は行を作らない() {
        assertTrue(of("L1.JPG").isEmpty())
    }

    @Test
    fun RAW_と_JPG_の組() {
        val c = of("L1.DNG", "L1.JPG")
        assertEquals(listOf(Kind.RawAndOther, Kind.OtherOnly, Kind.RawOnly), c.map { it.kind })
        assertEquals(listOf("L1.JPG"), c[1].files)
        assertEquals(listOf("L1.DNG"), c[2].files)
    }

    @Test
    fun 組のファイルがなければ行を作らない() {
        assertTrue(of().isEmpty())
    }

    @Test
    fun 編集の書き出しだけの組は_すべての行だけ() {
        val c = of("L1_edit.JPG", "L1_edit2.JPG")
        assertEquals(listOf(Kind.All), c.map { it.kind })
        assertEquals(2, c[0].files.size)
    }

    @Test
    fun RAW_のない_2_つのファイルの組は_すべての行だけ() {
        assertEquals(listOf(Kind.All), of("L1.JPG", "L1.HEIC").map { it.kind })
    }

    @Test
    fun 編集の書き出しと_RAW_だけの組は_編集と元で分ける() {
        val c = of("L1.DNG", "L1_edit.JPG")
        assertEquals(listOf(Kind.All, Kind.EditsOnly, Kind.OriginalsOnly), c.map { it.kind })
        assertEquals(listOf("L1.DNG"), c[2].files)
    }

    @Test
    fun 編集の書き出しがある組() {
        val c = of("L1.DNG", "L1.JPG", "L1_edit.JPG")
        assertEquals(listOf(Kind.All, Kind.EditsOnly, Kind.OriginalsOnly), c.map { it.kind })
        assertEquals(3, c[0].files.size)
        assertEquals(listOf("L1_edit.JPG"), c[1].files)
        assertEquals(listOf("L1.DNG", "L1.JPG"), c[2].files)
    }
}
