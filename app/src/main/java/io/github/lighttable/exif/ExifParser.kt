package io.github.lighttable.exif

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** 写真 1 枚から読んだ撮影情報。ない項目・不正な値は null（表示しない） */
data class ExifData(
    val make: String? = null,
    val model: String? = null,
    val cameraKey: String? = null,
    val lens: String? = null,
    val fNumber: Double? = null,
    /** 秒 */
    val exposureTime: Double? = null,
    val iso: Int? = null,
    /** mm */
    val focalLength: Double? = null,
    /** カメラの時計の日時（タイムゾーンなし） */
    val takenLocal: LocalDateTime? = null,
    /** タイムゾーン（分）。撮影日時を取った欄と対になる時差（DateTimeOriginal なら OffsetTimeOriginal）がなければ null */
    val offsetMinutes: Int? = null,
    /** UTC のミリ秒。タイムゾーンがなければ端末のタイムゾーンとみなす */
    val takenAt: Long? = null,
    /** 表示するときに回す角度（0・90・180・270）。反転を含む値は回す角度だけ（[ExifOrientation]）。Orientation がない・不正なら null */
    val orientation: Int? = null,
    /** 撮った場所（度）。GPS の欄がない、0,0、範囲の外なら null（SPEC 8.7） */
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** 写真ごとの一意の ID（ImageUniqueID）。現像の書き出しにも元と同じ値が残る。空・すべて 0 なら null（SPEC 3.4） */
    val imageUniqueId: String? = null,
    /**
     * 現像の元のファイル名（拡張子つき。XMP の crs:RawFileName）。Lightroom などの書き出しにだけ入る。なければ null（SPEC 3.4）。
     * 例：`L1005562.jpg`・`L1005562 (1).jpg` はどちらも `L1005562.DNG`
     */
    val sourceName: String? = null,
    /**
     * ファイルが作られた日時（UTC のミリ秒。Exif の DateTime）。現像の書き出しでは書き出した日時になる。
     * タイムゾーンは OffsetTime、なければ端末のタイムゾーンとみなす。ないか不正なら null（SPEC 3.4 の表紙の順）
     */
    val madeAt: Long? = null,
) {
    /**
     * カメラの時計の日時（takenLocal）を UTC とみなしたミリ秒。時差によらず、カメラの時計に出ていた日時。
     * 端末の時刻帯が変わっても変わらないので、索引に持って束ね（ShotLinking）と撮った所の日時の表示に使う（E-3・G-4）
     */
    val takenClock: Long? get() = takenLocal?.toEpochSecond(ZoneOffset.UTC)?.times(1000)
}

/**
 * Exif のタグの文字列から ExifData を作る。Android に依存しない（単体テストできる）。
 * 機種によって項目が欠けたり、未設定を表す値が入ったりするので、それらは null にする。
 * 例：Leica M Typ 262 で 6 ビットコードのないレンズ → 絞り値なし、焦点距離 0/1、レンズ名 "not selected"。
 */
object ExifParser {

    /** ExifInterface のタグ名（androidx.exifinterface の定数と同じ文字列） */
    object Tags {
        const val MAKE = "Make"
        const val MODEL = "Model"
        const val LENS_MODEL = "LensModel"
        const val F_NUMBER = "FNumber"
        const val APERTURE_VALUE = "ApertureValue"
        const val EXPOSURE_TIME = "ExposureTime"
        const val ISO = "PhotographicSensitivity"
        const val FOCAL_LENGTH = "FocalLength"
        const val DATETIME_ORIGINAL = "DateTimeOriginal"
        const val DATETIME_DIGITIZED = "DateTimeDigitized"
        const val DATETIME = "DateTime"
        const val OFFSET_TIME_ORIGINAL = "OffsetTimeOriginal"
        const val OFFSET_TIME = "OffsetTime"
        const val OFFSET_TIME_DIGITIZED = "OffsetTimeDigitized"
        const val ORIENTATION = "Orientation"
        const val GPS_LATITUDE = "GPSLatitude"
        const val GPS_LATITUDE_REF = "GPSLatitudeRef"
        const val GPS_LONGITUDE = "GPSLongitude"
        const val GPS_LONGITUDE_REF = "GPSLongitudeRef"
        const val IMAGE_UNIQUE_ID = "ImageUniqueID"
    }

