package io.github.lighttable.geo

import io.github.lighttable.geo.LocationMatcher.Method
import io.github.lighttable.geo.LocationPoint.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocationMatcherTest {

    private val min = 60_000L
    private val t0 = 1_790_000_000_000L

    private fun p(minute: Int, lat: Double, lon: Double, accuracy: Int? = null) = LocationPoint(t0 + minute * min, lat, lon, accuracy, Source.Path)

    private fun matcher(points: List<LocationPoint>, visits: List<Visit> = emptyList()) = LocationMatcher(LocationLog(points, visits))

    @Test
    fun 前後の点の間は時刻で補間する() {
        val m = matcher(listOf(p(0, 35.0, 135.0), p(8, 35.8, 135.4))).locate(t0 + 2 * min)!!
        assertEquals(Method.Interpolated, m.method)
        assertEquals(35.2, m.lat, 1e-9)
        assertEquals(135.1, m.lon, 1e-9)
        assertEquals(2 * min, m.gapMs)
    }

    @Test
    fun 片方が離れすぎていれば近いほうの点() {
        val m = matcher(listOf(p(0, 35.0, 135.0), p(60, 36.0, 136.0))).locate(t0 + 3 * min)!!
        assertEquals(Method.Nearest, m.method)
        assertEquals(35.0, m.lat, 1e-9)
    }

    @Test
    fun どの点からも離れていれば付けない() {
        assertNull(matcher(listOf(p(0, 35.0, 135.0), p(60, 36.0, 136.0))).locate(t0 + 30 * min))
        assertNull(matcher(emptyList()).locate(t0))
    }

    @Test
    fun 滞在の間はその場所() {
        val visit = Visit(t0, t0 + 120 * min, 34.0, 134.0)
        val m = matcher(listOf(p(59, 35.0, 135.0)), listOf(visit)).locate(t0 + 60 * min)!!
        assertEquals(Method.Visit, m.method)
        assertEquals(34.0, m.lat, 1e-9)
    }

    @Test
    fun 重なる滞在は短いほう() {
        val wide = Visit(t0, t0 + 600 * min, 34.0, 134.0)
        val narrow = Visit(t0 + 50 * min, t0 + 70 * min, 34.5, 134.5)
        assertEquals(34.5, matcher(emptyList(), listOf(wide, narrow)).locate(t0 + 60 * min)!!.lat, 1e-9)
    }

    @Test
    fun 精度の粗い点は使わない() {
        val m = matcher(listOf(p(0, 35.0, 135.0, accuracy = 1500), p(4, 35.5, 135.5, accuracy = 20))).locate(t0 + min)!!
        assertEquals(Method.Nearest, m.method)
        assertEquals(35.5, m.lat, 1e-9)
    }
    @Test
    fun 経度_180_度をまたぐ点の間は回り込んで補間する() {
        // 日付変更線を越える（フィジーなど）。前は直線で補間して経度 0 の近くになっていた（E-11）
        val east = matcher(listOf(p(0, -17.0, 179.0), p(8, -17.0, -179.0)))
        assertEquals(179.5, east.locate(t0 + 2 * min)!!.lon, 1e-9)
        assertEquals(-179.5, east.locate(t0 + 6 * min)!!.lon, 1e-9)
        assertEquals(180.0, Math.abs(east.locate(t0 + 4 * min)!!.lon), 1e-9)
        val west = matcher(listOf(p(0, 52.0, -179.0), p(8, 52.0, 179.0)))
        assertEquals(-179.5, west.locate(t0 + 2 * min)!!.lon, 1e-9)
        assertEquals(179.5, west.locate(t0 + 6 * min)!!.lon, 1e-9)
    }
}
