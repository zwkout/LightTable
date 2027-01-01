package io.github.lighttable.geo

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant

/** RAW（TIFF）への GPS の書き込み。小さい TIFF を作って、書いたあとの欄を読み直す */
class RawGpsWriterTest {

    private class Mem(bytes: ByteArray) : RawGpsWriter.Io {
        var data = bytes
        override fun size() = data.size.toLong()
        override fun read(pos: Long, n: Int) = data.copyOfRange(pos.toInt(), pos.toInt() + n)
        override fun write(pos: Long, bytes: ByteArray) {
            val end = pos.toInt() + bytes.size
            if (end > data.size) data = data.copyOf(end)
            bytes.copyInto(data, pos.toInt())
        }
    }

    private class Entry(val tag: Int, val type: Int, val count: Int, val value: ByteArray)

    /**
     * IFD0 に Make と（gps があれば）GPSInfo を持つ TIFF。gps は GPS の欄の項目（値は欄の後ろに置く）。
     * 画像のデータの代わりに、末尾に 64 バイトの印を置く（書き込みで動かないことを確かめる）
     */
    private fun tiff(order: ByteOrder, gps: List<Entry>?): ByteArray {
        val buf = ByteBuffer.allocate(1024).order(order)
        buf.put(if (order == ByteOrder.LITTLE_ENDIAN) "II".toByteArray() else "MM".toByteArray()).putShort(42).putInt(8)
        val ifd0Entries = if (gps != null) 2 else 1
        val ifd0Size = 2 + 12 * ifd0Entries + 4
        val makeAt = 8 + ifd0Size
        val gpsAt = makeAt + 8
        buf.position(8)
        buf.putShort(ifd0Entries.toShort())
        buf.putShort(0x10F).putShort(2).putInt(6).putInt(makeAt)
        if (gps != null) buf.putShort(0x8825.toShort()).putShort(4).putInt(1).putInt(gpsAt)
        buf.putInt(0)
        buf.position(makeAt)
        buf.put("Maker\u0000\u0000\u0000".toByteArray())
        var end = gpsAt
        if (gps != null) {
            var dataAt = gpsAt + 2 + 12 * gps.size + 4
            buf.position(gpsAt)
            buf.putShort(gps.size.toShort())
            val tail = ArrayList<Pair<Int, ByteArray>>()
            gps.forEach { e ->
                buf.putShort(e.tag.toShort()).putShort(e.type.toShort()).putInt(e.count)
                if (e.value.size <= 4) buf.put(e.value.copyOf(4)) else { buf.putInt(dataAt); tail += dataAt to e.value; dataAt += e.value.size }
            }
            buf.putInt(0)
            tail.forEach { (at, v) ->
                buf.position(at)
                buf.put(v)
            }
            end = dataAt
        }
        buf.position(end)
        repeat(64) { buf.put(0x5A) }
        return buf.array().copyOf(end + 64)
    }

    private fun rationals(order: ByteOrder, vararg v: Pair<Int, Int>) = ByteBuffer.allocate(8 * v.size).order(order).apply { v.forEach { (n, d) -> putInt(n); putInt(d) } }.array()
    private fun ascii(s: String) = (s + "\u0000").toByteArray()

    /** 0 で埋めた欄（GPS のないカメラが用意しているもの） */
    private fun emptySlots(order: ByteOrder) = listOf(
        Entry(0, 1, 4, byteArrayOf(2, 2, 0, 0)),
        Entry(1, 2, 2, ascii("")),
        Entry(2, 5, 3, rationals(order, 0 to 1, 0 to 1, 0 to 1000)),
        Entry(3, 2, 2, ascii("")),
        Entry(4, 5, 3, rationals(order, 0 to 1, 0 to 1, 0 to 1000)),
        Entry(7, 5, 3, rationals(order, 0 to 1, 0 to 1, 0 to 1)),
        Entry(9, 2, 2, ascii("V")),
        Entry(0x1D, 2, 11, ascii("0000:00:00")),
    )

