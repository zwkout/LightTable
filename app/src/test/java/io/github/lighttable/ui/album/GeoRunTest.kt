package io.github.lighttable.ui.album

import io.github.lighttable.ui.components.GeoSheetState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 位置を書く前面の仕事の様子と、シートの出し方（E-1） */
class GeoRunTest {

    private val working = GeoSheetState.Working(0, 5)

    @Test
    fun 書いているあいだは進み具合を出す() {
        assertEquals(GeoSheetState.Working(3, 5), geoSheetAfter(working, GeoRunState.Running(3, 5)))
        assertEquals(working, geoSheetAfter(working, GeoRunState.Waiting))
    }

    @Test
    fun 書き終えたら完了() {
        assertEquals(GeoSheetState.Done, geoSheetAfter(working, GeoRunState.Finished(5)))
    }

    @Test
    fun 止まったら_ファイルを選ぶところへ戻す() {
        assertEquals(GeoSheetState.Choose(), geoSheetAfter(working, GeoRunState.Stopped))
    }

    @Test
    fun シートを閉じたあと_書き終えたあとは変えない() {
        assertNull(geoSheetAfter(null, GeoRunState.Running(3, 5)))
        assertNull(geoSheetAfter(null, GeoRunState.Finished(5)))
        assertEquals(GeoSheetState.Done, geoSheetAfter(GeoSheetState.Done, GeoRunState.Stopped))
    }
}
