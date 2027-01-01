package io.github.lighttable.data.db

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 古い version の DB（実機に入っているもの）が、データを残したまま今の version になるか。
 * 書き出したスキーマ（schemas/…/n.json）から古い DB を作り、Migration 付きで今の Room として開く。
 * Room は開くときに、移したあとの表が今の定義と合っているかを確かめる。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class MigrationTest {

    private fun createOld(path: File, version: Int) {
        val schema = JSONObject(File("schemas/io.github.lighttable.data.db.LtDatabase/$version.json").readText()).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val e = entities.getJSONObject(i)
                val table = e.getString("tableName")
                db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = e.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.execSQL("INSERT INTO album (id, bucketId, relativePath, sortMode, position, isRegistered, createdAt, indexedGeneration) VALUES (1, 7, 'DCIM/M262/', 'Newest', 0, 1, 0, 0)")
            db.execSQL("INSERT INTO import_job (id, createdAt, volumeId, destAlbumId, tagIds, status) VALUES (5, 0, '1411-C46D', 1, '', 'Done')")
            db.version = version
        }
    }

    private fun open(path: File): LtDatabase =
        Room.databaseBuilder(RuntimeEnvironment.getApplication(), LtDatabase::class.java, path.absolutePath)
            .addMigrations(*LtDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()

    @Test
    fun v1_から今の版へ_取り込みの仕事を残したまま移る() = runTest {
        val path = RuntimeEnvironment.getApplication().getDatabasePath("migration-test.db").apply { parentFile?.mkdirs(); delete() }
        createOld(path, 1)
        val db = open(path)
        try {
            val job = db.imports().job(5)!!
            assertEquals("1411-C46D", job.volumeId)
            assertNull(job.cameraKey)
            assertEquals("DCIM/M262/", db.albums().get(1)!!.relativePath)
        } finally {
            db.close()
        }
    }

    @Test
    fun v2_から今の版へ_編集の設定の表が増える() = runTest {
        val path = RuntimeEnvironment.getApplication().getDatabasePath("migration-test-2.db").apply { parentFile?.mkdirs(); delete() }
        createOld(path, 2)
        val db = open(path)
        try {
            assertEquals("DCIM/M262/", db.albums().get(1)!!.relativePath)
            db.editRecipes().put(EditRecipeEntity(11, 10, 1, 2.5f, -0.5f, -0.4f, 0.5f, 0.4f, null, 0))
            assertEquals(2.5f, db.editRecipes().get(11)!!.angle)
        } finally {
            db.close()
        }
    }

    @Test
    fun v3_から今の版へ_取り込みの行に位置が増える() = runTest {
        val path = RuntimeEnvironment.getApplication().getDatabasePath("migration-test-3.db").apply { parentFile?.mkdirs(); delete() }
        createOld(path, 3)
        val db = open(path)
        try {
            assertEquals("1411-C46D", db.imports().job(5)!!.volumeId)
            val id = db.imports().createJob(
                ImportJobEntity(createdAt = 0, volumeId = "v", destAlbumId = 1, tagIds = ""),
                listOf(ImportItemEntity(jobId = 0, sourceUri = "u", sourcePath = "p", fileName = "a.jpg", destFileName = "a.jpg", mimeType = null, sizeBytes = 1, takenAt = null, latitude = 35.0, longitude = 135.0)),
            )
            val item = db.imports().items(id).single()
            assertEquals(35.0, item.latitude!!, 0.0)
            assertEquals(false, item.geoWritten)
        } finally {
            db.close()
        }
    }

    @Test
    fun v4_から今の版へ_写真はショットに束ねていない表紙のまま移る() = runTest {
        val path = RuntimeEnvironment.getApplication().getDatabasePath("migration-test-4.db").apply { parentFile?.mkdirs(); delete() }
        createOld(path, 4)
        SQLiteDatabase.openDatabase(path.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { old ->
            old.execSQL(
                "INSERT INTO photo (id, mediaStoreId, albumId, mediaKind, fileKind, fileName, sizeBytes, dateModified, generation, width, height, orientation, isPairPrimary, exifVersion) " +
                    "VALUES (3, 30, 1, 'Image', 'JPEG', 'L1.JPG', 100, 10, 1, 0, 0, 0, 1, 4)",
            )
        }
        val db = open(path)
        try {
            val photo = db.photos().get(3)!!
            assertEquals("L1.JPG", photo.fileName)
            assertNull(photo.imageUniqueId)
            assertNull(photo.shotKey)
            assertEquals(true, photo.isShotPrimary)
        } finally {
            db.close()
        }
    }

    @Test
    fun v5_から今の版へ_写真の現像の元の名前と作られた日時は空のまま移る() = runTest {
        val path = RuntimeEnvironment.getApplication().getDatabasePath("migration-test-5.db").apply { parentFile?.mkdirs(); delete() }
        createOld(path, 5)
        SQLiteDatabase.openDatabase(path.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { old ->
            old.execSQL(
                "INSERT INTO photo (id, mediaStoreId, albumId, mediaKind, fileKind, fileName, sizeBytes, dateModified, generation, width, height, orientation, isPairPrimary, imageUniqueId, isShotPrimary, exifVersion) " +
                    "VALUES (3, 30, 1, 'Image', 'JPEG', 'L1.JPG', 100, 10, 1, 0, 0, 0, 1, 'A', 1, 5)",
            )
        }
        val db = open(path)
        try {
            val photo = db.photos().get(3)!!
            assertEquals("A", photo.imageUniqueId)
            assertNull(photo.sourceName)
            assertNull(photo.madeAt)
            // Exif の読み取りの版が上がったので、読み直される
            assertEquals(listOf(3L), db.photos().needingExif(io.github.lighttable.exif.ExifReaderVersion, 10).map { it.id })
        } finally {
            db.close()
        }
    }

    @Test
    fun v6_から今の版へ_写真は表紙の固定なしで移る() = runTest {
        val path = RuntimeEnvironment.getApplication().getDatabasePath("migration-test-6.db").apply { parentFile?.mkdirs(); delete() }
        createOld(path, 6)
        SQLiteDatabase.openDatabase(path.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { old ->
            old.execSQL(
                "INSERT INTO photo (id, mediaStoreId, albumId, mediaKind, fileKind, fileName, sizeBytes, dateModified, generation, width, height, orientation, isPairPrimary, imageUniqueId, shotKey, isShotPrimary, sourceName, madeAt, exifVersion) " +
                    "VALUES (3, 30, 1, 'Image', 'JPEG', 'L1.jpg', 100, 10, 1, 0, 0, 0, 1, 'A', 'k', 1, 'L1.DNG', 77, 6)",
            )
        }
        val db = open(path)
        try {
            val photo = db.photos().get(3)!!
            assertEquals("k", photo.shotKey)
            assertEquals("L1.DNG", photo.sourceName)
            assertEquals(77L, photo.madeAt)
            assertNull(photo.coverPinnedAt)
            db.photos().setCoverPin(3, 99)
            assertEquals(99L, db.photos().get(3)!!.coverPinnedAt)
        } finally {
            db.close()
        }
    }

    @Test
    fun v7_から今の版へ_ショットの鍵に索引が付く() = runTest {
        val path = RuntimeEnvironment.getApplication().getDatabasePath("migration-test-7.db").apply { parentFile?.mkdirs(); delete() }
        createOld(path, 7)
        SQLiteDatabase.openDatabase(path.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { old ->
            old.execSQL(
                "INSERT INTO photo (id, mediaStoreId, albumId, mediaKind, fileKind, fileName, sizeBytes, dateModified, generation, width, height, orientation, isPairPrimary, shotKey, isShotPrimary, coverPinnedAt, exifVersion) " +
                    "VALUES (3, 30, 1, 'Image', 'JPEG', 'L1.jpg', 100, 10, 1, 0, 0, 0, 1, 'k', 1, 55, 6)",
            )
        }
        val db = open(path)
        try {
            assertEquals(listOf(3L), db.photos().shotMembers("k").map { it.id })
            assertEquals(55L, db.photos().get(3)!!.coverPinnedAt)
            val plan = db.openHelper.readableDatabase.query("EXPLAIN QUERY PLAN SELECT * FROM photo WHERE shotKey = 'k'").use { c ->
                buildString { while (c.moveToNext()) append(c.getString(c.getColumnIndexOrThrow("detail"))) }
            }
            assertTrue(plan, "index_photo_shotKey" in plan)
        } finally {
            db.close()
        }
    }

    @Test
    fun v8_から今の版へ_取り込みの仕事は_SD_に残したファイルなしで移る() = runTest {
        val path = RuntimeEnvironment.getApplication().getDatabasePath("migration-test-8.db").apply { parentFile?.mkdirs(); delete() }
        createOld(path, 8)
        val db = open(path)
        try {
            val job = db.imports().job(5)!!
            assertEquals("1411-C46D", job.volumeId)
            assertEquals(0, job.leftCount)
            assertEquals("", job.leftLabel)
        } finally {
            db.close()
        }
    }

    @Test
    fun v9_から今の版へ_写真とタグとアルバムを残し_Exif_を読み直す() = runTest {
        val path = RuntimeEnvironment.getApplication().getDatabasePath("migration-test-9.db").apply { parentFile?.mkdirs(); delete() }
        createOld(path, 9)
        SQLiteDatabase.openDatabase(path.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { old ->
            old.execSQL(
                "INSERT INTO photo (id, mediaStoreId, albumId, mediaKind, fileKind, fileName, sizeBytes, dateModified, generation, takenAt, takenOffsetMinutes, width, height, orientation, cameraKey, isPairPrimary, imageUniqueId, shotKey, isShotPrimary, coverPinnedAt, exifVersion) " +
                    "VALUES (3, 30, 1, 'Image', 'JPEG', 'L1.JPG', 100, 10, 1, 1790000000000, 60, 0, 0, 0, 'LEICA M (Typ 262)', 1, 'A', 'k', 1, 55, 6)",
            )
            old.execSQL("INSERT INTO tag (id, name, createdAt, position) VALUES (8, '京都', 0, 0)")
            old.execSQL("INSERT INTO tag_photo (tagId, photoId, taggedAt) VALUES (8, 3, 0)")
        }
        val db = open(path)
        try {
            assertEquals("DCIM/M262/", db.albums().get(1)!!.relativePath)
            val photo = db.photos().get(3)!!
            assertEquals("L1.JPG", photo.fileName)
            assertEquals(1_790_000_000_000L, photo.takenAt)
            assertEquals(60, photo.takenOffsetMinutes)
            assertEquals("k", photo.shotKey)
            assertEquals(55L, photo.coverPinnedAt)
            // 時計の時刻は、Exif を読み直すまで、撮影日時と時差から求めた値（E-3。束ねがほどけないように）
            assertEquals(1_790_000_000_000L + 60 * 60_000L, photo.takenClock)
            assertEquals(listOf(3L), db.photos().needingExif(io.github.lighttable.exif.ExifReaderVersion, 10).map { it.id })
            assertEquals(listOf("京都"), db.tags().observeOfPhoto(3).first().map { it.name })
        } finally {
            db.close()
        }
    }

    @Test
    fun v10_から今の版へ_写真を残し_全部のアルバムを索引し直す() = runTest {
        val path = RuntimeEnvironment.getApplication().getDatabasePath("migration-test-10.db").apply { parentFile?.mkdirs(); delete() }
        createOld(path, 10)
        SQLiteDatabase.openDatabase(path.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { old ->
            old.execSQL("UPDATE album SET indexedGeneration = 42")
            old.execSQL(
                "INSERT INTO photo (id, mediaStoreId, albumId, mediaKind, fileKind, fileName, sizeBytes, dateModified, generation, takenAt, width, height, orientation, isPairPrimary, isShotPrimary, exifVersion) " +
                    "VALUES (4, 40, 1, 'Video', 'VIDEO', 'C0001.MP4', 100, 10, 1, 10000, 0, 0, 0, 1, 1, 7)",
            )
        }
        val db = open(path)
        try {
            // 前の版で更新日時で埋めた動画の撮影日時は、索引し直すと MediaStore の値に戻る（G-17）
            assertEquals(0L, db.albums().get(1)!!.indexedGeneration)
            assertEquals("C0001.MP4", db.photos().get(4)!!.fileName)
        } finally {
            db.close()
        }
    }

    @Test
    fun v12_から今の版へ_取り込みの行に取り込み先と機種が増える() = runTest {
        val path = RuntimeEnvironment.getApplication().getDatabasePath("migration-test-12.db").apply { parentFile?.mkdirs(); delete() }
        createOld(path, 12)
        SQLiteDatabase.openDatabase(path.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("INSERT INTO import_item (id, jobId, sourceUri, sourcePath, fileName, destFileName, sizeBytes, status) VALUES (9, 5, 'u', 'p', 'a.jpg', 'a.jpg', 1, 'Pending')")
        }
        val db = open(path)
        try {
            val item = db.imports().items(5).single()
            assertEquals("a.jpg", item.fileName)
            assertNull("前の版の行は、仕事の取り込み先へ入れる", item.destAlbumId)
            assertNull(item.cameraKey)
        } finally {
            db.close()
        }
    }

    @Test
    fun v11_から今の版へ_写真を残し_機種の表示名の表が増える() = runTest {
        val path = RuntimeEnvironment.getApplication().getDatabasePath("migration-test-11.db").apply { parentFile?.mkdirs(); delete() }
        createOld(path, 11)
        val db = open(path)
        try {
            assertEquals("DCIM/M262/", db.albums().get(1)!!.relativePath)
            assertTrue(db.cameraNames().observeAll().first().isEmpty())
            db.cameraNames().upsert(CameraNameEntity("LEICA M (Typ 262)", "M262"))
            assertEquals("M262", db.cameraNames().observeAll().first().single().name)
        } finally {
            db.close()
        }
    }
}
