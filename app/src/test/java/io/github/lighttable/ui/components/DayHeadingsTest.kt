package io.github.lighttable.ui.components

import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** 日付の見出し（SPEC 4.3）：年は最初の日と、年が変わった日だけ */
class DayHeadingsTest {
    private fun headings(vararg dates: LocalDate?) = dayHeadings(dates.toList(), "yyyy.MM.dd E", "MM.dd", "E", Locale.JAPAN)

    @Test
    fun 月日と曜日に分け_読み上げと早送りには全部を使う() {
        val d = LocalDate.of(2026, 11, 23)
        assertEquals(DayHeading("2026.11.23 月", "11.23", "月", "2026"), headings(d).getValue(d))
    }

    @Test
    fun 年は_最初と年が変わった日だけに出す() {
        val dates = arrayOf(LocalDate.of(2027, 1, 2), LocalDate.of(2027, 1, 1), LocalDate.of(2026, 12, 31), LocalDate.of(2026, 12, 30), LocalDate.of(2024, 5, 1))
        val h = headings(*dates)
        assertEquals(listOf("2027", null, "2026", null, "2024"), dates.map { h.getValue(it).year })
    }

    @Test
    fun 撮影日の分からないまとまりは_見出しを作らない() {
        val d = LocalDate.of(2026, 11, 23)
        assertEquals(setOf(d), headings(d, null).keys)
    }
}
