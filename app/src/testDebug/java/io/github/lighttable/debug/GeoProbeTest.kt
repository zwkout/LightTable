package io.github.lighttable.debug

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** デバッグの位置の書き込みは、試すためのコピーにだけ書く（棚卸し J-13） */
class GeoProbeTest {

    @Test
    fun 試すためのフォルダにだけ書く() {
        assertTrue(GeoProbe.writable(GeoProbe.TEST_PATH))
        assertFalse(GeoProbe.writable("DCIM/M262/"))
        assertFalse(GeoProbe.writable("Pictures/LtGeoTest/../M262/"))
    }
}
