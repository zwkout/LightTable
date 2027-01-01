package io.github.lighttable.data

import android.app.Application
import androidx.room.Room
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

/** タグのシートの候補：近い日のタグ、なければ最近使ったタグ（SPEC 4.3） */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class TagSuggestTest {
    private lateinit var db: LtDatabase
    private lateinit var tags: TagRepository
    private var clock = 1_000L
    private val day = 24L * 60 * 60 * 1000

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LtDatabase::class.java).allowMainThreadQueries().build()
        tags = TagRepository(db) { clock++ }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun tag(name: String) = (tags.create(name) as TagRepository.CreateResult.Created).id

    private suspend fun photo(album: Long, id: Long, takenAt: Long) = db.photos().insertAll(
        listOf(
            PhotoEntity(
                mediaStoreId = id, albumId = album, mediaKind = MediaKind.Image, fileKind = FileKind.JPEG,
                fileName = "P$id.JPG", mimeType = "image/jpeg", sizeBytes = 100, dateModified = 10, generation = 1, takenAt = takenAt,
            ),
        ),
    ).single()

    @Test
    fun 近い日のタグがあれば_それだけを出す() = runTest {
        val album = db.albums().insert(AlbumEntity(bucketId = 1, relativePath = "DCIM/A/", createdAt = 1))
        val trip = tag("旅")
        tag("猫")
        tags.add(trip, listOf(photo(album, 1, 100 * day)))
        assertEquals(setOf(trip), tags.observeSuggested(listOf(101 * day)).first())
    }

    @Test
    fun 近い日のタグがなければ_最近使った順に_5_つまで出す() = runTest {
        val album = db.albums().insert(AlbumEntity(bucketId = 1, relativePath = "DCIM/A/", createdAt = 1))
        val ids = (1..6).map { tag("タグ$it") }
        // いちばん古いタグも、写真に付ければ「最近使った」に入る。代わりに 2 つ目が落ちる
        tags.add(ids[0], listOf(photo(album, 1, 100 * day)))
        val expected = (ids - ids[1]).toSet()
        assertEquals(expected, tags.observeSuggested(listOf(500 * day)).first())
        assertEquals("撮影日時のない写真", expected, tags.observeSuggested(emptyList()).first())
    }
}
