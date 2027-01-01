package io.github.lighttable.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.util.SizeF
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.impl.WorkManagerImpl
import io.github.lighttable.LightTableApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.Executors

/** ウィジェットの選び直しの仕事（D-5・D-10）：すぐの選び直しは WorkManager に置き、知らせの来たウィジェットだけを選び直す */
@RunWith(RobolectricTestRunner::class)
@Config(application = WidgetTestApp::class, sdk = [36])
class WidgetWorkTest {
    private val app get() = RuntimeEnvironment.getApplication() as LightTableApp
    private val manager get() = AppWidgetManager.getInstance(app)
    private val wm get() = WorkManager.getInstance(app)

    @Before
    fun setUp() {
        // WorkManager の DB はテストをまたいで残るので、前のテストの仕事を消す
        wm.cancelAllWork().result.get()
        wm.pruneWork().result.get()
        listOf(5, 6).forEach {
            shadowOf(manager).bindAppWidgetId(it, ComponentName(app, SlideshowWidget::class.java))
            app.container.widgets.put(it, WidgetConfig(albumIds = listOf(1)))
        }
    }

    private fun works(name: String): List<WorkInfo> = wm.getWorkInfosForUniqueWork(name).get()

    /** 置いた仕事に渡したウィジェットの id（null はすべて） */
    @Suppress("RestrictedApi")
    private fun idsOf(work: WorkInfo): List<Int>? = Executors.newSingleThreadExecutor().submit<List<Int>?> {
        WorkManagerImpl.getInstance(app).workDatabase.workSpecDao().getWorkSpec(work.id.toString())!!.input.getIntArray(WidgetWork.KEY_IDS)?.toList()
    }.get()

    @Test
    fun 大きさが変わったらそのウィジェットだけを選び直す() {
        SlideshowWidget().onAppWidgetOptionsChanged(app, manager, 5, Bundle())
        val work = works(WidgetWork.refreshName(intArrayOf(5))).single()
        assertEquals(listOf(5), idsOf(work))
        assertTrue("すべてを選び直す仕事は置かない", works(WidgetWork.refreshName(null)).isEmpty())
    }

    private fun options(vararg sizes: SizeF) = Bundle().apply {
        putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(*sizes))
    }

    @Test
    fun 大きさの知らせが前に絵を作ったときと同じなら選び直さない() {
        // 再起動のあと、ホーム画面はウィジェットごとに大きさを送り直してくる（D-18）
        val same = options(SizeF(172f, 224f), SizeF(306f, 136f))
        app.container.widgets.setFrames(5, WidgetUpdater.framesDp(same))
        SlideshowWidget().onAppWidgetOptionsChanged(app, manager, 5, same)
        assertTrue(works(WidgetWork.refreshName(intArrayOf(5))).isEmpty())
    }

    @Test
    fun 大きさが本当に変わったら選び直す() {
        app.container.widgets.setFrames(5, WidgetUpdater.framesDp(options(SizeF(172f, 224f))))
        // 横向きの枠が増えた
        SlideshowWidget().onAppWidgetOptionsChanged(app, manager, 5, options(SizeF(172f, 224f), SizeF(306f, 136f)))
        assertEquals(1, works(WidgetWork.refreshName(intArrayOf(5))).size)
    }

    @Test
    fun 新しく置いたときはそのウィジェットだけを選び直す() {
        // ホーム画面は、置いたウィジェットの id だけを付けて知らせてくる（D-16）
        SlideshowWidget().onUpdate(app, manager, intArrayOf(6))
        assertEquals(listOf(6), idsOf(works(WidgetWork.refreshName(intArrayOf(6))).single()))
        assertTrue("すべてを選び直す仕事は置かない", works(WidgetWork.refreshName(null)).isEmpty())
    }

    @Test
    fun 再起動やアプリの更新のあとは知らせの来たすべてを選び直す() {
        SlideshowWidget().onUpdate(app, manager, intArrayOf(5, 6))
        assertEquals(listOf(5, 6), idsOf(works(WidgetWork.refreshName(intArrayOf(5, 6))).single()))
    }

    @Test
    fun 画面が消えたときの見回りも仕事に置く() {
        app.container.widgets.put(5, WidgetConfig(albumIds = listOf(1), shuffle = WidgetShuffle.Unlock))
        WidgetScreenWatcher.update(app)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, works(WidgetWork.TICK_NOW).size)
    }
}
