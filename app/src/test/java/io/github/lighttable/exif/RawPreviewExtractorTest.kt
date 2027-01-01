package io.github.lighttable.exif

import io.github.lighttable.exif.RawPreviewExtractor.ArraySource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 小さな作り物の RAW で、プレビューの探し方を確かめる */
class RawPreviewExtractorTest {

    /** IFD0 に Orientation だけを持つ、リトルエンディアンの小さな TIFF */
    private fun tiffWithOrientation(value: Int): ByteArray {
        val b = java.nio.ByteBuffer.allocate(8 + 2 + 12 + 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put('I'.code.toByte()).put('I'.code.toByte()).putShort(42).putInt(8)
        b.putShort(1)
        b.putShort(0x0112).putShort(3).putInt(1).putShort(value.toShort()).putShort(0)
        b.putInt(0)
        return b.array()
    }

    @Test
    fun IFD0_の向きを回す角度で読む() {
        assertEquals(90, RawPreviewExtractor.orientation(RawPreviewExtractor.ArraySource(tiffWithOrientation(6))))
        assertEquals(270, RawPreviewExtractor.orientation(RawPreviewExtractor.ArraySource(tiffWithOrientation(8))))
        assertEquals(0, RawPreviewExtractor.orientation(RawPreviewExtractor.ArraySource(tiffWithOrientation(1))))
        assertEquals(270, RawPreviewExtractor.orientation(RawPreviewExtractor.ArraySource(tiffWithOrientation(5))))
        assertNull(RawPreviewExtractor.orientation(RawPreviewExtractor.ArraySource(tiffWithOrientation(0))))
        // JPEG（TIFF でない）は読まない
        assertNull(RawPreviewExtractor.orientation(RawPreviewExtractor.ArraySource(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0, 0, 0, 0, 0, 0))))
    }

