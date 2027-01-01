package io.github.lighttable.geo

import io.github.lighttable.exif.RawPreviewExtractor
import io.github.lighttable.exif.Tiff
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * TIFF 系の RAW（DNG・NEF・CR2・ARW など）に、GPS の欄を書く（SPEC 8.3、docs/spike-geotag.md 6 章）。
 * すでに緯度・経度が入っていれば書かない（GPS 付きのカメラの位置を残す）。
 *
 * ファイルの中のデータは動かさない（メーカーノートなどが、ファイルの先頭からの位置で中を指しているため）。
 * 1. GPS の欄に、書きたい項目が同じ型・同じ数で揃っていれば、値だけをその場で書き換える（サイズは変わらない）。
 * 2. 揃っていなければ、新しい GPS の欄をファイルの末尾に足し、IFD0 の GPSInfo の参照（4 バイト）を差し替える。
 * 3. IFD0 に GPSInfo がなければ、GPSInfo を足した IFD0 の写しも末尾に足し、ヘッダーの IFD0 の位置（4 バイト）を差し替える。
 * 参照の差し替えは最後に行う。途中で止まっても、元の欄を指したままになる。
 */
object RawGpsWriter {

    /** ファイルの読み書き。位置はファイルの先頭からのバイト数 */
    interface Io {
        fun size(): Long
        fun read(pos: Long, n: Int): ByteArray
        fun write(pos: Long, bytes: ByteArray)
    }

    sealed interface Result {
        data class InPlace(val tags: Int) : Result
        data class Appended(val gpsAt: Long, val relocatedIfd0: Boolean, val grownBy: Long) : Result
        data class Unsupported(val reason: String) : Result

        /** すでに位置が入っている */
        data object AlreadyHas : Result
    }

    private class Value(val tag: Int, val type: Int, val count: Int, val bytes: ByteArray)

