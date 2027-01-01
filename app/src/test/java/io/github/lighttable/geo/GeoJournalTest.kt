package io.github.lighttable.geo

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 位置を書く前の退避と、起動時の書き戻し（棚卸し E-1・E-9） */
class GeoJournalTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** メモリの上の写真。failAfter 回書いたら、次の書き込みで止まる（アプリが終わった代わり） */
    private class MemTarget(bytes: ByteArray, var failAfter: Int = Int.MAX_VALUE) : GeoJournal.Target {
        var data = bytes
        var writes = 0
        var closed = false
        var synced = 0
        override fun sync() {
            synced++
        }
        override fun size() = data.size.toLong()
        override fun read(pos: Long, n: Int) = data.copyOfRange(pos.toInt(), pos.toInt() + n)
        override fun write(pos: Long, bytes: ByteArray) {
            if (writes++ >= failAfter) throw Stop()
            val end = pos.toInt() + bytes.size
            if (end > data.size) data = data.copyOf(end)
            bytes.copyInto(data, pos.toInt())
        }
        override fun truncate(size: Long) {
            data = data.copyOf(size.toInt())
        }
        override fun close() {
            closed = true
        }
    }

    private class Stop : RuntimeException()

    private fun photo(n: Int) = ByteArray(n) { (it * 7 + 3).toByte() }

    private fun dir() = File(tmp.root, "geo-journal")

    @Test
    fun 書き換えの途中で終わっても次の起動で元に戻す() {
        val original = photo(200)
        val target = MemTarget(original.copyOf())
        val guard = GeoJournal(dir()).guard(target, "content://media/1")
        guard.write(10, ByteArray(20) { 1 })
        guard.write(15, ByteArray(30) { 2 }) // 前の書き込みと重なる
        guard.write(200, ByteArray(50) { 3 }) // 末尾に足す
        // finish を呼ばずに終わった

        val result = GeoJournal(dir()).recover { key -> target.takeIf { key == "content://media/1" } }
        assertEquals(listOf(GeoJournal.Outcome.Restored("content://media/1")), result)
        assertArrayEquals(original, target.data)
        assertTrue(target.closed)
        assertEquals(1, target.synced)
        assertTrue(dir().listFiles().orEmpty().isEmpty())
    }

    @Test
    fun 大きさが元と同じまま中身が崩れた写真も元に戻す() {
        // エミュレータで、12 MB の JPEG を書いている途中で終わらせると、大きさは元のまま、Exif のあとが崩れた（E-1）。
        // 書き戻すかは退避が残っているかで決め、大きさでは決めない
        val original = photo(300)
        val target = MemTarget(original.copyOf())
        GeoJournal(dir()).guard(target, "k").protect(0, original.size.toLong())
        target.write(120, ByteArray(40) { 7 })
        assertEquals(original.size, target.data.size)

        assertEquals(listOf(GeoJournal.Outcome.Restored("k")), GeoJournal(dir()).recover { target })
        assertArrayEquals(original, target.data)
    }

    @Test
    fun 全体を退避してから書き換えるJPEGも元に戻す() {
        val original = photo(300)
        val target = MemTarget(original.copyOf())
        val guard = GeoJournal(dir()).guard(target, "k")
        guard.protect(0, original.size.toLong())
        target.write(0, ByteArray(100) { 9 }) // Exif を書き直している途中で終わった
        target.truncate(150)

        GeoJournal(dir()).recover { target }
        assertArrayEquals(original, target.data)
    }

    @Test
    fun 書き終えたら退避を消し書き戻さない() {
        val target = MemTarget(photo(100))
        val guard = GeoJournal(dir()).guard(target, "k")
        guard.write(4, byteArrayOf(1, 2, 3, 4))
        guard.finish()
        val written = target.data.copyOf()

        assertEquals(1, target.synced) // 写真を書き切ってから退避を消す
        assertEquals(emptyList<GeoJournal.Outcome>(), GeoJournal(dir()).recover { target })
        assertArrayEquals(written, target.data)
    }

    @Test
    fun 書き込みが失敗したらその場で元に戻す() {
        val original = photo(100)
        val target = MemTarget(original.copyOf(), failAfter = 2)
        val guard = GeoJournal(dir()).guard(target, "k")
        guard.write(0, ByteArray(10) { 1 })
        guard.write(50, ByteArray(10) { 2 })
        runCatching { guard.write(90, ByteArray(10) { 3 }) }
        target.failAfter = Int.MAX_VALUE
        guard.rollback()

        assertArrayEquals(original, target.data)
        assertTrue(dir().listFiles().orEmpty().isEmpty())
    }

    @Test
    fun 途中で切れた最後の記録は飛ばす() {
        val original = photo(100)
        val target = MemTarget(original.copyOf())
        val guard = GeoJournal(dir()).guard(target, "k")
        guard.write(0, ByteArray(10) { 1 })
        guard.protect(40, 20) // 退避を書いている途中で終わった（写真はまだ書き換えていない）
        val journal = dir().listFiles()!!.single()
        RandomAccessFile(journal, "rw").use { it.setLength(it.length() - 5) }

        GeoJournal(dir()).recover { target }
        assertArrayEquals(original, target.data)
    }

    @Test
    fun 消えたファイルの退避は捨て_開けないファイルの退避は残す() {
        GeoJournal(dir()).guard(MemTarget(photo(10)), "gone").write(0, byteArrayOf(1))
        GeoJournal(dir()).guard(MemTarget(photo(10)), "denied").write(0, byteArrayOf(1))

        val result = GeoJournal(dir()).recover { key -> if (key == "gone") null else throw SecurityException("no") }
        assertTrue(GeoJournal.Outcome.Gone("gone") in result)
        assertTrue(result.any { it is GeoJournal.Outcome.Kept && it.key == "denied" })
        assertEquals(1, dir().listFiles()!!.size)
    }

    @Test
    fun 書く許可がなくて戻せない写真だけを許可を取り直して戻す写真にする() {
        // ほかのアプリの写真は、強制停止や再起動で書く許可が消えると開けない（E-1。2026-12-08 に利用者が決めた）
        val outcomes = listOf(
            GeoJournal.Outcome.Restored("a"),
            GeoJournal.Outcome.Gone("b"),
            GeoJournal.Outcome.Kept("c", SecurityException("no")),
            GeoJournal.Outcome.Kept("d", IOException("disk")),
            GeoJournal.Outcome.Kept("c", SecurityException("again")),
        )
        assertEquals(listOf("c"), GeoJournal.needsPermission(outcomes))
    }

    @Test
    fun 名前を付ける前の書きかけの退避は捨てる() {
        dir().mkdirs()
        File(dir(), "0-0.tmp").writeBytes(byteArrayOf(1, 2, 3))
        assertEquals(emptyList<GeoJournal.Outcome>(), GeoJournal(dir()).recover { throw IOException("呼ばない") })
        assertTrue(dir().listFiles().orEmpty().isEmpty())
    }

    @Test
    fun RAW_の欄の書き換えの途中で終わっても元に戻す() {
        // 緯度を書いて経度の前で終わると「緯度だけ正しく経度 0」になる（E-9）。退避から戻せば位置なしのまま
        val original = tiffWithEmptyGps()
        val target = MemTarget(original.copyOf(), failAfter = 2)
        val guard = GeoJournal(dir()).guard(target, "raw")
        val io = object : RawGpsWriter.Io {
            override fun size() = target.size()
            override fun read(pos: Long, n: Int) = target.read(pos, n)
            override fun write(pos: Long, bytes: ByteArray) = guard.write(pos, bytes)
        }
        runCatching { RawGpsWriter.write(io, 35.0, 135.0, null) }
        assertTrue(!original.contentEquals(target.data))
        target.failAfter = Int.MAX_VALUE

        GeoJournal(dir()).recover { target }
        assertArrayEquals(original, target.data)
    }

    /** IFD0 に GPSInfo、GPS の欄に 0 で埋めた緯度・経度（Leica の DNG の形） */
    private fun tiffWithEmptyGps(): ByteArray {
        val order = ByteOrder.LITTLE_ENDIAN
        val b = ByteBuffer.allocate(256).order(order)
        b.put("II".toByteArray()).putShort(42).putInt(8)
        b.putShort(1).putShort(0x8825.toShort()).putShort(4).putInt(1).putInt(26).putInt(0) // IFD0 は 8〜25
        val gpsAt = 26
        val dataAt = gpsAt + 2 + 12 * 4 + 4
        b.position(gpsAt)
        b.putShort(4)
        b.putShort(1).putShort(2).putInt(2).putInt(0)
        b.putShort(2).putShort(5).putInt(3).putInt(dataAt)
        b.putShort(3).putShort(2).putInt(2).putInt(0)
        b.putShort(4).putShort(5).putInt(3).putInt(dataAt + 24)
        b.putInt(0)
        b.position(dataAt)
        repeat(6) { b.putInt(0).putInt(1) }
        repeat(16) { b.put(0x5A) }
        return b.array().copyOf(b.position())
    }
}
