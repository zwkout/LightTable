package io.github.lighttable.widget

import android.appwidget.AppWidgetManager
import android.content.pm.ShortcutManager
import io.github.lighttable.LightTableApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** アイコンの長押しの「ウィジェットを追加」（D-9）：ホーム画面がウィジェットを置く要求に応じるときだけ出す */
@RunWith(RobolectricTestRunner::class)
@Config(application = WidgetTestApp::class, sdk = [36])
class WidgetShortcutTest {
    private val app get() = RuntimeEnvironment.getApplication() as LightTableApp
    private val shortcuts get() = app.getSystemService(ShortcutManager::class.java).dynamicShortcuts.map { it.id }

    private fun pinSupported(on: Boolean) = shadowOf(AppWidgetManager.getInstance(app)).setRequestPinAppWidgetSupported(on)

    @Test
    fun 置く要求に応じるホーム画面では出す() {
        pinSupported(true)
        WidgetShortcut.update(app)
        assertEquals(listOf(WidgetShortcut.ID), shortcuts)
        val intent = app.getSystemService(ShortcutManager::class.java).dynamicShortcuts.single().intent!!
        assertEquals(WidgetConfigActivity::class.java.name, intent.component?.className)
    }

    @Test
    fun 応じないホーム画面では出さない() {
        pinSupported(true)
        WidgetShortcut.update(app)
        // 応じないホーム画面に切り替えた
        pinSupported(false)
        WidgetShortcut.update(app)
        assertTrue(shortcuts.isEmpty())
    }
}
