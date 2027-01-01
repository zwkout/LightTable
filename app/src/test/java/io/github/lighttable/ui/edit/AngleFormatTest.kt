package io.github.lighttable.ui.edit

import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** 角度の表示（`+2.5°`、`−2.5°`、`0.0°`） */
class AngleFormatTest {

    private val saved = Locale.getDefault()

    @After
    fun restore() = Locale.setDefault(saved)

    @Test
    fun 符号と小数1桁() {
        assertEquals("+2.5°", formatAngle(2.5f))
        assertEquals("−0.1°", formatAngle(-0.1f))
        assertEquals("0.0°", formatAngle(0f))
    }

    /** C-12：小数点にカンマを使う言語の端末でも、点で書く */
    @Test
    fun 端末の言語によらず小数点は点() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals("+2.5°", formatAngle(2.5f))
    }
}
