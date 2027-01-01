package io.github.lighttable.exif

import io.github.lighttable.exif.RawPreviewExtractor.ArraySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** TIFF の IFD の読み方と範囲の確かめ（棚卸し E-16・E-8） */
class TiffTest {

    /** IFD0 に n 項目（Orientation を並べる）を持つ TIFF。cut だけ末尾を落とす */
    private fun tiff(order: ByteOrder, n: Int, cut: Int = 0): ByteArray {
        val b = ByteBuffer.allocate(8 + 2 + 12 * n + 4).order(order)
        b.put((if (order == ByteOrder.LITTLE_ENDIAN) "II" else "MM").toByteArray()).putShort(42).putInt(8)
        b.putShort(n.toShort())
        repeat(n) { b.putShort(0x0112).putShort(3).putInt(1).putShort(6).putShort(0) }
        b.putInt(0)
        return b.array().copyOf(b.capacity() - cut)
    }

    @Test
    fun IFD_を読む() {
        val src = ArraySource(tiff(ByteOrder.BIG_ENDIAN, 2))
        val (order, at) = Tiff.header(src)!!
        val ifd = Tiff.readIfd(src, order, at)!!
        assertEquals(2, ifd.entries.size)
        assertEquals(6L, ifd[0x0112]!!.num(order))
        assertEquals(0L, ifd.next)
        assertEquals(src.size, ifd.end)
    }

    @Test
    fun 項目の並びがファイルに収まらない_IFD_は読まない() {
        val src = ArraySource(tiff(ByteOrder.LITTLE_ENDIAN, 3, cut = 10))
        assertNull(Tiff.readIfd(src, ByteOrder.LITTLE_ENDIAN, 8))
        // 次の IFD の場所だけが欠けていれば、終わりとみて読む
        val noNext = ArraySource(tiff(ByteOrder.LITTLE_ENDIAN, 3, cut = 4))
        assertEquals(0L, Tiff.readIfd(noNext, ByteOrder.LITTLE_ENDIAN, 8)!!.next)
    }

    @Test
    fun ファイルの外や負の場所の_IFD_は読まない() {
        val src = ArraySource(tiff(ByteOrder.LITTLE_ENDIAN, 1))
        assertNull(Tiff.readIfd(src, ByteOrder.LITTLE_ENDIAN, src.size))
        assertNull(Tiff.readIfd(src, ByteOrder.LITTLE_ENDIAN, -2))
        assertNull(Tiff.readIfd(src, ByteOrder.LITTLE_ENDIAN, src.size - 1))
    }

    @Test
    fun IFD0_がファイルの外なら頭を読まない() {
        val bytes = tiff(ByteOrder.LITTLE_ENDIAN, 1)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(4, 9999)
        assertNull(Tiff.header(ArraySource(bytes)))
        assertNull(Tiff.header(ArraySource(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0, 0, 0, 0, 0, 0))))
    }

    @Test
    fun 範囲と重なり() {
        assertTrue(Tiff.inside(0, 10, 10))
        assertFalse(Tiff.inside(1, 10, 10))
        assertFalse(Tiff.inside(-1, 2, 10))
        assertFalse(Tiff.inside(Long.MAX_VALUE, 2, 10))
        assertTrue(Tiff.overlaps(0, 8, 7, 4))
        assertFalse(Tiff.overlaps(0, 8, 8, 4))
    }
}
