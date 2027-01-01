package io.github.lighttable.exif

import io.github.lighttable.exif.ExifParser.Tags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ExifParserTest {

    @Test
    fun 向きは回す角度にし_反転は回す角度だけ_不正な値は読まない() {
        assertEquals(0, ExifParser.orientationDegrees("1"))
        assertEquals(180, ExifParser.orientationDegrees("3"))
        assertEquals(90, ExifParser.orientationDegrees("6"))
        assertEquals(270, ExifParser.orientationDegrees("8"))
        // 反転を含む向きは、回す角度だけを使う（サムネイル・ビューアと同じ。棚卸し E-16）
        assertEquals(270, ExifParser.orientationDegrees("5"))
        assertNull(ExifParser.orientationDegrees(null))
        assertNull(ExifParser.orientationDegrees("x"))
    }

    private val tokyo = ZoneId.of("Asia/Tokyo")

    private fun parse(vararg tags: Pair<String, String>) = ExifParser.parse({ mapOf(*tags)[it] }, tokyo)

    /** 実機の Leica M (Typ 262) の JPEG（docs/spike-m1.md）と同じ値 */
    @Test
    fun レンズコードのない_M262_は絞りと焦点距離とレンズ名を出さない() {
        val e = parse(
            Tags.MAKE to "Leica Camera AG",
            Tags.MODEL to "LEICA M (Typ 262)",
            Tags.DATETIME_ORIGINAL to "2026:07:29 11:07:07",
            Tags.EXPOSURE_TIME to "0.08333333333333333",
            Tags.ISO to "200",
            Tags.FOCAL_LENGTH to "0/1",
            Tags.LENS_MODEL to "not selected",
        )
        assertEquals("LEICA M (Typ 262)", e.cameraKey)
        assertNull(e.fNumber)
        assertNull(e.focalLength)
        assertNull(e.lens)
        assertEquals(1.0 / 12, e.exposureTime!!, 1e-9)
        assertEquals(200, e.iso)
        assertEquals(LocalDateTime.of(2026, 7, 29, 11, 7, 7), e.takenLocal)
        // タイムゾーンがないので、端末のタイムゾーン（ここでは東京）とみなす
        assertNull(e.offsetMinutes)
        assertEquals(LocalDateTime.of(2026, 7, 29, 2, 7, 7).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli(), e.takenAt)
    }

    /**
     * M262 はレンズコードがなくても、測光から推した絞りを ApertureValue（APEX）に入れる。FNumber がなければそれを使う
     * （2026-12-09 に利用者が決めた。SPEC 11 章）
     */
    @Test
    fun FNumber_がなければ_ApertureValue_から絞りを出す() {
        val e = parse(Tags.FOCAL_LENGTH to "0/1", Tags.APERTURE_VALUE to "153/100")
        assertEquals(1.7, e.fNumber!!, 0.01)
        // FNumber があればそちらを使う
        assertEquals(2.8, parse(Tags.F_NUMBER to "28/10", Tags.APERTURE_VALUE to "153/100").fNumber!!, 1e-9)
        // FNumber が 0（TL2 にマニュアルレンズ）でも ApertureValue を使う
        assertEquals(1.7, parse(Tags.F_NUMBER to "0.0", Tags.APERTURE_VALUE to "153/100").fNumber!!, 0.01)
        // 0・負・不正は出さない
        assertNull(parse(Tags.APERTURE_VALUE to "0/100").fNumber)
        assertNull(parse(Tags.APERTURE_VALUE to "-1").fNumber)
        assertNull(parse(Tags.APERTURE_VALUE to "x").fNumber)
    }

    /**
     * TL2 にアダプターでマニュアルレンズ：カメラはレンズを知らず、LensSpecification には決まった値（35mm f/2.8）が入る
     * （T・TL2 ではコードのないレンズは 35mm と記録される。レンズを選ぶメニューもない）。焦点距離にも絞りにも使わない
     */
    @Test
    fun TL2_のマニュアルレンズは焦点距離も絞りも出さない() {
        val e = parse(Tags.F_NUMBER to "0.0", Tags.FOCAL_LENGTH to "0/10", "LensSpecification" to "35/1,35/1,28/10,28/10")
        assertNull(e.focalLength)
        assertNull(e.fNumber)
    }

    @Test
    fun 有理数と小数とタイムゾーンを読む() {
        val e = parse(
            Tags.MAKE to "FUJIFILM",
            Tags.MODEL to "X-Pro3",
            Tags.F_NUMBER to "28/10",
            Tags.EXPOSURE_TIME to "1/500",
            Tags.FOCAL_LENGTH to "23.0",
            Tags.LENS_MODEL to "XF23mmF2 R WR",
            Tags.DATETIME_ORIGINAL to "2026:10:26 07:12:00",
            Tags.OFFSET_TIME_ORIGINAL to "+09:00",
        )
        assertEquals(2.8, e.fNumber!!, 1e-9)
        assertEquals(0.002, e.exposureTime!!, 1e-9)
        assertEquals(23.0, e.focalLength!!, 1e-9)
        assertEquals("XF23mmF2 R WR", e.lens)
        assertEquals(540, e.offsetMinutes)
        assertEquals(LocalDateTime.of(2026, 10, 25, 22, 12, 0).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli(), e.takenAt)
    }

    /**
     * K-6：編集の書き出しの DateTime は保存した時刻なので、撮影日時にしない（前は、撮影日時のない写真を編集すると今日の写真になった）。
     * 編集の設定の保存した時刻と合うときだけ。名前では決めない（2026-12-03 より前の書き出しは、DateTime が元の撮影日時のまま）
     */
    @Test
    fun 編集を保存した時刻の_DateTime_は撮影日時に使わない() {
        val saved = mapOf("DateTime" to "2026:12:25 10:00:00", "OffsetTime" to "+09:00")
        val at = java.time.OffsetDateTime.parse("2026-12-25T10:00:03.500+09:00").toInstant().toEpochMilli()
        val e = ExifParser.parse(saved::get, savedAt = at)
        assertNull(e.takenAt)
        assertNull(e.takenLocal)
        assertNull(e.offsetMinutes)
        assertNotNull("作られた日時（表紙の順）には使う", e.madeAt)
        assertNotNull("編集の設定がなければ今までどおり", ExifParser.parse(saved::get).takenAt)
        val shot = saved + ("DateTimeOriginal" to "2026:11:01 10:00:00")
        assertEquals(LocalDateTime.of(2026, 11, 1, 10, 0), ExifParser.parse(shot::get, savedAt = at).takenLocal)
        val old = mapOf("DateTime" to "2026:08:15 09:30:00")
        assertEquals("前の書き出しは、DateTime が元の撮影日時", LocalDateTime.of(2026, 8, 15, 9, 30), ExifParser.parse(old::get, savedAt = at).takenLocal)
    }

    @Test
    fun 撮影日時がなければ_Digitized_と_DateTime_の順に使う() {
        assertEquals(
            LocalDateTime.of(2025, 12, 31, 23, 59, 0),
            parse(Tags.DATETIME to "2025:12:31 23:59:00").takenLocal,
        )
    }

    @Test
    fun 不正な値は無視する() {
        val e = parse(
            Tags.DATETIME_ORIGINAL to "0000:00:00 00:00:00",
            Tags.F_NUMBER to "0/0",
            Tags.ISO to "0",
            Tags.EXPOSURE_TIME to "abc",
            Tags.LENS_MODEL to "----",
            Tags.OFFSET_TIME_ORIGINAL to "   :  ",
        )
        assertNull(e.takenLocal)
        assertNull(e.takenAt)
        assertNull(e.fNumber)
        assertNull(e.iso)
        assertNull(e.exposureTime)
        assertNull(e.lens)
        assertNull(e.offsetMinutes)
        assertNull(e.cameraKey)
    }

    @Test
    fun ISO_が複数の値でも先頭を使う() {
        assertEquals(400, parse(Tags.ISO to "400,0").iso)
    }

    @Test
    fun 時差が_18_時間の外なら時差だけを捨ててほかは読む() {
        // 不正な時差（+25:00 など）で、その写真の Exif がすべて読めなかった扱いになっていた（E-4）
        val e = parse(
            Tags.MAKE to "Maker",
            Tags.MODEL to "Cam",
            Tags.DATETIME_ORIGINAL to "2026:07:29 11:07:07",
            Tags.OFFSET_TIME_ORIGINAL to "+25:00",
            Tags.DATETIME to "2026:07:30 08:00:00",
            Tags.OFFSET_TIME to "-19:00",
        )
        assertEquals("Cam", e.model)
        assertNull(e.offsetMinutes)
        assertEquals(java.time.LocalDateTime.of(2026, 7, 29, 11, 7, 7).atZone(tokyo).toInstant().toEpochMilli(), e.takenAt)
        assertEquals(java.time.LocalDateTime.of(2026, 7, 30, 8, 0).atZone(tokyo).toInstant().toEpochMilli(), e.madeAt)
        assertNull(ExifParser.parseOffset("+18:01"))
        assertNull(ExifParser.parseOffset("+09:60"))
        assertEquals(18 * 60, ExifParser.parseOffset("+18:00"))
        assertEquals(-18 * 60, ExifParser.parseOffset("-18:00"))
    }

    @Test
    fun 撮影日時の時差は_日時を取った欄と対になる時差だけを使う() {
        // DateTimeOriginal から取ったときに、書き出しの時差（OffsetTime）で計算していた（E-7）
        val export = parse(
            Tags.DATETIME_ORIGINAL to "2026:10:26 23:30:00",
            Tags.DATETIME to "2026:11:20 21:30:00",
            Tags.OFFSET_TIME to "+09:00",
        )
        assertNull(export.offsetMinutes)
        assertEquals(LocalDateTime.of(2026, 10, 26, 23, 30).atZone(tokyo).toInstant().toEpochMilli(), export.takenAt)
        // 書き出しの時差は、作られた日時には使う
        assertEquals(LocalDateTime.of(2026, 11, 20, 12, 30).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli(), export.madeAt)
        // DateTimeOriginal と OffsetTimeOriginal があれば、その時差
        val paris = parse(
            Tags.DATETIME_ORIGINAL to "2026:10:26 23:30:00",
            Tags.OFFSET_TIME_ORIGINAL to "+01:00",
            Tags.OFFSET_TIME to "+09:00",
        )
        assertEquals(60, paris.offsetMinutes)
        assertEquals(LocalDateTime.of(2026, 10, 26, 22, 30).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli(), paris.takenAt)
        // DateTime から取ったときだけ OffsetTime を使う
        val made = parse(Tags.DATETIME to "2026:10:26 23:30:00", Tags.OFFSET_TIME to "+01:00", Tags.OFFSET_TIME_ORIGINAL to "+09:00")
        assertEquals(60, made.offsetMinutes)
        assertEquals(LocalDateTime.of(2026, 10, 26, 22, 30).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli(), made.takenAt)
        // DateTimeDigitized から取ったときは OffsetTimeDigitized
        val digitized = parse(
            Tags.DATETIME_DIGITIZED to "2026:10:26 23:30:00",
            Tags.OFFSET_TIME_DIGITIZED to "+01:00",
            Tags.OFFSET_TIME to "+09:00",
        )
        assertEquals(60, digitized.offsetMinutes)
    }

    @Test
    fun 西側のタイムゾーン() {
        assertEquals(-300, ExifParser.parseOffset("-05:00"))
        assertEquals(330, ExifParser.parseOffset("+0530"))
    }

    @Test
    fun GPS_の度分秒を度にし_南と西は負にする() {
        val e = parse(
            Tags.GPS_LATITUDE to "35/1,40/1,4123/100",
            Tags.GPS_LATITUDE_REF to "N",
            Tags.GPS_LONGITUDE to "139/1,45/1,3600/100",
            Tags.GPS_LONGITUDE_REF to "E",
        )
        assertEquals(35 + 40 / 60.0 + 41.23 / 3600, e.latitude!!, 1e-9)
        assertEquals(139 + 45 / 60.0 + 36.0 / 3600, e.longitude!!, 1e-9)
        val sw = ExifParser.position("33/1,52/1,0/1", "S", "151/1,12/1,0/1", "W")!!
        assertEquals(-(33 + 52 / 60.0), sw.first, 1e-9)
        assertEquals(-(151 + 12 / 60.0), sw.second, 1e-9)
    }

    @Test
    fun 伏せた位置_向きのない値_範囲の外は位置なし() {
        // 権限なしで開いたほかのアプリのファイルは、位置が 0 で埋まる
        assertNull(ExifParser.position("0/1,0/1,0/1", "N", "0/1,0/1,0/1", "E"))
        assertNull(ExifParser.position("35/1,0/1,0/1", null, "139/1,0/1,0/1", "E"))
        assertNull(ExifParser.position("95/1,0/1,0/1", "N", "139/1,0/1,0/1", "E"))
        assertNull(ExifParser.position("35/1,0/1,0/1", "N", "181/1,0/1,0/1", "E"))
        assertNull(ExifParser.position("35/0,0/1,0/1", "N", "139/1,0/1,0/1", "E"))
        assertNull(ExifParser.position("x", "N", "139/1,0/1,0/1", "E"))
        // 片方だけ 0 は、本当にその場所（赤道上・本初子午線上）
        assertEquals(0.0, ExifParser.position("0/1,0/1,0/1", "N", "30/1,0/1,0/1", "E")!!.first, 0.0)
        val none = parse(Tags.MAKE to "X")
        assertNull(none.latitude)
        assertNull(none.longitude)
    }

    @Test
    fun ImageUniqueID_は前後の空白を除き_空やすべて_0_は読まない() {
        assertEquals("4f1e2c3a9b8d7e6f5a4b3c2d1e0f9a8b", parse(Tags.IMAGE_UNIQUE_ID to " 4f1e2c3a9b8d7e6f5a4b3c2d1e0f9a8b \u0000").imageUniqueId)
        assertNull(parse(Tags.IMAGE_UNIQUE_ID to "00000000000000000000000000000000").imageUniqueId)
        assertNull(parse(Tags.IMAGE_UNIQUE_ID to "   ").imageUniqueId)
        assertNull(parse(Tags.MAKE to "X").imageUniqueId)
    }

    @Test
    fun XMP_から現像の元のファイル名を取り出す_属性の形() {
        // スマホ版 Lightroom の書き出し（実機）と同じ形
        val xmp = """<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">""" +
            """<rdf:Description rdf:about="" xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/" crs:Version="17.0" """ +
            """crs:RawFileName="L1005562.DNG" crs:Exposure2012="+0.30"/></rdf:RDF></x:xmpmeta>"""
        assertEquals("L1005562.DNG", ExifParser.rawFileName(xmp))
        assertEquals("L1003240.jpg", ExifParser.rawFileName("""<rdf:Description crs:RawFileName = 'L1003240.jpg'/>"""))
        // 文字参照は戻す
        assertEquals("A&B.DNG", ExifParser.rawFileName("""<rdf:Description crs:RawFileName="A&amp;B.DNG"/>"""))
    }

    @Test
    fun XMP_から現像の元のファイル名を取り出す_要素の形() {
        val xmp = """<rdf:Description rdf:about="" xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/">""" +
            "\n  <crs:Version>17.0</crs:Version>\n  <crs:RawFileName>L1005562.DNG</crs:RawFileName>\n</rdf:Description>"
        assertEquals("L1005562.DNG", ExifParser.rawFileName(xmp))
    }

    @Test
    fun XMP_に現像の元のファイル名がなければ_null() {
        assertNull(ExifParser.rawFileName(null))
        assertNull(ExifParser.rawFileName(""))
        assertNull(ExifParser.rawFileName("""<rdf:Description xmlns:xmp="http://ns.adobe.com/xap/1.0/" xmp:CreatorTool="Camera"/>"""))
        // 空の値、ほかの名前空間の似た名前
        assertNull(ExifParser.rawFileName("""<rdf:Description crs:RawFileName=""/>"""))
        assertNull(ExifParser.rawFileName("""<rdf:Description xcrs:RawFileName="L1.DNG"/>"""))
        // 解析に渡すと sourceName になる
        assertEquals("L1.DNG", ExifParser.parse({ null }, tokyo, xmp = """crs:RawFileName="L1.DNG"""").sourceName)
        assertNull(parse().sourceName)
    }

    @Test
    fun 作られた日時は_DateTime_と_OffsetTime_から読み_なければ端末のタイムゾーンとみなす() {
        // 現像の書き出し：DateTime は書き出した日時、DateTimeOriginal は撮った日時
        val e = parse(Tags.DATETIME_ORIGINAL to "2026:07:29 11:07:07", Tags.DATETIME to "2026:11:20 21:30:00")
        assertEquals(LocalDateTime.of(2026, 11, 20, 12, 30, 0).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli(), e.madeAt)
        assertEquals(LocalDateTime.of(2026, 7, 29, 2, 7, 7).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli(), e.takenAt)
        val offset = parse(Tags.DATETIME to "2026:11:20 21:30:00", Tags.OFFSET_TIME to "+01:00", Tags.OFFSET_TIME_ORIGINAL to "+09:00")
        assertEquals(LocalDateTime.of(2026, 11, 20, 20, 30, 0).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli(), offset.madeAt)
        // DateTime のない写真（M262 の DNG）
        assertNull(parse(Tags.DATETIME_ORIGINAL to "2026:07:29 11:07:07").madeAt)
        assertNull(parse(Tags.DATETIME to "0000:00:00 00:00:00").madeAt)
    }
}
