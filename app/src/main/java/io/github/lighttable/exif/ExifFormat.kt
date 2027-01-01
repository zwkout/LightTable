package io.github.lighttable.exif

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 撮影情報の書き方（ビューア、インポートの全画面表示、ギャラリーのキャプション）。ない項目は、ギャラリーでは出さず、ほかの 2 つでは「--mm」のように場所だけ残す（CLAUDE.md 方針 8）。
 * 数字と単位の書き方はカメラの表記にそろえ、言語によらない。
 */
object ExifFormat {

    /**
     * 撮影情報の 1 項目。何の項目かと、数字・その前後の単位（f/、mm、s、ISO）を分けて持つ。
     * ギャラリーのキャプションでは、ビューアと違う書き方（[camera]）にするため
     */
    data class Part(val kind: Kind, val prefix: String, val number: String, val suffix: String) {
        override fun toString() = prefix + number + suffix
    }

    enum class Kind { FOCAL, APERTURE, EXPOSURE, ISO }

    /**
     * ギャラリーのキャプションの書き方。カメラの画面やレンズの刻印に寄せる（2026-11-27 に利用者が決めた）：
     * 絞りは「ƒ2」、1 秒より短いシャッター速度にも s を付けて「1/500s」、ISO は数字との間を空けて「ISO 200」
     */
    fun camera(p: Part): String = when (p.kind) {
        Kind.APERTURE -> "ƒ" + p.number
        Kind.EXPOSURE -> p.number + "s"
        Kind.ISO -> "ISO " + p.number
        Kind.FOCAL -> p.toString()
    }

    /** 焦点距離・絞り・シャッター速度・ISO のうち、あるものを、この順に */
    fun parts(focal: Double?, fNumber: Double?, exposure: Double?, iso: Int?): List<Part> =
        listOfNotNull(focalPart(focal), fNumberPart(fNumber), exposurePart(exposure), isoPart(iso))

    /** ビューアの撮影情報の 1 マス。text は出す文字、known は値があるか */
    data class Slot(val text: String, val known: Boolean)

    /**
     * ビューアの撮影情報の 4 マス。いつも同じ 4 つを同じ順に返し、ない項目は「--mm」「f/--」「1/--」「ISO--」にする
     * （2026-12-29 に利用者が決めた）。4 つともない写真（スクリーンショットや動画など）では空
     */
    fun slots(focal: Double?, fNumber: Double?, exposure: Double?, iso: Int?): List<Slot> {
        val parts = parts(focal, fNumber, exposure, iso).associateBy { it.kind }
        if (parts.isEmpty()) return emptyList()
        return Kind.entries.map { kind -> parts[kind]?.let { Slot(it.toString(), known = true) } ?: Slot(missing(kind), known = false) }
    }

    /** 4 つとも欠けたマス。読み終える前に、場所を取っておくのに使う */
    val blankSlots: List<Slot> = Kind.entries.map { Slot(missing(it), known = false) }

    private fun missing(kind: Kind): String = when (kind) {
        Kind.FOCAL -> "--mm"
        Kind.APERTURE -> "f/--"
        Kind.EXPOSURE -> "1/--"
        Kind.ISO -> "ISO--"
    }

    /** 2.8 → "f/2.8"、2.0 → "f/2"、0.95 → "f/0.95"（1 未満だけ小数 2 桁。2026-12-07 に利用者が決めた。E-5） */
    private fun fNumberPart(v: Double?): Part? = v?.takeIf { it > 0 }?.let { Part(Kind.APERTURE, "f/", trim(it, if (it < 1) 2 else 1), "") }

    /** 0.002 → "1/500"、1/12 → "1/12"、2.0 → "2s"、1.5 → "1.5s" */
    private fun exposurePart(v: Double?): Part? {
        val t = v?.takeIf { it > 0 } ?: return null
        if (t >= 1.0) return Part(Kind.EXPOSURE, "", trim(t, 1), "s")
        val denom = 1.0 / t
        // 1/3、1/2.5 のような分母も、整数に近ければ整数で
        return Part(Kind.EXPOSURE, "", "1/" + if (abs(denom - denom.roundToInt()) < 0.05 || denom >= 10) denom.roundToInt().toString() else trim(denom, 1), "")
    }

    /** 200 → "ISO200" */
    private fun isoPart(v: Int?): Part? = v?.takeIf { it > 0 }?.let { Part(Kind.ISO, "ISO", it.toString(), "") }

    /** 50.0 → "50mm"、5.56 → "5.6mm"（10mm 未満は小数 1 桁まで） */
    private fun focalPart(v: Double?): Part? =
        v?.takeIf { it > 0 }?.let { Part(Kind.FOCAL, "", if (it < 10) trim(it, 1) else it.roundToInt().toString(), "mm") }

    private fun trim(v: Double, digits: Int): String {
        val s = String.format(Locale.ROOT, "%.${digits}f", v)
        return s.trimEnd('0').trimEnd('.')
    }
}