    /** @param relocate 試験用。GPSInfo があっても、ないものとして 3 の手順を通す */
    fun write(io: Io, lat: Double, lon: Double, utc: Instant?, relocate: Boolean = false): Result {
        val size = io.size()
        // TIFF の場所は 32 bit。末尾に足す欄の場所が折り返さないよう、4 GB 近くより大きいファイルには書かない（E-8）
        if (size > MAX_SIZE) return Result.Unsupported("4 GB を超える")
        val src = object : RawPreviewExtractor.Source {
            override val size = size
            override fun read(offset: Long, length: Int): ByteArray {
                val n = minOf(length.toLong(), size - offset)
                return if (offset < 0 || n <= 0) ByteArray(0) else io.read(offset, n.toInt())
            }
        }
        val head = src.read(0, 8)
        if (head.size < 8 || Tiff.byteOrder(head[0], head[1]) == null) return Result.Unsupported("TIFF ではない")
        val (order, ifd0At) = Tiff.header(src) ?: return Result.Unsupported("TIFF の印（42）がないか、IFD0 がファイルの外")
        val ifd0 = Tiff.readIfd(src, order, ifd0At) ?: return Result.Unsupported("IFD0 がファイルに収まらない")

        val values = gpsValues(order, lat, lon, utc)
        val gpsInfo = ifd0.entries.indexOfFirst { it.tag == TAG_GPS_INFO }.takeIf { it >= 0 && !relocate }

        // 1. その場で書き換える
        if (gpsInfo != null) {
            val gpsAt = ifd0.entries[gpsInfo].num(order)
            val gps = Tiff.readIfd(src, order, gpsAt)?.takeIf { it.at >= 8 && !Tiff.overlaps(it.at, it.end - it.at, ifd0.at, ifd0.end - ifd0.at) }
                ?: return Result.Unsupported("GPS の欄がファイルの外か、IFD0 と重なる")
            // 値を欄の外に置く項目（緯度・経度・時刻）の場所は、ファイルの中で、頭・IFD0・GPS の欄と重ならないものだけを読み書きする（E-8）
            val fixed = listOf(0L to 8L, ifd0.at to ifd0.end - ifd0.at, gps.at to gps.end - gps.at)
            val sound = { at: Long, n: Long -> Tiff.inside(at, n, size) && fixed.none { (f, fn) -> Tiff.overlaps(at, n, f, fn) } }
            if (hasPosition(src, order, gps.entries, sound)) return Result.AlreadyHas
            val slots = values.map { v -> gps.entries.indexOfFirst { it.tag == v.tag && it.type == v.type && it.count == v.count.toLong() } }
            if (slots.all { it >= 0 }) {
                val patches = values.zip(slots).map { (v, i) ->
                    val at = if (v.bytes.size <= 4) gpsAt + 2 + 12L * i + 8 else gps.entries[i].num(order)
                    at to if (v.bytes.size <= 4) v.bytes.copyOf(4) else v.bytes
                }
                // 値の場所が正しく、互いに重ならないときだけ書く
                val outside = patches.filter { (_, b) -> b.size > 4 }
                val ok = outside.all { (at, b) -> sound(at, b.size.toLong()) } &&
                    outside.indices.all { i -> (i + 1 until outside.size).none { j -> Tiff.overlaps(outside[i].first, outside[i].second.size.toLong(), outside[j].first, outside[j].second.size.toLong()) } }
                if (!ok) return Result.Unsupported("GPS の値の場所が正しくない")
                // 状態（GPSStatus）が「無効」（V）なら「有効」（A）にする。Leica は欄を V で用意している
                val status = gps.entries.indexOfFirst { it.tag == TAG_GPS_STATUS && it.type == TYPE_ASCII && it.count == 2L }
                patches.forEach { (at, b) -> io.write(at, b) }
                if (status >= 0) io.write(gpsAt + 2 + 12L * status + 8, byteArrayOf('A'.code.toByte(), 0, 0, 0))
                return Result.InPlace(patches.size)
            }
        }

        // 2. 新しい GPS の欄を末尾に足す
        val before = io.size()
        val gpsAt = align(before)
        val gpsBlock = buildIfd(order, gpsAt, values.map { it.tag to it }, next = 0)
        io.write(before, ByteArray((gpsAt - before).toInt()) + gpsBlock)
        val pointer = ByteBuffer.allocate(4).order(order).putInt(gpsAt.toInt()).array()
        if (gpsInfo != null) {
            io.write(ifd0At + 2 + 12L * gpsInfo + 8, pointer)
            return Result.Appended(gpsAt, relocatedIfd0 = false, grownBy = io.size() - before)
        }

        // 3. GPSInfo を足した IFD0 の写しを末尾に足し、ヘッダーを差し替える
        val end = io.size()
        val newIfd0At = align(end)
        val entries = ifd0.entries.filter { it.tag != TAG_GPS_INFO } + Tiff.Entry(TAG_GPS_INFO, TYPE_LONG, 1, pointer)
        val block = rawIfd(order, entries.sortedBy { it.tag }, ifd0.next)
        io.write(end, ByteArray((newIfd0At - end).toInt()) + block)
        io.write(4, ByteBuffer.allocate(4).order(order).putInt(newIfd0At.toInt()).array())
        return Result.Appended(gpsAt, relocatedIfd0 = true, grownBy = io.size() - before)
    }

    private fun gpsValues(order: ByteOrder, lat: Double, lon: Double, utc: Instant?): List<Value> = buildList {
        fun ascii(s: String) = (s + "\u0000").toByteArray(Charsets.US_ASCII)
        fun rationals(vararg pairs: Pair<Long, Long>) = ByteBuffer.allocate(8 * pairs.size).order(order).apply {
            pairs.forEach { (n, d) -> putInt(n.toInt()); putInt(d.toInt()) }
        }.array()
        fun dms(deg: Double): ByteArray {
            val a = abs(deg)
            val d = a.toLong()
            val m = ((a - d) * 60).toLong()
            val s = ((a - d - m / 60.0) * 3600 * 1000).roundToLong()
            return rationals(d to 1, m to 1, s to 1000)
        }
        add(Value(1, TYPE_ASCII, 2, ascii(if (lat >= 0) "N" else "S")))
        add(Value(2, TYPE_RATIONAL, 3, dms(lat)))
        add(Value(3, TYPE_ASCII, 2, ascii(if (lon >= 0) "E" else "W")))
        add(Value(4, TYPE_RATIONAL, 3, dms(lon)))
        if (utc != null) {
            val t = utc.atOffset(ZoneOffset.UTC)
            add(Value(7, TYPE_RATIONAL, 3, rationals(t.hour.toLong() to 1, t.minute.toLong() to 1, t.second.toLong() to 1)))
            add(Value(0x1D, TYPE_ASCII, 11, ascii("%04d:%02d:%02d".format(t.year, t.monthValue, t.dayOfMonth))))
        }
    }

