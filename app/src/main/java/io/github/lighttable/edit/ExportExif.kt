package io.github.lighttable.edit

import androidx.exifinterface.media.ExifInterface
import io.github.lighttable.exif.ExifParser
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 編集の書き出しに書く Exif（SPEC 4.3.3）。Android に依存しない（単体テストできる）。
 * 撮影の情報と位置は元から写す。DateTime（ファイルを作った日時）は保存した時刻にする（C-5。2026-12-03 に利用者が決めた）。
 * ショットの表紙は作られた日時（DateTime）のいちばん新しい写真なので（SPEC 3.4）、別のフォルダに現像の書き出しがあっても、
 * 編集の書き出しが表紙になる。撮影日時（DateTimeOriginal・DateTimeDigitized）と撮影の時差は元のまま。
 * 撮影日時を DateTime にしか持たない写真では、元の DateTime を DateTimeOriginal に移して撮影日時を保つ（K-6）
 */
object ExportExif {
    /** 元から写す Exif の項目。撮影の情報と位置。向き・画素数・サムネイル・メーカー独自の項目は写さない */
    val COPY_TAGS = listOf(
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_SOFTWARE, ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
        ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_USER_COMMENT, ExifInterface.TAG_IMAGE_UNIQUE_ID,
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
        ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_APERTURE_VALUE, ExifInterface.TAG_SHUTTER_SPEED_VALUE,
        ExifInterface.TAG_MAX_APERTURE_VALUE, ExifInterface.TAG_EXPOSURE_PROGRAM, ExifInterface.TAG_EXPOSURE_MODE, ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_SENSITIVITY_TYPE, ExifInterface.TAG_METERING_MODE, ExifInterface.TAG_FLASH,
        ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
        ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL, ExifInterface.TAG_LENS_SPECIFICATION, ExifInterface.TAG_LENS_SERIAL_NUMBER,
        ExifInterface.TAG_BODY_SERIAL_NUMBER, ExifInterface.TAG_CAMERA_OWNER_NAME, ExifInterface.TAG_COLOR_SPACE,
        ExifInterface.TAG_GPS_VERSION_ID, ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_DATESTAMP, ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF, ExifInterface.TAG_GPS_MAP_DATUM,
        ExifInterface.TAG_GPS_PROCESSING_METHOD,
    )

    /** DateTime と対になる欄 → DateTimeOriginal と対になる欄 */
    private val DATETIME_TO_ORIGINAL = listOf(
        ExifInterface.TAG_DATETIME to ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_SUBSEC_TIME to ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
        ExifInterface.TAG_OFFSET_TIME to ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
    )

    private val dateTime = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")
    private val offset = DateTimeFormatter.ofPattern("xxx")

    /**
     * 書き出しに書く項目と値。get は元の写真の Exif（読めなければ何も返さない）、savedAt は保存した時刻（UTC のミリ秒）、
     * zone は保存した時刻を書くタイムゾーン、sourceSavedAt は元もアプリの編集の書き出しなら、それを保存した時刻
     * （その DateTime は撮影日時ではないので移さない。ExifParser.isSavedTime）
     */
    fun tags(get: (String) -> String?, savedAt: Long, zone: ZoneId, sourceSavedAt: Long? = null): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        // OffsetTime は保存した時刻の時差に替える。撮影日時（DateTimeOriginal）の時差は OffsetTimeOriginal だけから読むので（E-7）、
        // 撮影日時はずれない。元に OffsetTimeOriginal がなければ、書き出しにも足さない（元と同じく時差なしで読む）
        for (tag in COPY_TAGS) get(tag)?.let { out[tag] = it }
        fun hasDate(tag: String) = get(tag)?.let { ExifParser.parseDateTime(it) } != null
        val onlyDateTime = !hasDate(ExifInterface.TAG_DATETIME_ORIGINAL) && !hasDate(ExifInterface.TAG_DATETIME_DIGITIZED) && hasDate(ExifInterface.TAG_DATETIME)
        if (onlyDateTime && !ExifParser.isSavedTime(get, zone, sourceSavedAt)) {
            // 対になる欄（秒未満・時差）もいっしょに移す
            for ((from, to) in DATETIME_TO_ORIGINAL) get(from)?.let { out[to] = it } ?: out.remove(to)
        }
        val saved = Instant.ofEpochMilli(savedAt).atZone(zone)
        out[ExifInterface.TAG_DATETIME] = dateTime.format(saved)
        out[ExifInterface.TAG_SUBSEC_TIME] = "%03d".format(saved.nano / 1_000_000)
        out[ExifInterface.TAG_OFFSET_TIME] = offset.format(saved)
        return out
    }
}
