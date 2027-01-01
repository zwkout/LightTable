package io.github.lighttable.widget

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.Bitmap
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import io.github.lighttable.LightTableApp
import io.github.lighttable.R
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.exif.FileKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * ウィジェットの中身の入れ替え（SPEC 4.5）。Robolectric では写真のファイルを読めないので、その場で引いた写真は絵にならない
 * （「何も引けなかった」になる）。用意してあった次の写真（NextCache）だけが絵として出せる
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = WidgetTestApp::class, sdk = [36])
class WidgetUpdaterTest {
    private val app get() = RuntimeEnvironment.getApplication() as LightTableApp
    private val manager get() = AppWidgetManager.getInstance(app)
    private val store get() = app.container.widgets
    private val id = 5

    @Before
    fun setUp() {
        shadowOf(manager).bindAppWidgetId(id, ComponentName(app, SlideshowWidget::class.java))
    }

    private fun grant() = shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)

    private suspend fun album(path: String = "DCIM/A/"): Long =
        app.container.db.albums().insert(AlbumEntity(bucketId = path.hashCode().toLong(), relativePath = path, createdAt = 0, isRegistered = true))

    private suspend fun photo(albumId: Long, name: String): Long = app.container.db.photos().insertAll(
        listOf(
            PhotoEntity(
                mediaStoreId = name.hashCode().toLong(), albumId = albumId, mediaKind = MediaKind.Image, fileKind = FileKind.JPEG,
                fileName = name, mimeType = null, sizeBytes = 1, dateModified = 1, generation = 1, takenAt = 1,
                cameraKey = null, isPairPrimary = true, missingSince = null,
            ),
        ),
    ).single()

    /** 写真を出している状態にする（ロゴは隠れている） */
    private fun showPhoto() = manager.updateAppWidget(id, RemoteViews(app.packageName, R.layout.widget_slideshow))

    /** 次の写真を用意してある状態にする */
    private fun prepare(photoId: Long) {
        NextCache.write(app, id, Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))
        store.setSlots(id, WidgetStore.Slots(shown = 0, next = photoId))
    }

    private fun showsLogo(): Boolean = shadowOf(manager).getViewFor(id).findViewById<View>(R.id.widget_empty).visibility == View.VISIBLE

    @Test
    fun 用意した写真があれば入れ替える() = runBlocking {
        grant()
        val a = album()
        val p = photo(a, "a.jpg")
        store.put(id, WidgetConfig(albumIds = listOf(a)))
        showPhoto()
        prepare(p)
        WidgetUpdater.next(app, id)
        assertFalse(showsLogo())
        assertEquals("見えていなかった入れ物が前に出る", 1, store.slots(id).shown)
    }

    @Test
    fun タップで何も引けなければロゴに切り替える() = runBlocking {
        grant()
        // 選んだアルバムが空になった（写真がすべて消された、など）
        store.put(id, WidgetConfig(albumIds = listOf(album())))
        showPhoto()
        WidgetUpdater.next(app, id)
        assertTrue(showsLogo())
    }

    @Test
    fun 写真の許可がなければ用意した写真も使わずにロゴにする() = runBlocking {
        val a = album()
        val p = photo(a, "a.jpg")
        store.put(id, WidgetConfig(albumIds = listOf(a)))
        showPhoto()
        prepare(p)
        WidgetUpdater.next(app, id)
        assertTrue(showsLogo())
    }

    @Test
    fun 用意した写真が消えていたら使わずに引き直す() = runBlocking {
        grant()
        val a = album()
        val p = photo(a, "a.jpg")
        store.put(id, WidgetConfig(albumIds = listOf(a)))
        showPhoto()
        prepare(p)
        // アプリでゴミ箱に移した
        app.container.db.openHelper.writableDatabase.execSQL("UPDATE photo SET missingSince = 1 WHERE id = $p")
        WidgetUpdater.next(app, id)
        // 引き直しても（Robolectric では絵にならないので）出せる写真がなく、ロゴになる。用意した写真は出さない
        assertTrue(showsLogo())
    }

    @Test
    fun ロゴを出しているかを覚える() = runBlocking {
        grant()
        val a = album()
        val p = photo(a, "a.jpg")
        store.put(id, WidgetConfig(albumIds = listOf(a)))
        showPhoto()
        prepare(p)
        WidgetUpdater.next(app, id)
        assertFalse(store.showsLogo(id))
        // 用意がなく、その場でも引けない
        WidgetUpdater.next(app, id)
        assertTrue(store.showsLogo(id))
        store.remove(id)
        assertFalse(store.showsLogo(id))
    }

    @Test
    fun ロゴのウィジェットだけを選び直す() = runBlocking {
        val other = 6
        shadowOf(manager).bindAppWidgetId(other, ComponentName(app, SlideshowWidget::class.java))
        val config = WidgetConfig(albumIds = listOf(album()))
        store.put(id, config)
        store.put(other, config)
        store.setShowsLogo(id, true)
        WidgetUpdater.refreshLogos(app)
        assertTrue("ロゴのウィジェットは選び直した", store.lastShuffledAt(id) != null)
        assertEquals("写真を出しているウィジェットはそのまま", null, store.lastShuffledAt(other))
    }

    @Test
    fun 設定を閉じるときはロゴなら同じ設定でも付け直す() {
        val config = WidgetConfig(albumIds = listOf(1))
        assertTrue(WidgetConfigActivity.needsApply(config, applied = config, showsLogo = true))
        assertFalse(WidgetConfigActivity.needsApply(config, applied = config, showsLogo = false))
        assertTrue(WidgetConfigActivity.needsApply(config, applied = config.copy(square = true), showsLogo = false))
    }

    @Test
    fun ロゴのあとに同じレイアウトで写真を送ると写真が出る() {
        // ホーム画面は、同じレイアウトなら前の表示の上に指示を当て直す（reapply）
        val config = WidgetConfig(albumIds = listOf(1))
        val view = WidgetUpdater.emptyViews(app, id, config).apply(app, FrameLayout(app))
        val photo = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        WidgetUpdater.photoViews(app, id, config, photo).reapply(app, view)
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.widget_clip).visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.widget_empty).visibility)
    }

    @Test
    fun 選び直したときの枠の大きさを覚える() = runBlocking {
        store.put(id, WidgetConfig(albumIds = listOf(album())))
        WidgetUpdater.refresh(app, intArrayOf(id))
        assertEquals(WidgetUpdater.framesDp(manager.getAppWidgetOptions(id)), store.frames(id))
    }
}
