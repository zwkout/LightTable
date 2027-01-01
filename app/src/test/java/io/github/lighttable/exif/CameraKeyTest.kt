package io.github.lighttable.exif

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraKeyTest {

    @Test
    fun 機種名がメーカー名で始まるならそのまま() {
        assertEquals("LEICA M (Typ 262)", CameraKey.of("Leica Camera AG", "LEICA M (Typ 262)"))
        assertEquals("NIKON Z 6_2", CameraKey.of("NIKON CORPORATION", "NIKON Z 6_2"))
        assertEquals("Canon EOS R5", CameraKey.of("Canon", "Canon EOS R5"))
    }

    @Test
    fun 機種名だけならメーカー名を前に付ける() {
        assertEquals("FUJIFILM X-Pro3", CameraKey.of("FUJIFILM", "X-Pro3"))
        assertEquals("SONY ILCE-7M4", CameraKey.of("SONY", "ILCE-7M4"))
        assertEquals("Google Pixel 8", CameraKey.of("Google", "Pixel 8"))
        assertEquals("OLYMPUS E-M5MarkII", CameraKey.of("OLYMPUS IMAGING CORP.", "E-M5MarkII"))
        assertEquals("RICOH GR III", CameraKey.of("RICOH IMAGING COMPANY, LTD.", "GR III"))
        assertEquals("PENTAX K-3 Mark III", CameraKey.of("PENTAX", "PENTAX K-3 Mark III"))
    }

    @Test
    fun 空白と終端の文字を整える() {
        assertEquals("FUJIFILM X-T5", CameraKey.of("FUJIFILM  \u0000", "  X-T5 \u0000"))
    }

    @Test
    fun 片方しかなければある方を使う() {
        assertEquals("X100V", CameraKey.of(null, "X100V"))
        assertEquals("Leica", CameraKey.of("Leica Camera AG", null))
    }

    @Test
    fun どちらもなければ不明() {
        assertNull(CameraKey.of(null, null))
        assertNull(CameraKey.of("", "   "))
        assertNull(CameraKey.of("Unknown", null))
    }
}
