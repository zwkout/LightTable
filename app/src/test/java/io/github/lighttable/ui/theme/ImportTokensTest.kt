package io.github.lighttable.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Test

/** F-15：取り込みの画面に直に書いていた値をトークンにした。見た目は前と同じ */
class ImportTokensTest {

    @Test
    fun 進捗の数字は_前と同じ等幅の_28() {
        val t = LtTypography()
        // 前は meta に 28sp を重ねていた
        assertEquals(t.meta.merge(TextStyle(fontSize = 28.sp)), t.progressCount)
    }
}
