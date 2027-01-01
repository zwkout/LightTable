package io.github.lighttable.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.Bitmap
import io.github.lighttable.LightTableApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** 消したウィジェットの後始末（D-7）：消えたウィジェットには書かない。残ったキーと絵は、見回りを置き直すときに消す */
@RunWith(RobolectricTestRunner::class)
@Config(application = WidgetTestApp::class, sdk = [36])
class WidgetCleanupTest {
    private val app get() = RuntimeEnvironment.getApplication() as LightTableApp
    private val manager get() = AppWidgetManager.getInstance(app)
    private val store get() = app.container.widgets
    private val placed = 5

    /** 置く途中でホームに戻って、ホーム画面が消したウィジェット */
    private val gone = 9

    @Before
    fun setUp() {
        shadowOf(manager).bindAppWidgetId(placed, ComponentName(app, SlideshowWidget::class.java))
    }

    private fun prefs() = app.getSharedPreferences("widgets", 0).all.keys

    private fun nextFile(id: Int) = File(File(app.cacheDir, "widget"), "next_$id.png")

    @Test
    fun 消えたウィジェットは選び直さず何も書かない() = runBlocking {
        // 消す知らせのあとで、設定画面が設定を書いてしまった
        store.put(gone, WidgetConfig(albumIds = listOf(1)))
        WidgetUpdater.refresh(app, intArrayOf(gone))
        WidgetUpdater.next(app, gone)
        assertEquals("設定のほかに書いたキーはない", setOf("config:$gone"), prefs().filter { it.endsWith(":$gone") }.toSet())
        assertFalse(nextFile(gone).exists())
    }

    @Test
    fun 見回りを置き直すときに消えたウィジェットのキーと絵を消す() {
        store.put(gone, WidgetConfig(albumIds = listOf(1)))
        store.setRecent(gone, listOf(1, 2))
        store.setShowsLogo(gone, true)
        NextCache.write(app, gone, Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888))
        store.put(placed, WidgetConfig(albumIds = listOf(1)))
        NextCache.write(app, placed, Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888))

        WidgetWork.schedule(app)

        assertEquals(emptyList<String>(), prefs().filter { it.endsWith(":$gone") })
        assertFalse(nextFile(gone).exists())
        assertNotNull("置いてあるウィジェットはそのまま", store.get(placed))
        assertFalse(!nextFile(placed).exists())
        assertNull(store.get(gone))
    }

    @Test
    fun 閉じるときの設定は書き終えてから戻る() {
        // 設定の画面を閉じた直後にアプリが終了させられても、変えた設定が残るように（D-17）
        val config = WidgetConfig(albumIds = listOf(3), square = true)
        store.putNow(placed, config)
        val file = File(app.dataDir, "shared_prefs/widgets.xml")
        assertTrue("戻った時点でファイルに書いてある", file.readText().contains("config:$placed"))
    }
}
