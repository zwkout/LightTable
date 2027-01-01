package io.github.lighttable.widget

import android.app.Application
import androidx.room.Room
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.data.db.TagEntity
import io.github.lighttable.data.db.TagPhotoEntity
import io.github.lighttable.exif.FileKind
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** ウィジェットに流す写真の選び方（SPEC 4.5）と、設定の読み書き */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class WidgetPhotosTest {
    private lateinit var db: LtDatabase
    private var nextId = 1L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LtDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private suspend fun album(path: String, registered: Boolean = true): Long =
        db.albums().insert(AlbumEntity(bucketId = path.hashCode().toLong(), relativePath = path, createdAt = 0, isRegistered = registered))

    private suspend fun photo(
        albumId: Long,
        name: String,
        camera: String? = null,
        kind: MediaKind = MediaKind.Image,
        primary: Boolean = true,
        missing: Boolean = false,
    ): Long {
        val id = nextId++
        return db.photos().insertAll(
            listOf(
                PhotoEntity(
                    mediaStoreId = id, albumId = albumId, mediaKind = kind,
                    fileKind = if (kind == MediaKind.Video) FileKind.VIDEO else FileKind.JPEG,
                    fileName = name, mimeType = null, sizeBytes = 1, dateModified = 1, generation = 1, takenAt = id,
                    cameraKey = camera, isPairPrimary = primary, missingSince = if (missing) 1L else null,
                ),
            ),
        ).single()
    }

    private suspend fun names(albums: List<Long> = emptyList(), tags: List<Long> = emptyList(), cameras: List<String> = emptyList(), unknown: Boolean = false, limit: Int = 100) =
        db.photos().randomForWidget(albums, tags, cameras, unknown, limit).map { it.fileName }.sorted()

    @Test
    fun 選んだアルバム_タグ_カメラのどれかに入る静止画を合わせる() = runTest {
        val a = album("DCIM/A/")
        val b = album("DCIM/B/")
        photo(a, "a1.jpg", camera = "CamX")
        photo(a, "a2.jpg")
        val b1 = photo(b, "b1.jpg", camera = "CamY")
        photo(b, "b2.jpg", camera = "CamX")
        photo(b, "b3.jpg")
        val tag = db.tags().insert(TagEntity(name = "旅", createdAt = 0))
        db.tags().link(listOf(TagPhotoEntity(tag, b1, 0)))

        assertEquals(listOf("a1.jpg", "a2.jpg"), names(albums = listOf(a)))
        assertEquals(listOf("b1.jpg"), names(tags = listOf(tag)))
        assertEquals(listOf("a1.jpg", "b2.jpg"), names(cameras = listOf("CamX")))
        assertEquals("Exif のない写真", listOf("a2.jpg", "b3.jpg"), names(unknown = true))
        // 合わせても、同じ写真は 1 回だけ
        assertEquals(listOf("a1.jpg", "a2.jpg", "b1.jpg", "b2.jpg"), names(albums = listOf(a), tags = listOf(tag), cameras = listOf("CamX")))
        assertEquals("何も選ばなければ空", emptyList<String>(), names())
        assertEquals(2, names(albums = listOf(a, b), limit = 2).size)
    }

    @Test
    fun 動画_組の相方_消えた行_登録を外したアルバムは流さない() = runTest {
        val a = album("DCIM/A/")
        val hidden = album("DCIM/Hidden/", registered = false)
        photo(a, "still.jpg")
        photo(a, "movie.mp4", kind = MediaKind.Video)
        photo(a, "pair.dng", primary = false)
        photo(a, "gone.jpg", missing = true)
        photo(hidden, "hidden.jpg", camera = "CamX")

        assertEquals(listOf("still.jpg"), names(albums = listOf(a, hidden), cameras = listOf("CamX"), unknown = true))
    }

    /** 同じショットのバージョン（撮影フォルダの写真と、別のフォルダの現像の書き出し） */
    private suspend fun shot(key: String, primary: Long, vararg others: Long) {
        db.photos().setShot(primary, key, isPrimary = true)
        others.forEach { db.photos().setShot(it, key, isPrimary = false) }
    }

    private suspend fun tagged(vararg photoIds: Long): Long {
        val tag = db.tags().insert(TagEntity(name = "旅", createdAt = 0))
        db.tags().link(photoIds.map { TagPhotoEntity(tag, it, 0) })
        return tag
    }

    @Test
    fun 同じショットのバージョンは_1_枚と数えて表紙を出す() = runTest {
        val dcim = album("DCIM/Cam/")
        val export = album("Pictures/Lightroom/")
        val original = photo(dcim, "L1.jpg", camera = "CamX")
        val developed = photo(export, "L1_dev.jpg", camera = "CamX")
        val single = photo(dcim, "L2.jpg", camera = "CamX")
        shot("s1", primary = developed, original)
        // タグはショットの全員に付く
        val tag = tagged(original, developed)

        assertEquals("タグで選んでも 1 枚", listOf("L1_dev.jpg"), names(tags = listOf(tag)))
        assertEquals("カメラで選んでも 1 枚", listOf("L1_dev.jpg", "L2.jpg"), names(cameras = listOf("CamX")))
        assertEquals("両方のアルバムを選んでも 1 枚", listOf("L1_dev.jpg", "L2.jpg"), names(albums = listOf(dcim, export)))
        assertEquals(listOf("L1_dev.jpg", "L2.jpg"), names(tags = listOf(tag), albums = listOf(dcim)))
        assertTrue(single > 0)
    }

    @Test
    fun アルバムで選んだときはそのアルバムにあるバージョンを出す() = runTest {
        val dcim = album("DCIM/Cam/")
        val export = album("Pictures/Lightroom/")
        val original = photo(dcim, "L1.jpg")
        val developed = photo(export, "L1_dev.jpg")
        val developed2 = photo(export, "L1_dev (1).jpg")
        shot("s1", primary = developed, original, developed2)

        assertEquals("表紙が選んだものに入っていなければ、入っているバージョン", listOf("L1.jpg"), names(albums = listOf(dcim)))
        assertEquals("表紙が入っていれば表紙", listOf("L1_dev.jpg"), names(albums = listOf(export)))
    }

    @Test
    fun 表紙が見えなければほかのバージョンを_1_枚出す() = runTest {
        val dcim = album("DCIM/Cam/")
        val hidden = album("Pictures/Hidden/", registered = false)
        val original = photo(dcim, "L1.jpg")
        val original2 = photo(dcim, "L1b.jpg")
        val developed = photo(hidden, "L1_dev.jpg")
        shot("s1", primary = developed, original, original2)
        val tag = tagged(original, original2, developed)

        assertEquals("決まった 1 枚（先に入った写真）", listOf("L1.jpg"), names(tags = listOf(tag)))
    }

    @Test
    fun 用意した次の写真が束ねたバージョンなら出さない() = runTest {
        val dcim = album("DCIM/Cam/")
        val export = album("Pictures/Lightroom/")
        val original = photo(dcim, "L1.jpg")
        val developed = photo(export, "L1_dev.jpg")
        shot("s1", primary = developed, original)
        val tag = tagged(original, developed)
        val dao = db.photos()
        assertFalse("タグでは表紙だけ", dao.isWidgetPhoto(original, emptyList(), listOf(tag), emptyList(), false))
        assertTrue(dao.isWidgetPhoto(developed, emptyList(), listOf(tag), emptyList(), false))
        assertTrue("アルバムで選んだときは、そのアルバムのバージョン", dao.isWidgetPhoto(original, listOf(dcim), emptyList(), emptyList(), false))
    }

    @Test
    fun 用意した次の写真がまだ出せるかを確かめる() = runTest {
        val a = album("DCIM/A/")
        val hidden = album("DCIM/Hidden/", registered = false)
        val still = photo(a, "still.jpg", camera = "CamX")
        val gone = photo(a, "gone.jpg", missing = true)
        val pair = photo(a, "pair.dng", primary = false)
        val unregistered = photo(hidden, "hidden.jpg")
        val dao = db.photos()
        assertTrue(dao.isWidgetPhoto(still, listOf(a), emptyList(), emptyList(), false))
        assertTrue("カメラで選んだとき", dao.isWidgetPhoto(still, emptyList(), emptyList(), listOf("CamX"), false))
        assertFalse("選んだものから外れた", dao.isWidgetPhoto(still, emptyList(), emptyList(), listOf("CamY"), false))
        assertFalse("ゴミ箱に移した・消された", dao.isWidgetPhoto(gone, listOf(a), emptyList(), emptyList(), false))
        assertFalse("組の相方", dao.isWidgetPhoto(pair, listOf(a), emptyList(), emptyList(), false))
        assertFalse("登録を解除したアルバム", dao.isWidgetPhoto(unregistered, listOf(hidden), emptyList(), emptyList(), true))
    }

    @Test
    fun 設定を文字列にして戻せる() {
        val config = WidgetConfig(
            albumIds = listOf(1, 2), tagIds = listOf(3), cameraKeys = listOf("LEICA M (Typ 262)"), unknownCamera = true,
            square = true, monochrome = true, shuffle = WidgetShuffle.Daily,
        )
        assertEquals(config, WidgetConfig.decode(config.encode()))
        assertNull(WidgetConfig.decode(null))
        assertNull(WidgetConfig.decode("こわれた文字列"))
        assertEquals("あとから項目が増えても読める", WidgetConfig(), WidgetConfig.decode("""{"future":1}"""))
        // 前の版の保存値（余白の設定があり、モノクロ・シャッフルがない）も読める。足した項目は既定（アスペクト比・カラー・ロック解除）
        assertEquals(
            WidgetConfig(albumIds = listOf(5), square = true),
            WidgetConfig.decode("""{"albumIds":[5],"margin":false,"square":true}"""),
        )
    }
}