    /**
     * 緯度と経度の欄があり、どちらかが 0 でなければ、位置が入っているとみる（0 で埋めた欄は空とみる）。
     * 値の場所が正しくない（sound でない）欄も空とみる（書くときに場所を確かめて、書かない）
     */
    private fun hasPosition(src: RawPreviewExtractor.Source, order: ByteOrder, gps: List<Tiff.Entry>, sound: (Long, Long) -> Boolean): Boolean {
        fun degrees(tag: Int): Double? {
            val e = gps.firstOrNull { it.tag == tag && it.type == TYPE_RATIONAL && it.count == 3L } ?: return null
            if (!sound(e.num(order), 24)) return null
            val bytes = src.read(e.num(order), 24).takeIf { it.size == 24 } ?: return null
            val b = ByteBuffer.wrap(bytes).order(order)
            return (0 until 3).sumOf { i ->
                val n = b.getInt(i * 8).toLong() and 0xFFFFFFFFL
                val d = b.getInt(i * 8 + 4).toLong() and 0xFFFFFFFFL
                if (d == 0L) 0.0 else n.toDouble() / d / listOf(1.0, 60.0, 3600.0)[i]
            }
        }
        val lat = degrees(2) ?: return false
        val lon = degrees(4) ?: return false
        return lat != 0.0 || lon != 0.0
    }

    /** 新しい GPS の欄（版の番号を先頭に足す）。値は欄のすぐ後ろに置く */
    private fun buildIfd(order: ByteOrder, at: Long, values: List<Pair<Int, Value>>, next: Long): ByteArray {
        val all = (listOf(0 to Value(0, TYPE_BYTE, 4, byteArrayOf(2, 3, 0, 0))) + values).sortedBy { it.first }.map { it.second }
        var dataAt = at + 2 + 12L * all.size + 4
        val data = java.io.ByteArrayOutputStream()
        val entries = all.map { v ->
            if (v.bytes.size <= 4) Tiff.Entry(v.tag, v.type, v.count.toLong(), v.bytes.copyOf(4))
            else {
                val e = Tiff.Entry(v.tag, v.type, v.count.toLong(), ByteBuffer.allocate(4).order(order).putInt(dataAt.toInt()).array())
                data.write(v.bytes); dataAt += v.bytes.size
                if (v.bytes.size % 2 == 1) { data.write(0); dataAt++ }
                e
            }
        }
        return rawIfd(order, entries, next) + data.toByteArray()
    }

    private fun rawIfd(order: ByteOrder, entries: List<Tiff.Entry>, next: Long): ByteArray {
        val b = ByteBuffer.allocate(2 + 12 * entries.size + 4).order(order)
        b.putShort(entries.size.toShort())
        entries.forEach { b.putShort(it.tag.toShort()); b.putShort(it.type.toShort()); b.putInt(it.count.toInt()); b.put(it.raw) }
        b.putInt(next.toInt())
        return b.array()
    }

    private fun align(pos: Long) = (pos + 3) / 4 * 4

    /** これより大きいファイルには書かない（4 GB から、末尾に足す GPS の欄と IFD0 の写しのぶんを引いた） */
    private const val MAX_SIZE = 0xFFFFFFFFL - 0x10000

    private const val TAG_GPS_INFO = 0x8825
    private const val TAG_GPS_STATUS = 9
    private const val TYPE_BYTE = 1
    private const val TYPE_ASCII = 2
    private const val TYPE_LONG = 4
    private const val TYPE_RATIONAL = 5
}
