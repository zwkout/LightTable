package io.github.lighttable.data

import android.app.Application
import androidx.room.Room
import androidx.room.withTransaction
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.data.repo.TagRepository
import io.github.lighttable.exif.FileKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** SQLite の変数の上限（端末では 32,766）を超える数の写真を選んで、タグを見る・外す */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class TagManyPhotosTest {
    private lateinit var db: LtDatabase
    private lateinit var tags: TagRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LtDatabase::class.java).allowMainThreadQueries().build()
        tags = TagRepository(db) { 1_000L }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun 変数の上限より多い写真でも_すべてに付いたタグを出して_外せる() = runTest {
        val album = db.albums().insert(AlbumEntity(bucketId = 1, relativePath = "DCIM/A/", createdAt = 1))
        val ids = db.withTransaction {
            db.photos().insertAll(
                (1..PHOTOS).map { i ->
                    PhotoEntity(
                        mediaStoreId = i.toLong(), albumId = album, mediaKind = MediaKind.Image, fileKind = FileKind.JPEG,
                        fileName = "P$i.JPG", mimeType = "image/jpeg", sizeBytes = 100, dateModified = 10, generation = 1, takenAt = 5_000L,
                    )
                },
            )
        }
        val all = (tags.create("すべて") as TagRepository.CreateResult.Created).id
        val most = (tags.create("最後の 1 枚以外") as TagRepository.CreateResult.Created).id
        tags.add(all, ids)
        tags.add(most, ids.dropLast(1))

        assertEquals(setOf(all), tags.observeOnAll(ids).first())

        tags.remove(all, ids)
        assertEquals(setOf(most), tags.observeOnAll(ids.dropLast(1)).first())
        assertEquals(0, db.tags().linksOf(ids.take(500)).count { it.tagId == all })
    }

    private companion object {
        const val PHOTOS = 33_000
    }
}