    /** レンズ名として意味のない値 */
    private val lensPlaceholders = Regex(
        """^(not selected|unknown|n/?a|none|-+|0+(\.0+)?\s*mm.*|\(?0+\)?)$""",
        RegexOption.IGNORE_CASE,
    )

    private val dateFormat = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")

    /** 撮影日時を探す順と、それぞれと対になる時差の欄 */
    private val DATE_TAGS = listOf(
        Tags.DATETIME_ORIGINAL to Tags.OFFSET_TIME_ORIGINAL,
        Tags.DATETIME_DIGITIZED to Tags.OFFSET_TIME_DIGITIZED,
        Tags.DATETIME to Tags.OFFSET_TIME,
    )

    /**
     * @param xmp XMP の文字列（JPEG の APP1 など）。読めなければ null
     * @param savedAt アプリの編集の書き出しなら、編集の設定に残した保存の時刻（UTC のミリ秒）。書き出しの DateTime は保存した時刻なので
     *   （ExportExif）、これと合う DateTime は撮影日時に使わない（K-6）。名前（`_edit`）では決めない：2026-12-03 より前の書き出しと
     *   ほかのアプリのファイルは、DateTime が撮影日時のことがある
     */
    fun parse(get: (String) -> String?, zone: ZoneId = ZoneId.systemDefault(), xmp: String? = null, savedAt: Long? = null): ExifData {
        val make = get(Tags.MAKE)?.let { CameraKey.clean(it) }
        val model = get(Tags.MODEL)?.let { CameraKey.clean(it) }
        // 撮影日時と時差は、対になる欄から取る（SPEC 8.2）。DateTimeOriginal から取ったときは OffsetTimeOriginal だけを使い、
        // なければ時差なし（端末のタイムゾーンとみなす）。書き出しの時差（OffsetTime）は、撮影日時を DateTime から取ったときだけ（E-7）
        val (local, offset) = DATE_TAGS.filterNot { it.first == Tags.DATETIME && isSavedTime(get, zone, savedAt) }.firstNotNullOfOrNull { (dateTag, offsetTag) ->
            get(dateTag)?.let { parseDateTime(it) }?.let { it to get(offsetTag)?.let { o -> parseOffset(o) } }
        } ?: (null to null)
        val takenAt = local?.let {
            val zoned = if (offset != null) it.atOffset(ZoneOffset.ofTotalSeconds(offset * 60)).toInstant() else it.atZone(zone).toInstant()
            zoned.toEpochMilli()
        }
        val madeAt = madeAt(get, zone)
        val position = position(get(Tags.GPS_LATITUDE), get(Tags.GPS_LATITUDE_REF), get(Tags.GPS_LONGITUDE), get(Tags.GPS_LONGITUDE_REF))
        return ExifData(
            make = make,
            model = model,
            cameraKey = CameraKey.of(make, model),
            lens = get(Tags.LENS_MODEL)?.let { CameraKey.clean(it) }?.takeUnless { lensPlaceholders.matches(it) },
            fNumber = positive(get(Tags.F_NUMBER)) ?: apertureFromApex(get(Tags.APERTURE_VALUE)),
            exposureTime = positive(get(Tags.EXPOSURE_TIME)),
            iso = positive(get(Tags.ISO)?.substringBefore(','))?.toInt(),
            focalLength = positive(get(Tags.FOCAL_LENGTH)),
            takenLocal = local,
            offsetMinutes = offset,
            takenAt = takenAt,
            orientation = orientationDegrees(get(Tags.ORIENTATION)),
            latitude = position?.first,
            longitude = position?.second,
            imageUniqueId = uniqueId(get(Tags.IMAGE_UNIQUE_ID)),
            sourceName = rawFileName(xmp),
            madeAt = madeAt,
        )
    }

