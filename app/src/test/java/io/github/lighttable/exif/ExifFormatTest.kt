package io.github.lighttable.exif

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExifFormatTest {

    // 1 項目ずつの書き方（本体は parts でまとめて使う）
    private fun fNumber(v: Double?) = ExifFormat.parts(null, v, null, null).singleOrNull()?.toString()
    private fun exposure(v: Double?) = ExifFormat.parts(null, null, v, null).singleOrNull()?.toString()
    private fun iso(v: Int?) = ExifFormat.parts(null, null, null, v).singleOrNull()?.toString()
    private fun focal(v: Double?) = ExifFormat.parts(v, null, null, null).singleOrNull()?.toString()

    @Test
    fun 絞り() {
        assertEquals("f/2.8", fNumber(2.8))
        assertEquals("f/2", fNumber(2.0))
        assertEquals("f/1.4", fNumber(1.4))
        assertNull(fNumber(null))
        // 1 未満は小数 2 桁（f/0.95 のレンズが「f/1」になっていた。E-5）。1 以上は小数 1 桁のまま
        assertEquals("f/0.95", fNumber(0.95))
        assertEquals("f/0.7", fNumber(0.7))
        assertEquals("f/1", fNumber(1.0))
        assertEquals("f/1.2", fNumber(1.19))
        assertEquals("ƒ0.95", ExifFormat.camera(ExifFormat.parts(null, 0.95, null, null).single()))
    }

    @Test
    fun シャッター速度() {
        assertEquals("1/500", exposure(0.002))
        assertEquals("1/12", exposure(1.0 / 12))
        assertEquals("1/4000", exposure(1.0 / 4000))
        assertEquals("1/3", exposure(1.0 / 3))
        assertEquals("1/2.5", exposure(0.4))
        assertEquals("2s", exposure(2.0))
        assertEquals("1.5s", exposure(1.5))
        assertEquals("1/15", exposure(0.066584158)) // スマートフォンの半端な値
        assertNull(exposure(0.0))
    }

    @Test
    fun ISO_と焦点距離() {
        assertEquals("ISO200", iso(200))
        assertEquals("50mm", focal(50.0))
        assertEquals("12mm", focal(12.19))
        assertEquals("5.6mm", focal(5.56))
        assertNull(iso(0))
    }

    @Test
    fun 数字と単位を分ける() {
        assertEquals(
            listOf("35mm", "f/2", "1/500", "ISO200"),
            ExifFormat.parts(35.0, 2.0, 0.002, 200).map { it.toString() },
        )
        assertEquals(listOf("2s"), ExifFormat.parts(null, null, 2.0, null).map { it.toString() })
        assertEquals(emptyList<ExifFormat.Part>(), ExifFormat.parts(null, null, null, null))
    }

    @Test
    fun 欠けた項目は場所だけ残す() {
        fun texts(focal: Double?, fNumber: Double?, exposure: Double?, iso: Int?) = ExifFormat.slots(focal, fNumber, exposure, iso).map { it.text }
        assertEquals(listOf("35mm", "f/2", "1/500", "ISO200"), texts(35.0, 2.0, 0.002, 200))
        assertEquals(listOf("--mm", "f/--", "1/500", "ISO200"), texts(null, 0.0, 0.002, 200))
        assertEquals(listOf("35mm", "f/2", "1/--", "ISO--"), texts(35.0, 2.0, null, 0))
        // レンズコードのない M262：焦点距離と絞りがない
        assertEquals(listOf("--mm", "f/--", "1/12", "ISO200"), texts(null, null, 1.0 / 12, 200))
        assertEquals(listOf("--mm", "f/--", "1/--", "ISO--"), ExifFormat.blankSlots.map { it.text })
        assertEquals(listOf(true, false, true, true), ExifFormat.slots(35.0, null, 0.002, 200).map { it.known })
        // 4 つともない写真（スクリーンショットや動画など）では、マスごと出さない
        assertEquals(emptyList<ExifFormat.Slot>(), ExifFormat.slots(null, null, null, null))
    }

    @Test
    fun ギャラリーのカメラの表記() {
        assertEquals(
            listOf("35mm", "ƒ2", "1/500s", "ISO 200"),
            ExifFormat.parts(35.0, 2.0, 0.002, 200).map(ExifFormat::camera),
        )
        assertEquals(listOf("ƒ2.8", "2s", "5.6mm"), listOf(ExifFormat.parts(null, 2.8, 2.0, null), ExifFormat.parts(5.56, null, null, null)).flatten().map(ExifFormat::camera))
    }
}
