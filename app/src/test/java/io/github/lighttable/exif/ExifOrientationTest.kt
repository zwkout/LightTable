package io.github.lighttable.exif

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Exif の向き（Orientation）を回す角度にする。索引とサムネイル・ビューアで同じ値にする（棚卸し E-16） */
class ExifOrientationTest {

    @Test
    fun 回す角度にする() {
        // 1〜8 の順。反転を含む 2・4・5・7 は、回す角度だけを使う（androidx の ExifInterface.rotationDegrees と同じ）
        assertEquals(listOf(0, 0, 180, 180, 270, 90, 90, 270), (1..8).map { ExifOrientation.degrees(it) })
    }

    @Test
    fun ない値と不正な値は_null() {
        assertNull(ExifOrientation.degrees(null))
        assertNull(ExifOrientation.degrees(0))
        assertNull(ExifOrientation.degrees(9))
    }
}