    /** DateTime（と OffsetTime）の日時（UTC のミリ秒）。ないか不正なら null */
    private fun madeAt(get: (String) -> String?, zone: ZoneId): Long? = get(Tags.DATETIME)?.let { parseDateTime(it) }?.let { made ->
        val offset = get(Tags.OFFSET_TIME)?.let { parseOffset(it) }
        (if (offset != null) made.atOffset(ZoneOffset.ofTotalSeconds(offset * 60)).toInstant() else made.atZone(zone).toInstant()).toEpochMilli()
    }

    /** DateTime が、編集の書き出しを保存した時刻か（savedAt は編集の設定に残した時刻。書き出しと索引の更新の分だけ DateTime より遅い） */
    internal fun isSavedTime(get: (String) -> String?, zone: ZoneId, savedAt: Long?): Boolean {
        val made = if (savedAt == null) null else madeAt(get, zone)
        return made != null && savedAt!! - made in -1_000L..SAVE_TIME_LIMIT_MS
    }

    /** DateTime を書いてから編集の設定を残すまでの時間の上限 */
    private const val SAVE_TIME_LIMIT_MS = 10 * 60_000L

    /**
     * XMP から現像の元のファイル名（crs:RawFileName）を取り出す。属性の形（`crs:RawFileName="L1.DNG"`）と
     * 要素の形（`<crs:RawFileName>L1.DNG</crs:RawFileName>`）を読む。フォルダの部分は除く。なければ・空なら null
     */
    internal fun rawFileName(xmp: String?): String? {
        if (xmp == null) return null
        val raw = RAW_FILE_NAME_ATTR.find(xmp)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
            ?: RAW_FILE_NAME_ELEMENT.find(xmp)?.groupValues?.get(1)
            ?: return null
        return unescapeXml(raw).trim().substringAfterLast('/').substringAfterLast('\\').trim().takeIf { it.isNotEmpty() }
    }

    private val RAW_FILE_NAME_ATTR = Regex("""(?<![\w:])crs:RawFileName\s*=\s*(?:"([^"]*)"|'([^']*)')""")
    private val RAW_FILE_NAME_ELEMENT = Regex("""<crs:RawFileName\s*>([^<]*)</crs:RawFileName\s*>""")

