package io.github.lighttable.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import io.github.lighttable.LightTableApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** ウィジェットの知らせの受け口（D-6）：独自の知らせ（次の写真・置けた）は、外に開かない受け口だけが受ける */
@RunWith(RobolectricTestRunner::class)
@Config(application = WidgetTestApp::class, sdk = [36])
class WidgetReceiverTest {
    private val app get() = RuntimeEnvironment.getApplication() as LightTableApp

    private fun exported(cls: Class<*>) = app.packageManager.getReceiverInfo(ComponentName(app, cls), 0).exported

    @Test
    fun 次の写真の知らせは外に開かない受け口へ送る() {
        val intent = shadowOf(SlideshowWidget.nextIntent(app, 5)).savedIntent
        assertEquals(WidgetActionReceiver::class.java.name, intent.component?.className)
        assertFalse("独自の知らせの受け口は外に開かない", exported(WidgetActionReceiver::class.java))
        assertTrue("ホーム画面からの知らせを受けるウィジェット本体は開いたまま", exported(SlideshowWidget::class.java))
    }

    @Test
    fun 置けた知らせも外に開かない受け口へ送る() {
        val done = SlideshowWidget.pinnedIntent(app, WidgetConfig(albumIds = listOf(1)))
        assertEquals(WidgetActionReceiver::class.java.name, shadowOf(done).savedIntent.component?.className)
    }

    @Test
    fun ウィジェット本体に独自の知らせを送られても設定を書き換えない() {
        val config = WidgetConfig(albumIds = listOf(9)).encode()
        SlideshowWidget().onReceive(
            app,
            Intent("io.github.lighttable.widget.PINNED").putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 7).putExtra("config", config),
        )
        assertNull(app.container.widgets.get(7))
    }
}
