package io.github.lighttable.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 読めないファイルと、写真の時期の記録がないファイルを分ける（棚卸し K-7） */
class TimelineLoaderTest {

    private fun ok(vararg points: LocationPoint) = TimelineReader.Result.Ok(LocationLog(points.toList(), emptyList()))

    @Test
    fun 記録があれば照合できる() {
        assertTrue(TimelineLoader.resultOf(ok(LocationPoint(1, 35.0, 139.0, source = LocationPoint.Source.Path))) is TimelineLoader.Result.Ready)
    }

    @Test
    fun タイムラインは読めたが記録がなければ_時期が合わない() {
        assertEquals(TimelineLoader.Result.OutOfPeriod, TimelineLoader.resultOf(ok()))
    }

    @Test
    fun タイムラインでないか読めなければ_読めない() {
        assertEquals(TimelineLoader.Result.Unreadable, TimelineLoader.resultOf(TimelineReader.Result.Unsupported("")))
        assertEquals(TimelineLoader.Result.Unreadable, TimelineLoader.resultOf(null))
    }
}
