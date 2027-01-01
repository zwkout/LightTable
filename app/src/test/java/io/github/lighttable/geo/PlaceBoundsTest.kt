package io.github.lighttable.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceBoundsTest {

    @Test
    fun 文字列にして読み戻すと同じ範囲になり_境目の写真も入る() {
        val b = PlaceBounds.around(listOf(35.681236 to 139.767125, 35.6586 to 139.745433, 1.0E-5 to 139.7))!!
        val back = PlaceBounds.decode(b.encode())
        assertEquals(b, back)
        assertTrue(back!!.contains(35.681236, 139.767125))
        assertTrue(back.contains(1.0E-5, 139.7))
        assertFalse(back.contains(35.69, 139.75))
    }

    @Test
    fun 読めない文字列と南北の逆は読まない() {
        assertNull(PlaceBounds.decode("1,2,3"))
        assertNull(PlaceBounds.decode("a,b,c,d"))
        assertNull(PlaceBounds.decode("10,0,5,1"))
        assertNull(PlaceBounds.around(emptyList()))
        assertFalse(PlaceBounds.NOWHERE.contains(0.0, 0.0))
    }

    @Test
    fun 一点の範囲はその点だけ() {
        val b = PlaceBounds.around(listOf(35.0 to 139.0))!!
        assertTrue(b.contains(35.0, 139.0))
        assertFalse(b.contains(35.0000001, 139.0))
    }

    @Test
    fun 除く写真も文字列にして読み戻せる() {
        val b = PlaceBounds.around(listOf(35.681236 to 139.767125, 35.6586 to 139.745433))!!
        assertEquals(b.encode(), PlaceRange(b).encode())
        assertEquals(PlaceRange(b), PlaceRange.decode(PlaceRange(b).encode()))
        assertEquals(PlaceRange(b, setOf(12, 3)), PlaceRange.decode(PlaceRange(b, setOf(12, 3)).encode()))
        assertNull(PlaceRange.decode(b.encode() + ";x"))
        assertNull(PlaceRange.decode("1,2,3;4"))
    }
}
