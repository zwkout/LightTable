package io.github.lighttable.exif

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * TIFF の IFD の読み方と、場所の範囲の確かめ（棚卸し E-16）。Android に依らない。
 * RAW のプレビュー探しと向き（[RawPreviewExtractor]）、RAW への位置の書き込み（geo/RawGpsWriter）が同じ読み方をする。
 * IFD はファイルの中に収まるものだけを読む。壊れたファイルの値で、ファイルの外や先頭を指す場所を読み書きしないように。
 */
object Tiff {

    /** 1 つの IFD に、これより多い項目があれば壊れているとみる */
    const val MAX_ENTRIES = 1000

    /** IFD の 1 項目。raw は値の欄の 4 バイト（値そのものか、値の場所） */
    class Entry(val tag: Int, val type: Int, val count: Long, val raw: ByteArray) {
        /** 値の欄を数として読む（SHORT は 2 バイト、ほかは 4 バイト。場所や長さを指すタグに使う） */
        fun num(order: ByteOrder): Long {
            val b = ByteBuffer.wrap(raw).order(order)
            return if (type == TYPE_SHORT) (b.getShort(0).toLong() and 0xFFFF) else (b.getInt(0).toLong() and 0xFFFFFFFFL)
        }
    }

    /** at にある IFD。end は項目の並びと次の IFD の場所の終わり */
    class Ifd(val at: Long, val entries: List<Entry>, val next: Long) {
        val end: Long get() = at + 2 + 12L * entries.size + 4
        operator fun get(tag: Int): Entry? = entries.firstOrNull { it.tag == tag }
    }

    fun byteOrder(a: Byte, b: Byte): ByteOrder? = when {
        a == 'I'.code.toByte() && b == 'I'.code.toByte() -> ByteOrder.LITTLE_ENDIAN
        a == 'M'.code.toByte() && b == 'M'.code.toByte() -> ByteOrder.BIG_ENDIAN
        else -> null
    }

    /**
     * 先頭 8 バイトから、バイト順と IFD0 の場所。TIFF でない・印が magics にない・IFD0 がファイルの外なら null。
     * 印は 42（TIFF）のほか、RW2 は 0x55、ORF は 0x4F52・0x5352
     */
    fun header(src: RawPreviewExtractor.Source, magics: Set<Int> = setOf(42)): Pair<ByteOrder, Long>? {
        val head = src.read(0, 8)
        if (head.size < 8) return null
        val order = byteOrder(head[0], head[1]) ?: return null
        val h = ByteBuffer.wrap(head).order(order)
        if ((h.getShort(2).toInt() and 0xFFFF) !in magics) return null
        val ifd0 = h.getInt(4).toLong() and 0xFFFFFFFFL
        if (ifd0 < 8 || ifd0 >= src.size) return null
        return order to ifd0
    }

    /**
     * at にある IFD を読む。項目の並びがファイルに収まらない・[MAX_ENTRIES] を超えるなら null。
     * 次の IFD の場所（4 バイト）が読めなければ 0（終わり）とみる
     */
    fun readIfd(src: RawPreviewExtractor.Source, order: ByteOrder, at: Long): Ifd? {
        if (!inside(at, 2, src.size)) return null
        val countBytes = src.read(at, 2)
        if (countBytes.size < 2) return null
        val n = ByteBuffer.wrap(countBytes).order(order).getShort().toInt() and 0xFFFF
        if (n > MAX_ENTRIES || !inside(at + 2, 12L * n, src.size)) return null
        val bytes = src.read(at + 2, 12 * n + 4)
        if (bytes.size < 12 * n) return null
        val b = ByteBuffer.wrap(bytes).order(order)
        val entries = List(n) { i ->
            val p = i * 12
            Entry(b.getShort(p).toInt() and 0xFFFF, b.getShort(p + 2).toInt() and 0xFFFF, b.getInt(p + 4).toLong() and 0xFFFFFFFFL, bytes.copyOfRange(p + 8, p + 12))
        }
        val next = if (bytes.size >= 12 * n + 4) b.getInt(12 * n).toLong() and 0xFFFFFFFFL else 0L
        return Ifd(at, entries, next)
    }

    /** offset から length バイトが、大きさ size のファイルに収まるか */
    fun inside(offset: Long, length: Long, size: Long): Boolean = offset >= 0 && length >= 0 && length <= size && offset <= size - length

    /** 2 つの範囲 [a, a + aLen) と [b, b + bLen) が重なるか */
    fun overlaps(a: Long, aLen: Long, b: Long, bLen: Long): Boolean = a < b + bLen && b < a + aLen

    /** pos の 4 バイトを符号なしの数で読む。読めなければ null */
    fun u32At(src: RawPreviewExtractor.Source, order: ByteOrder, pos: Long): Long? {
        val b = src.read(pos, 4)
        if (b.size < 4) return null
        return ByteBuffer.wrap(b).order(order).getInt().toLong() and 0xFFFFFFFFL
    }

    const val TYPE_SHORT = 3
}
