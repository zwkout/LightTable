package io.github.lighttable.importer

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 取り込みの通知。取り込み中の通知が Live Update の条件（ongoing、題名、ProgressStyle、色付け・独自のビュー・まとめの通知なし、昇格の依頼）を満たすかを、条件ごとに見る。
 * Notification.hasPromotableCharacteristics は使わない：API 36.0 の版は作りかけで、色付けを必須にしている（今の決まりは逆）。
 * Robolectric とエミュレータ lt_api36 はどちらも 36.0 なので、昇格されるかそのものは確かめられない
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class ImportNotificationsTest {

    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun 取り込み中の通知は_Live_Update_の条件を満たす() {
        val n = ImportNotifications.progress(context, done = 8, total = 12)
        assertLiveUpdateShape(n)
        assertEquals(Notification.ProgressStyle::class.java.name, n.extras.getString(Notification.EXTRA_TEMPLATE))
        assertEquals("8/12", n.extras.getCharSequence("android.shortCriticalText").toString())
        assertEquals("8 / 12", n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(8, n.extras.getInt(Notification.EXTRA_PROGRESS))
        assertEquals(12, n.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
    }

    @Test
    fun 数える前の通知も条件を満たし_進み具合の分からないバーにする() {
        val n = ImportNotifications.progress(context, done = 0, total = 0)
        assertLiveUpdateShape(n)
        assertTrue(n.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        assertNull(n.extras.getCharSequence("android.shortCriticalText"))
    }

    private fun assertLiveUpdateShape(n: Notification) {
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertFalse(n.flags and Notification.FLAG_GROUP_SUMMARY != 0)
        assertTrue(n.extras.getBoolean("android.requestPromotedOngoing"))
        assertFalse(n.extras.getCharSequence(Notification.EXTRA_TITLE).isNullOrEmpty())
        assertEquals(Notification.ProgressStyle::class.java.name, n.extras.getString(Notification.EXTRA_TEMPLATE))
        assertFalse(n.extras.getBoolean(Notification.EXTRA_COLORIZED))
        assertNull(n.contentView)
        assertNull(n.bigContentView)
        assertNull(n.headsUpContentView)
    }

    @Test
    fun チャンネルの重要度は最小より上() {
        ImportNotifications.ensureChannel(context)
        val channelId = ImportNotifications.progress(context, 1, 2).channelId
        val importance = context.getSystemService(NotificationManager::class.java).getNotificationChannel(channelId).importance
        assertTrue(importance > NotificationManager.IMPORTANCE_MIN)
    }

    @Test
    fun 完了の通知は消せて_昇格を頼まない() {
        val n = ImportNotifications.finished(context, ImportTally(imported = 6, failedFiles = 2, total = 8, complete = 6))
        assertFalse(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(n.flags and Notification.FLAG_AUTO_CANCEL != 0)
        assertFalse(n.extras.getBoolean("android.requestPromotedOngoing"))
        assertEquals("Import didn't finish", n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Imported 6 of 8 photos", n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }

    @Test
    fun 終わった直後の通知は_チップに完了を出す() {
        val n = ImportNotifications.finished(context, ImportTally(imported = 6, failedFiles = 2, total = 8, complete = 6), chip = true)
        assertLiveUpdateShape(n)
        assertEquals("Done", n.extras.getCharSequence("android.shortCriticalText").toString())
        assertEquals("Import didn't finish", n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Imported 6 of 8 photos", n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(n.extras.getInt(Notification.EXTRA_PROGRESS_MAX), n.extras.getInt(Notification.EXTRA_PROGRESS))
        // 差し替えられずに残っても、しばらくで消える
        assertTrue(n.timeoutAfter > ImportNotifications.DONE_CHIP_MS)
    }

    @Test
    fun 失敗がなければ_完了の通知に本文を出さない() {
        val n = ImportNotifications.finished(context, ImportTally(imported = 1, failedFiles = 0))
        assertEquals("1 photo imported", n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertNull(n.extras.getCharSequence(Notification.EXTRA_TEXT))
    }

    @Test
    fun 取り込み中の通知は進み具合の画面を_終わったあとの通知はアプリだけを開く() {
        fun open(n: Notification) = org.robolectric.Shadows.shadowOf(n.contentIntent).savedIntent.getStringExtra(io.github.lighttable.MainActivity.EXTRA_OPEN)
        assertEquals(io.github.lighttable.MainActivity.OPEN_IMPORT_PROGRESS, open(ImportNotifications.progress(context, 1, 2)))
        assertNull(open(ImportNotifications.finished(context, ImportTally(imported = 6, failedFiles = 0))))
        assertNull(open(ImportNotifications.finished(context, ImportTally(imported = 6, failedFiles = 0), chip = true)))
    }
}
