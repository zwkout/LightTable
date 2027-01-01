package io.github.lighttable.importer.sd

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** SD の走査で、取り込みの一覧に出すファイルの決め方 */
class SdScannerTest {

    @Test
    fun 中身のある写真と動画は出す() {
        assertTrue(SdScanner.isImportable("L1004120.JPG", "image/jpeg", 8_000_000))
        assertTrue(SdScanner.isImportable("L1004120.DNG", null, 30_000_000))
        assertTrue(SdScanner.isImportable("C0001.MP4", "video/mp4", 1))
    }

    @Test
    fun _0_バイトのファイルは出さない() {
        assertFalse(SdScanner.isImportable("L1004121.JPG", "image/jpeg", 0))
        assertFalse(SdScanner.isImportable("L1004121.DNG", null, 0))
    }

    @Test
    fun 大きさが分からないときは出す() {
        assertTrue(SdScanner.isImportable("L1004122.JPG", "image/jpeg", null))
    }

    @Test
    fun 写真でも動画でもないファイルは出さない() {
        assertFalse(SdScanner.isImportable("README.TXT", "text/plain", 100))
    }
}
