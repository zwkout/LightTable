package io.github.lighttable.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Test

/** C-14：編集の画面に直に書いていた値をトークンにした。見た目は前と同じ */
class EditTokensTest {

    @Test
    fun 切り抜き枠の線は白() {
        assertEquals(Color.White, lightLtColors().cropFrame)
    }

    @Test
    fun 角度の数値は等幅の_13() {
        val t = LtTypography()
        assertEquals(13.sp, t.angleValue.fontSize)
        assertEquals(t.meta.fontFamily, t.angleValue.fontFamily)
        assertEquals(t.meta.fontWeight, t.angleValue.fontWeight)
        assertEquals(t.meta.lineHeight, t.angleValue.lineHeight)
    }
}
