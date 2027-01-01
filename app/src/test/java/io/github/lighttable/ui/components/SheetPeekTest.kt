package io.github.lighttable.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 半分まで開いたシートで、下の端に来る行が途中で見切れる高さ（2027-01-01 に利用者が決めた） */
class SheetPeekTest {

    private val row = 56
    private val least = 48
    private val cut = 10

    private fun peekRowHeight(available: Int, natural: Int, rows: Int, least: Int) = peekRowHeight(available, natural, rows, least, cut)

    @Test
    fun 収まるなら行の高さは変えない() {
        assertEquals(row, peekRowHeight(available = 334, natural = row, rows = 5, least = least))
        assertEquals("ちょうど収まる", row, peekRowHeight(available = row * 6, natural = row, rows = 6, least = least))
    }

    @Test
    fun 続くときは_どの高さの画面でも_端の行の真ん中の少し下で切れる() {
        listOf(least, row).forEach { min ->
            (150..500).forEach { available ->
                val h = peekRowHeight(available, row, rows = 20, least = min)
                assertTrue("$available：詰めすぎない（$h）", h >= min)
                assertTrue("$available：広げすぎない（$h）", h <= row * 1.5f)
                assertEquals("$available", h / 2f + cut, (available % h).toFloat(), 6f)
            }
        }
    }

    @Test
    fun 詰められるなら_広げずに詰めて_見える行を増やす() {
        // 縦長のスマホ（一覧が見える高さ 343）：5 行半を 6 行半にする
        assertEquals(51, peekRowHeight(available = 343, natural = row, rows = 12, least = least))
        assertEquals("詰められない行は広げる", 61, peekRowHeight(available = 343, natural = row, rows = 12, least = row))
    }

    @Test
    fun 一行も収まらないほど低ければ_そろえない() {
        assertEquals(row, peekRowHeight(available = 50, natural = row, rows = 5, least = least))
        assertEquals(row, peekRowHeight(available = -10, natural = row, rows = 5, least = least))
    }

    @Test
    fun 詰めると最後の行まで見えてしまうときは_詰めない() {
        // 5 行（280）が 270 に少しだけ入りきらない。詰めると 5 行半で見切れる行がなくなる
        assertEquals(58, peekRowHeight(available = 270, natural = row, rows = 5, least = least))
    }
}