    /** SOF マーカーを指定した、中身のない JPEG */
    private fun fakeJpeg(size: Int, sof: Int, fill: Byte = 0x11): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        out.write(byteArrayOf(0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10))
        out.write(ByteArray(14))
        out.write(byteArrayOf(0xFF.toByte(), sof.toByte(), 0x00, 0x11))
        out.write(ByteArray(15))
        while (out.size() < size - 2) out.write(fill.toInt())
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        return out.toByteArray()
    }

    /** IFD のエントリ（tag, type, count, 値）。値に負の数 -(i+1) を書くと payloads[i] の位置になる */
    private data class E(val tag: Int, val type: Int, val count: Int, val value: Int)

    /**
     * TIFF を組み立てる。ifds[0] が IFD0（次の IFD へのつながりは作らない）。
     * payloads はファイルの後ろに置く。各 IFD の位置を受け取って中身を作れる（SubIFD の表に使う）。
     */
    private fun tiff(order: ByteOrder, ifds: List<List<E>>, payloads: List<(List<Int>) -> ByteArray>): ByteArray {
        val ifdSizes = ifds.map { 2 + it.size * 12 + 4 }
        val ifdOffsets = ifdSizes.runningFold(8) { acc, s -> acc + s }.dropLast(1)
        val bodies = payloads.map { it(ifdOffsets) }
        var p = ifdOffsets.last() + ifdSizes.last()
        val payloadOffsets = bodies.map { val o = p; p += it.size; o }
        val buf = ByteBuffer.allocate(p).order(order)
        buf.put((if (order == ByteOrder.LITTLE_ENDIAN) "II" else "MM").toByteArray())
        buf.putShort(42).putInt(ifdOffsets[0])
        ifds.forEachIndexed { i, entries ->
            buf.position(ifdOffsets[i])
            buf.putShort(entries.size.toShort())
            entries.forEach { e ->
                val v = if (e.value < 0) payloadOffsets[-e.value - 1] else e.value
                buf.putShort(e.tag.toShort()).putShort(e.type.toShort()).putInt(e.count)
                if (e.type == 3 && e.count == 1) buf.putShort(v.toShort()).putShort(0) else buf.putInt(v)
            }
            buf.putInt(0)
        }
        bodies.forEachIndexed { i, b -> buf.position(payloadOffsets[i]); buf.put(b) }
        return buf.array()
    }

    private val thumb = fakeJpeg(300, 0xC0, 0x01)
    private val rawData = fakeJpeg(5000, 0xC3, 0x02) // ロスレス JPEG（RAW 本体）
    private val preview = fakeJpeg(2000, 0xC0, 0x03)

    /** DNG の形：IFD0 にサムネイルと SubIFD の表、SubIFD に RAW 本体（IFD1）とプレビュー（IFD2） */
    private fun dng(order: ByteOrder) = tiff(
        order,
        listOf(
            listOf(E(0x014A, 4, 2, -4), E(0x0201, 4, 1, -1), E(0x0202, 4, 1, thumb.size)),
            listOf(E(0x0103, 3, 1, 7), E(0x0106, 3, 1, 32803), E(0x0111, 4, 1, -2), E(0x0117, 4, 1, rawData.size)),
            listOf(E(0x0103, 3, 1, 7), E(0x0106, 3, 1, 6), E(0x0111, 4, 1, -3), E(0x0117, 4, 1, preview.size)),
        ),
        listOf(
            { _ -> thumb },
            { _ -> rawData },
            { _ -> preview },
            { ifd -> ByteBuffer.allocate(8).order(order).putInt(ifd[1]).putInt(ifd[2]).array() },
        ),
    )

    @Test
    fun DNG_では_RAW_本体を除いた最大のプレビューを選ぶ() {
        for (order in listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) {
            val out = RawPreviewExtractor.extract(ArraySource(dng(order)))
            assertArrayEquals("byte order $order", preview, out)
        }
    }

    @Test
    fun プレビューがなければサムネイルを使う() {
        val bytes = tiff(
            ByteOrder.LITTLE_ENDIAN,
            listOf(listOf(E(0x0201, 4, 1, -1), E(0x0202, 4, 1, thumb.size))),
            listOf({ _ -> thumb }),
        )
        assertArrayEquals(thumb, RawPreviewExtractor.extract(ArraySource(bytes)))
    }

    /**
     * Leica M (Typ 262) の形：IFD0 に 160×120 のサムネイルと Exif IFD への位置、Exif IFD にメーカーノート、
     * メーカーノート（"LEICA\u0000\u0002\u00FF" と IFD）の 0x0300 に大きなプレビュー（位置はファイルの先頭から）
     */
    private fun leica(order: ByteOrder, header: ByteArray = byteArrayOf(0x4C, 0x45, 0x49, 0x43, 0x41, 0, 2, 0xFF.toByte())): ByteArray {
        val ifd0Size = 2 + 3 * 12 + 4
        val exifAt = 8 + ifd0Size
        val exifSize = 2 + 1 * 12 + 4
        val mnSize = 8 + 2 + 12 + 4
        val mnAt = exifAt + exifSize // 最初の payload
        val previewAt = mnAt + mnSize + thumb.size // 3 つ目の payload
        val makerNote = ByteBuffer.allocate(mnSize).order(order).apply {
            put(header)
            putShort(1)
            putShort(0x0300.toShort()).putShort(7).putInt(preview.size).putInt(previewAt)
            putInt(0)
        }.array()
        return tiff(
            order,
            listOf(
                listOf(E(0x0201, 4, 1, -2), E(0x0202, 4, 1, thumb.size), E(0x8769, 4, 1, exifAt)),
                listOf(E(0x927C, 7, mnSize, -1)),
            ),
            listOf({ _ -> makerNote }, { _ -> thumb }, { _ -> preview }),
        )
    }

    @Test
    fun Leica_のメーカーノートのプレビューは_leica_のときだけ選ぶ() {
        for (order in listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) {
            val bytes = leica(order)
            assertArrayEquals("byte order $order", preview, RawPreviewExtractor.extract(ArraySource(bytes), leica = true))
            assertArrayEquals("byte order $order", thumb, RawPreviewExtractor.extract(ArraySource(bytes)))
        }
    }

    @Test
    fun Leica_でないメーカーノートは読まない() {
        val bytes = leica(ByteOrder.BIG_ENDIAN, header = "NIKON\u0000\u0002\u0000".toByteArray())
        assertArrayEquals(thumb, RawPreviewExtractor.extract(ArraySource(bytes), leica = true))
    }

    /**
     * IFD0 に 160×120 のサムネイルと Exif IFD への位置、Exif IFD にメーカーノート（最初の payload）を置いた TIFF。
     * makerNote はメーカーノートの位置（ファイルの先頭から）を受け取って中身を作る
     */
    private fun withMakerNote(order: ByteOrder, size: Int, makerNote: (Int) -> ByteArray): ByteArray {
        val exifAt = 8 + (2 + 3 * 12 + 4)
        val mnAt = exifAt + (2 + 1 * 12 + 4)
        return tiff(
            order,
            listOf(
                listOf(E(0x0201, 4, 1, -2), E(0x0202, 4, 1, thumb.size), E(0x8769, 4, 1, exifAt)),
                listOf(E(0x927C, 7, size, -1)),
            ),
            listOf({ _ -> makerNote(mnAt).also { check(it.size == size) } }, { _ -> thumb }),
        )
    }

    /** 1 つの IFD（tag, type, count, 値）を、次の IFD への 0 まで書く */
    private fun ByteBuffer.ifd(vararg entries: IntArray) {
        putShort(entries.size.toShort())
        entries.forEach { (tag, type, count, value) -> putShort(tag.toShort()).putShort(type.toShort()).putInt(count).putInt(value) }
        putInt(0)
    }

    @Test
    fun 古い_NEF_は_Nikon_のメーカーノートのプレビューを取る() {
        // "Nikon\0\2\x10\0\0" のあとに TIFF の頭。位置はその頭から。0x11 の IFD の 0x201・0x202 にプレビュー
        val size = 10 + 8 + 18 + 30 + preview.size
        val bytes = withMakerNote(ByteOrder.BIG_ENDIAN, size) { _ ->
            ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("Nikon\u0000\u0002\u0010\u0000\u0000".toByteArray())
                put("II".toByteArray()).putShort(42).putInt(8)
                ifd(intArrayOf(0x0011, 13, 1, 8 + 18))
                ifd(intArrayOf(0x0201, 4, 1, 8 + 18 + 30), intArrayOf(0x0202, 4, 1, preview.size))
                put(preview)
            }.array()
        }
        assertArrayEquals(preview, RawPreviewExtractor.extract(ArraySource(bytes)))
    }

    @Test
    fun メーカーノートの頭がファイルの終わり近くでも見つけていたプレビューは残す() {
        // 途中で切れたコピーの NEF：Nikon のメーカーノートが 12 バイトでファイルが終わる（E-10。前は例外で、IFD0 のサムネイルまで捨てていた）
        val head = "Nikon   II".toByteArray()
        val exifAt = 8 + (2 + 3 * 12 + 4)
        val bytes = tiff(
            ByteOrder.BIG_ENDIAN,
            listOf(
                listOf(E(0x0201, 4, 1, -1), E(0x0202, 4, 1, thumb.size), E(0x8769, 4, 1, exifAt)),
                listOf(E(0x927C, 7, head.size, -2)),
            ),
            listOf({ _ -> thumb }, { _ -> head }),
        )
        assertArrayEquals(thumb, RawPreviewExtractor.extract(ArraySource(bytes)))
    }

    @Test
    fun ORF_は_Olympus_のメーカーノートのプレビューを取る() {
        // 新しい形："OLYMPUS\0" とバイト順。位置はメーカーノートの先頭から。0x2020 の IFD の 0x101・0x102 にプレビュー
        val size = 12 + 18 + 30 + preview.size
        val bytes = withMakerNote(ByteOrder.LITTLE_ENDIAN, size) { _ ->
            ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN).apply {
                put("OLYMPUS\u0000MM".toByteArray()).putShort(3)
                ifd(intArrayOf(0x2020, 13, 1, 12 + 18))
                ifd(intArrayOf(0x0101, 4, 1, 12 + 18 + 30), intArrayOf(0x0102, 4, 1, preview.size))
                put(preview)
            }.array()
        }
        assertArrayEquals(preview, RawPreviewExtractor.extract(ArraySource(bytes)))
    }

    @Test
    fun 古い_ORF_は位置をファイルの先頭から数える() {
        // 古い形（E-1）："OLYMP\0"。バイト順と位置の数え方はファイルと同じ
        val size = 8 + 18 + 30 + preview.size
        val bytes = withMakerNote(ByteOrder.LITTLE_ENDIAN, size) { at ->
            ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("OLYMP\u0000".toByteArray()).putShort(1)
                ifd(intArrayOf(0x2020, 7, 1, at + 8 + 18))
                ifd(intArrayOf(0x0101, 4, 1, at + 8 + 18 + 30), intArrayOf(0x0102, 4, 1, preview.size))
                put(preview)
            }.array()
        }
        assertArrayEquals(preview, RawPreviewExtractor.extract(ArraySource(bytes)))
    }

    @Test
    fun RAF_はヘッダーの位置と長さから取る() {
        val header = ByteBuffer.allocate(100).order(ByteOrder.BIG_ENDIAN)
        header.put("FUJIFILMCCD-RAW 0201FF383501".toByteArray())
        header.putInt(84, 100).putInt(88, preview.size)
        val bytes = header.array() + preview
        assertArrayEquals(preview, RawPreviewExtractor.extract(ArraySource(bytes)))
    }

    @Test
    fun 範囲外や壊れたファイルでは_null() {
        assertNull(RawPreviewExtractor.find(ArraySource(ByteArray(4))))
        assertNull(RawPreviewExtractor.find(ArraySource("not a raw file at all, just text".toByteArray())))
        val broken = tiff(ByteOrder.LITTLE_ENDIAN, listOf(listOf(E(0x0201, 4, 1, 999_999), E(0x0202, 4, 1, 5000))), emptyList())
        assertNull(RawPreviewExtractor.find(ArraySource(broken)))
    }

    @Test
    fun 表示できる_JPEG_の見分け() {
        assertTrue(RawPreviewExtractor.isDisplayableJpeg(ArraySource(preview), 0))
        assertFalse(RawPreviewExtractor.isDisplayableJpeg(ArraySource(rawData), 0))
        assertEquals(false, RawPreviewExtractor.isDisplayableJpeg(ArraySource(byteArrayOf(1, 2, 3)), 0))
    }
}