    /** XML の文字参照（&amp; や &#38; など）を戻す */
    private fun unescapeXml(s: String): String = if ('&' !in s) s else Regex("""&(#x[0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos);""").replace(s) { m ->
        when (val e = m.groupValues[1]) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            else -> (if (e.startsWith("#x")) e.drop(2).toIntOrNull(16) else e.drop(1).toIntOrNull())
                ?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) } ?: m.value
        }
    }

    /** ImageUniqueID。前後の空白（と NUL）を除く。空・すべて 0 の値（未設定を表す）は null */
    internal fun uniqueId(s: String?): String? =
        s?.trim { it.isWhitespace() || it == '\u0000' }?.takeIf { v -> v.isNotEmpty() && v.any { it != '0' } }

    /**
     * GPS の欄（"35/1,40/1,4123/100" と "N"）を度にする（緯度, 経度）。
     * 南・西は負。向き（Ref）のない値、0,0（位置を伏せたファイルや、GPS を拾えなかったカメラが入れる値）、範囲の外は null
     */
    internal fun position(lat: String?, latRef: String?, lon: String?, lonRef: String?): Pair<Double, Double>? {
        val latSign = when (latRef?.trim()?.uppercase()) { "N" -> 1; "S" -> -1; else -> return null }
        val lonSign = when (lonRef?.trim()?.uppercase()) { "E" -> 1; "W" -> -1; else -> return null }
        val la = degrees(lat)?.times(latSign) ?: return null
        val lo = degrees(lon)?.times(lonSign) ?: return null
        if (la !in -90.0..90.0 || lo !in -180.0..180.0) return null
        if (abs(la) < ZERO && abs(lo) < ZERO) return null
        return la to lo
    }

    /** 「度,分,秒」の有理数（"35/1,40/1,4123/100"）を度にする。1 つだけなら度とみなす。読めなければ null */
    internal fun degrees(s: String?): Double? {
        val parts = s?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: return null
        if (parts.isEmpty() || parts.size > 3) return null
        var total = 0.0
        parts.forEachIndexed { i, p ->
            val v = rational(p) ?: return null
            total += v / listOf(1.0, 60.0, 3600.0)[i]
        }
        return total.takeIf { it.isFinite() }
    }

    /** "4123/100"、"35" を数にする。0 も読む。負・不正は null */
    private fun rational(t: String): Double? {
        val v = if ('/' in t) {
            val (n, d) = t.split('/', limit = 2).map { it.trim().toDoubleOrNull() ?: return null }
            if (d == 0.0) return null
            n / d
        } else {
            t.toDoubleOrNull() ?: return null
        }
        return v.takeIf { it >= 0 && it.isFinite() }
    }

    /** 0,0 とみなす幅（度）。伏せた位置は 0 で埋まる */
    private const val ZERO = 1e-7

    /** Exif の Orientation を回す角度にする（[ExifOrientation]。反転を含む値は回す角度だけ）。不正な値は null */
    internal fun orientationDegrees(s: String?): Int? = ExifOrientation.degrees(s?.trim()?.toIntOrNull())

    /**
     * ApertureValue（APEX。f = 2^(Av/2)）を絞りにする。FNumber がないときに使う（2026-12-09 に利用者が決めた）。
     * Leica M262 はレンズコードのないレンズでも、測光から推した値をここに入れる。0 以下・不正・ありえない値は null
     */
    internal fun apertureFromApex(s: String?): Double? =
        positive(s)?.let { Math.pow(2.0, it / 2) }?.takeIf { it in 0.5..128.0 }

    /** "28/10"、"2.8"、"1/500" を数にする。0 以下・不正は null */
    internal fun positive(s: String?): Double? {
        val t = s?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val v = if ('/' in t) {
            val (n, d) = t.split('/', limit = 2).map { it.trim().toDoubleOrNull() ?: return null }
            if (d == 0.0) return null
            n / d
        } else {
            t.toDoubleOrNull() ?: return null
        }
        return v.takeIf { it > 0 && it.isFinite() }
    }

    /** "2026:07:29 11:07:07"。"0000:00:00 00:00:00" や空白埋めは null */
    internal fun parseDateTime(s: String): LocalDateTime? = runCatching {
        LocalDateTime.parse(s.trim().take(19), dateFormat)
    }.getOrNull()?.takeIf { it.year > 1900 }

    /**
     * "+09:00" → 540。時差として使えない値（分が 60 以上、±18 時間の外）は null。
     * 時差だけを捨て、ほかの項目は読む（前は日時に直すところで例外になり、その写真の Exif がすべて読めなかった扱いになった。E-4）
     */
    internal fun parseOffset(s: String): Int? {
        val m = Regex("""^([+-])(\d{2}):?(\d{2})$""").find(s.trim()) ?: return null
        val (sign, h, mm) = m.destructured
        if (mm.toInt() >= 60) return null
        val minutes = h.toInt() * 60 + mm.toInt()
        if (minutes > MAX_OFFSET_MINUTES) return null
        return if (sign == "-") -minutes else minutes
    }

    /** 時差の上限（ZoneOffset が扱える ±18 時間） */
    private const val MAX_OFFSET_MINUTES = 18 * 60
}
