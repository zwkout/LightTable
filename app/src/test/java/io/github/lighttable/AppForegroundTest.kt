package io.github.lighttable

import android.app.Activity
import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 始まっているアクティビティを数えて、前・裏を知らせる */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class AppForegroundTest {

    @Test
    fun 最初のアクティビティが始まったら前_最後のが止まったら裏() {
        val changes = ArrayList<Boolean>()
        val fg = AppForeground { changes += it }
        val main = Robolectric.buildActivity(Activity::class.java).get()
        val widgetConfig = Robolectric.buildActivity(Activity::class.java).get()

        fg.onActivityStarted(main)
        // ウィジェットの設定画面が重なって開き、アプリの画面が止まっても、前のまま
        fg.onActivityStarted(widgetConfig)
        fg.onActivityStopped(main)
        assertEquals(listOf(true), changes)
        fg.onActivityStopped(widgetConfig)
        assertEquals(listOf(true, false), changes)
        // 画面を回したとき（止まってから始まる）は、裏になってすぐ前に戻る
        fg.onActivityStarted(main)
        assertEquals(listOf(true, false, true), changes)
    }
}
