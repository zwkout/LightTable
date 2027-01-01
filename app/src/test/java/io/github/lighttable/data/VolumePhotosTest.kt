package io.github.lighttable.data

import android.app.Application
import androidx.room.Room
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.ImportHistoryEntity
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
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

/** カードごとの、取り込んだ写真（設定の「SD カードの通知」。2026-12-29） */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class VolumePhotosTest {
    private lateinit var db: LtDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LtDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private suspend fun photo(album: Long, id: Long, takenAt: Long?, primary: Boolean = true, missing: Long? = null) = db.photos().insertAll(
        listOf(
            PhotoEntity(
                mediaStoreId = id, albumId = album, mediaKind = MediaKind.Image, fileKind = FileKind.JPEG, fileName = "P$id.JPG", mimeType = "image/jpeg",
                sizeBytes = 100, dateModified = 10, generation = 1, takenAt = takenAt, isPairPrimary = primary, missingSince = missing,
            ),
        ),
    )

    private suspend fun imported(card: String, vararg ids: Long) = db.imports().insertHistory(
        ids.map {
            ImportHistoryEntity(
                volumeId = card, sourcePath = "100TEST/P$it.JPG", fileName = "P$it.JPG", sizeBytes = 100, takenAt = null, importedAt = 1,
                destAlbumId = 1, destFileName = "P$it.JPG", destMediaStoreId = it,
            )
        },
    )

    private suspend fun shown() = db.imports().observeVolumePhotos().first().groupBy({ it.volumeId }, { it.photo.mediaStoreId })

    @Test
    fun カードごとに_撮影日時の新しい順に_3_枚まで() = runTest {
        val album = db.albums().insert(AlbumEntity(bucketId = 1, relativePath = "DCIM/A/", createdAt = 1))
        listOf(1L to 10L, 2L to 40L, 3L to 20L, 4L to 30L, 5L to 50L, 6L to null).forEach { (id, at) -> photo(album, id, at) }
        imported("A", 1, 2, 3, 4)
        imported("B", 5, 6)
        // 同じ写真の記録が 2 つあっても 1 枚
        imported("B", 5)
        assertEquals(mapOf("A" to listOf(2L, 4L, 3L), "B" to listOf(5L, 6L)), shown())
    }

    @Test
    fun 消えた写真_組の_RAW_登録を外したアルバムの写真は出さない() = runTest {
        val album = db.albums().insert(AlbumEntity(bucketId = 1, relativePath = "DCIM/A/", createdAt = 1))
        val hidden = db.albums().insert(AlbumEntity(bucketId = 2, relativePath = "DCIM/B/", createdAt = 1, isRegistered = false))
        photo(album, 1, 10)
        photo(album, 2, 20, primary = false)
        photo(album, 3, 30, missing = 1)
        photo(hidden, 4, 40)
        imported("A", 1, 2, 3, 4)
        assertEquals(mapOf("A" to listOf(1L)), shown())
    }
}