    /** 書いたあとの緯度・経度（IFD0 → GPSInfo → 欄 2・4 をたどる） */
    private fun position(bytes: ByteArray): Pair<Double, Double>? {
        val order = if (bytes[0] == 'I'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val b = ByteBuffer.wrap(bytes).order(order)
        fun entries(at: Int) = (0 until b.getShort(at).toInt()).map { i -> at + 2 + 12 * i }
        val gpsAt = entries(b.getInt(4)).firstOrNull { b.getShort(it).toInt() and 0xFFFF == 0x8825 }?.let { b.getInt(it + 8) } ?: return null
        fun deg(tag: Int): Double {
            val e = entries(gpsAt).first { b.getShort(it).toInt() == tag }
            val at = b.getInt(e + 8)
            return (0 until 3).sumOf { i -> b.getInt(at + 8 * i).toDouble() / b.getInt(at + 8 * i + 4) / listOf(1.0, 60.0, 3600.0)[i] }
        }
        fun ref(tag: Int) = entries(gpsAt).first { b.getShort(it).toInt() == tag }.let { bytes[it + 8].toInt().toChar() }
        val lat = deg(2) * if (ref(1) == 'S') -1 else 1
        val lon = deg(4) * if (ref(3) == 'W') -1 else 1
        return lat to lon
    }

    private val t = Instant.parse("2026-08-01T06:53:58Z")

    @Test
    fun 欄が揃っていればその場で書き換えサイズは変わらない() {
        val order = ByteOrder.BIG_ENDIAN
        val before = tiff(order, emptySlots(order))
        val io = Mem(before.copyOf())
        assertTrue(RawGpsWriter.write(io, 35.6812, 139.7671, t) is RawGpsWriter.Result.InPlace)
        assertEquals(before.size, io.data.size)
        val (lat, lon) = position(io.data)!!
        assertEquals(35.6812, lat, 1e-6)
        assertEquals(139.7671, lon, 1e-6)
        assertArrayEquals(before.copyOfRange(before.size - 64, before.size), io.data.copyOfRange(io.data.size - 64, io.data.size))
    }

    @Test
    fun 欄が足りなければ末尾に足し元のデータは動かさない() {
        val order = ByteOrder.LITTLE_ENDIAN
        val before = tiff(order, listOf(Entry(0, 1, 4, byteArrayOf(2, 3, 0, 0))))
        val io = Mem(before.copyOf())
        assertTrue(RawGpsWriter.write(io, -33.8688, 151.2093, t) is RawGpsWriter.Result.Appended)
        val (lat, lon) = position(io.data)!!
        assertEquals(-33.8688, lat, 1e-6)
        assertEquals(151.2093, lon, 1e-6)
        // 変わるのは GPSInfo の参照の 4 バイトだけ
        val changed = before.indices.filter { before[it] != io.data[it] }
        assertTrue(changed.size <= 4)
    }

    @Test
    fun GPSInfo_がなければ_IFD0_の写しを足す() {
        val order = ByteOrder.LITTLE_ENDIAN
        val before = tiff(order, null)
        val io = Mem(before.copyOf())
        val r = RawGpsWriter.write(io, 35.0, 135.0, null)
        assertTrue(r is RawGpsWriter.Result.Appended && r.relocatedIfd0)
        assertEquals(35.0 to 135.0, position(io.data)!!.let { (a, b) -> Math.round(a * 1e6) / 1e6 to Math.round(b * 1e6) / 1e6 })
        val changed = before.indices.filter { before[it] != io.data[it] }
        assertTrue(changed.all { it in 4..7 })
    }

    @Test
    fun すでに位置があれば書かない() {
        val order = ByteOrder.BIG_ENDIAN
        val gps = emptySlots(order).map { e ->
            when (e.tag) {
                1 -> Entry(1, 2, 2, ascii("N"))
                2 -> Entry(2, 5, 3, rationals(order, 43 to 1, 4 to 1, 0 to 1))
                else -> e
            }
        }
        val before = tiff(order, gps)
        val io = Mem(before.copyOf())
        assertEquals(RawGpsWriter.Result.AlreadyHas, RawGpsWriter.write(io, 35.0, 135.0, t))
        assertArrayEquals(before, io.data)
    }

    @Test
    fun TIFF_でなければ何もしない() {
        val before = "FUJIFILMCCD-RAW 0201".toByteArray().copyOf(64)
        val io = Mem(before.copyOf())
        assertTrue(RawGpsWriter.write(io, 35.0, 135.0, t) is RawGpsWriter.Result.Unsupported)
        assertArrayEquals(before, io.data)
    }
    // 書く場所の範囲と重なりの確かめ（棚卸し E-8）

    /** ifdAt の IFD で tag の項目の、値の欄（4 バイト）の場所 */
    private fun valueField(bytes: ByteArray, order: ByteOrder, ifdAt: Int, tag: Int): Int {
        val b = ByteBuffer.wrap(bytes).order(order)
        val i = (0 until b.getShort(ifdAt).toInt()).first { b.getShort(ifdAt + 2 + 12 * it).toInt() and 0xFFFF == tag }
        return ifdAt + 2 + 12 * i + 8
    }

    private fun gpsIfdAt(bytes: ByteArray, order: ByteOrder) = ByteBuffer.wrap(bytes).order(order).getInt(valueField(bytes, order, 8, 0x8825))

    private fun withInt(bytes: ByteArray, order: ByteOrder, at: Int, v: Int) = bytes.copyOf().also { ByteBuffer.wrap(it).order(order).putInt(at, v) }

    @Test
    fun 緯度の値の場所がファイルの外なら書かない() {
        val order = ByteOrder.LITTLE_ENDIAN
        val base = tiff(order, emptySlots(order))
        val before = withInt(base, order, valueField(base, order, gpsIfdAt(base, order), 2), base.size + 100)
        val io = Mem(before.copyOf())
        assertTrue(RawGpsWriter.write(io, 35.0, 135.0, t) is RawGpsWriter.Result.Unsupported)
        assertArrayEquals(before, io.data)
    }

    @Test
    fun 経度の値の場所がヘッダーやIFDと重なるなら書かない() {
        val order = ByteOrder.BIG_ENDIAN
        val base = tiff(order, emptySlots(order))
        for (at in listOf(0, 8, gpsIfdAt(base, order))) {
            val before = withInt(base, order, valueField(base, order, gpsIfdAt(base, order), 4), at)
            val io = Mem(before.copyOf())
            assertTrue("at=$at", RawGpsWriter.write(io, 35.0, 135.0, t) is RawGpsWriter.Result.Unsupported)
            assertArrayEquals(before, io.data)
        }
    }

    @Test
    fun 緯度と経度の値の場所が重なるなら書かない() {
        val order = ByteOrder.LITTLE_ENDIAN
        val base = tiff(order, emptySlots(order))
        val gps = gpsIfdAt(base, order)
        val latAt = ByteBuffer.wrap(base).order(order).getInt(valueField(base, order, gps, 2))
        val before = withInt(base, order, valueField(base, order, gps, 4), latAt + 8)
        val io = Mem(before.copyOf())
        assertTrue(RawGpsWriter.write(io, 35.0, 135.0, t) is RawGpsWriter.Result.Unsupported)
        assertArrayEquals(before, io.data)
    }

    @Test
    fun GPS_の欄がファイルの外を指すなら書かない() {
        val order = ByteOrder.LITTLE_ENDIAN
        val base = tiff(order, emptySlots(order))
        for (at in listOf(0, base.size - 4, Int.MAX_VALUE)) {
            val before = withInt(base, order, valueField(base, order, 8, 0x8825), at)
            val io = Mem(before.copyOf())
            assertTrue("at=$at", RawGpsWriter.write(io, 35.0, 135.0, t) is RawGpsWriter.Result.Unsupported)
            assertArrayEquals(before, io.data)
        }
    }

    @Test
    fun IFD0_がファイルの外なら書かない() {
        val order = ByteOrder.BIG_ENDIAN
        val before = withInt(tiff(order, null), order, 4, 5000)
        val io = Mem(before.copyOf())
        assertTrue(RawGpsWriter.write(io, 35.0, 135.0, t) is RawGpsWriter.Result.Unsupported)
        assertArrayEquals(before, io.data)
    }

    @Test
    fun _4GB_を超える_RAW_には書かない() {
        val order = ByteOrder.LITTLE_ENDIAN
        val before = tiff(order, listOf(Entry(0, 1, 4, byteArrayOf(2, 3, 0, 0))))
        val io = object : RawGpsWriter.Io {
            var writes = 0
            override fun size() = 5L shl 30
            override fun read(pos: Long, n: Int) = before.copyOfRange(pos.toInt(), pos.toInt() + n)
            override fun write(pos: Long, bytes: ByteArray) {
                writes++
            }
        }
        assertTrue(RawGpsWriter.write(io, 35.0, 135.0, t) is RawGpsWriter.Result.Unsupported)
        assertEquals(0, io.writes)
    }
}
