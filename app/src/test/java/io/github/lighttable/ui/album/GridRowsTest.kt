package io.github.lighttable.ui.album

import org.junit.Assert.assertEquals
import org.junit.Test

/** 列数を変えるときの、行の先頭の数え方（見出し 1 つ＋写真のセクションが並ぶグリッド） */
class GridRowsTest {

    // セクションは 5 枚・10 枚・40 枚。番号は 0 が見出し、1〜5 が写真、6 が見出し、7〜16 が写真、17 が見出し、18〜57 が写真
    private val rows = GridRows(intArrayOf(5, 10, 40))

    @Test
    fun 写真の行の先頭() {
        // 3 列：1 つめのセクションは 1〜3、4〜5 の行
        assertEquals(1, rows.rowStart(3, 2))
        assertEquals(4, rows.rowStart(3, 5))
        // 2 つめのセクションは見出しの次から数え直す
        assertEquals(7, rows.rowStart(3, 9))
        assertEquals(10, rows.rowStart(3, 10))
        assertEquals(16, rows.rowStart(3, 16))
    }

    @Test
    fun 列数で行の先頭が変わる() {
        // 3 つめのセクションの 12 枚目（番号 29）
        assertEquals(28, rows.rowStart(2, 29))
        assertEquals(27, rows.rowStart(3, 29))
        assertEquals(26, rows.rowStart(4, 29))
        assertEquals(28, rows.rowStart(5, 29))
        assertEquals(24, rows.rowStart(6, 29))
    }

    @Test
    fun 見出しはそのまま() {
        assertEquals(0, rows.rowStart(4, 0))
        assertEquals(6, rows.rowStart(4, 6))
        assertEquals(17, rows.rowStart(4, 17))
    }
}
