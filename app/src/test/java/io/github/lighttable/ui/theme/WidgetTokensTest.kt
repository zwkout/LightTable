package io.github.lighttable.ui.theme

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/** D-12：ウィジェットの設定の画面に直に書いていた寸法をトークンにした。見た目は前と同じ */
class WidgetTokensTest {
    private val d = LtDimens()

    @Test
    fun 線と小さいアイコン() {
        assertEquals(1.dp, d.hairline)
        assertEquals(18.dp, d.iconSmall)
    }

    @Test
    fun ウィジェットの見本() {
        assertEquals(236.dp, d.widgetPreviewHeight)
        assertEquals(182.dp, d.widgetPreviewTile)
        assertEquals(32.dp, d.widgetEditBadge)
        assertEquals(4.dp, d.widgetEditBadgeInset)
        assertEquals(16.dp, d.widgetEditBadgeIcon)
    }
}
