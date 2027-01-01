package io.github.lighttable.data.media

import android.Manifest
import android.app.Application
import androidx.room.Room
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.exif.ExifReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

/** 索引の更新の流れ（SPEC 3.3）。終わったあとの知らせ（ロゴのウィジェットを選び直す。D-2） */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class IndexSchedulerTest {
    private val app = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(app, LtDatabase::class.java).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 空の MediaStore */
    private object EmptySource : MediaSource {
        override fun currentGeneration() = 1L
        override fun listFolders() = emptyList<DeviceFolder>()
        override fun queryFolder(relativePath: String) = emptyList<MediaRow>()
        override fun folderHead(relativePath: String, limit: Int) = emptyList<MediaRow>()
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    @Test
    fun 索引の更新が終わるたびに知らせる() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        val indexed = AtomicInteger()
        val scheduler = IndexScheduler(app, MediaIndexer(db, EmptySource, ExifReader(app.contentResolver)), scope) { indexed.incrementAndGet() }
        scheduler.start()
        scheduler.setForeground(true)
        scheduler.request()
        val until = System.currentTimeMillis() + 10_000
        while (indexed.get() == 0 && System.currentTimeMillis() < until) Thread.sleep(20)
        assertEquals(1, indexed.get())
    }
}
