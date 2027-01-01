package io.github.lighttable.manage

import android.app.Application
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.provider.MediaStore
import androidx.room.Room
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.EditRecipeEntity
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.media.DeviceFolder
import io.github.lighttable.data.media.IndexScheduler
import io.github.lighttable.data.media.MediaIndexer
import io.github.lighttable.data.media.MediaRow
import io.github.lighttable.data.media.MediaSource
import io.github.lighttable.data.repo.AlbumRepository
import io.github.lighttable.data.repo.TagRepository
import io.github.lighttable.exif.ExifReader
import io.github.lighttable.importer.ConflictPolicy
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 組（RAW+JPG）を移す途中で失敗したときに、組が分かれないか（docs/ideas/04-plan.md A4） */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class PhotoMoverTest {

    data class File(val path: String, val name: String, val size: Long)

    /** 作り物の MediaStore。update の n 回目を失敗させられる */
    class FakeMedia : ContentProvider() {
        val files = LinkedHashMap<Long, File>()
        var calls = 0
        var failOn = emptySet<Int>()
        var onUpdate: () -> Unit = {}

        override fun onCreate() = true
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
            calls++
            onUpdate()
            if (calls in failOn) return 0
            val id = ContentUris.parseId(uri)
            val f = files[id] ?: return 0
            files[id] = f.copy(
                path = values?.getAsString(MediaStore.MediaColumns.RELATIVE_PATH) ?: f.path,
                name = values?.getAsString(MediaStore.MediaColumns.DISPLAY_NAME) ?: f.name,
            )
            return 1
        }
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    private inner class FakeSource : MediaSource {
        var generation = 1L
        override fun currentGeneration() = generation
        override fun listFolders() = emptyList<DeviceFolder>()
        override fun queryFolder(relativePath: String) = media.files.filter { it.value.path == relativePath }.map { (id, f) ->
            MediaRow(id, 0, f.path, f.name, null, MediaKind.Image, f.size, 5_000, 10, id, 6000, 4000, 0, null)
        }
        override fun folderHead(relativePath: String, limit: Int) = queryFolder(relativePath).take(limit)
    }

    private lateinit var media: FakeMedia
    private lateinit var db: LtDatabase
    private lateinit var indexer: MediaIndexer
    private lateinit var mover: PhotoMover
    private val source = FakeSource()
    private lateinit var from: AlbumEntity
    private lateinit var to: AlbumEntity

    @Before
    fun setUp() = runTest {
        media = Robolectric.setupContentProvider(FakeMedia::class.java, MediaStore.AUTHORITY)
        val app = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(app, LtDatabase::class.java).allowMainThreadQueries().build()
        indexer = MediaIndexer(db, source, ExifReader(app.contentResolver))
        mover = PhotoMover(app, db, indexer)
        from = db.albums().get(db.albums().insert(AlbumEntity(bucketId = 1, relativePath = "DCIM/M262/", createdAt = 0)))!!
        to = db.albums().get(db.albums().insert(AlbumEntity(bucketId = 2, relativePath = "Pictures/Archive/", createdAt = 0)))!!
        media.files[1] = File("DCIM/M262/", "L1.DNG", 300)
        media.files[2] = File("DCIM/M262/", "L1.JPG", 100)
        indexer.sync()
    }

    @After
    fun tearDown() = db.close()

    private suspend fun prepared(taken: Set<String> = emptySet()): PhotoMover.Prepared {
        val group = db.photos().allInAlbum(from.id).sortedBy { it.mediaStoreId }
        return PhotoMover.Prepared(to, listOf(group), clashes = 0, foreign = emptyList(), taken = taken)
    }

    private suspend fun dbAlbumOf(mediaStoreId: Long) = db.photos().byMediaStoreIds(listOf(mediaStoreId)).single().albumId

    @Test
    fun 組の_2_つ目で失敗したら_1_つ目を元のフォルダに戻す() = runTest {
        media.failOn = setOf(2)
        val moved = mover.move(prepared(), ConflictPolicy.Skip)

        assertEquals(0, moved)
        assertEquals(File("DCIM/M262/", "L1.DNG", 300), media.files[1])
        assertEquals(File("DCIM/M262/", "L1.JPG", 100), media.files[2])
        assertEquals(from.id, dbAlbumOf(1))
        assertEquals(from.id, dbAlbumOf(2))
        assertEquals("組のまま", 1, db.photos().allInAlbum(from.id).map { it.pairKey }.distinct().size)
    }

    @Test
    fun 番号を付けて移す途中で失敗したら_名前も元に戻す() = runTest {
        media.failOn = setOf(2)
        val moved = mover.move(prepared(taken = setOf("l1.jpg")), ConflictPolicy.KeepBoth)

        assertEquals(0, moved)
        assertEquals(File("DCIM/M262/", "L1.DNG", 300), media.files[1])
        assertEquals("L1.DNG", db.photos().byMediaStoreIds(listOf(1)).single().fileName)
    }

    @Test
    fun 戻すのにも失敗したら_DB_を実際の場所に合わせる() = runTest {
        // 1 回目（L1.DNG を移す）は成功、2 回目（L1.JPG）は失敗、3 回目（L1.DNG を戻す）も失敗
        media.failOn = setOf(2, 3)
        val moved = mover.move(prepared(), ConflictPolicy.Skip)

        assertEquals(0, moved)
        assertEquals("Pictures/Archive/", media.files[1]!!.path)
        assertEquals(to.id, dbAlbumOf(1))
        assertEquals(from.id, dbAlbumOf(2))
    }

    @Test
    fun 失敗がなければ組ごと移す() = runTest {
        val moved = mover.move(prepared(taken = setOf("l1.jpg")), ConflictPolicy.KeepBoth)

        assertEquals(1, moved)
        assertEquals(File("Pictures/Archive/", "L1_2.DNG", 300), media.files[1])
        assertEquals(File("Pictures/Archive/", "L1_2.JPG", 100), media.files[2])
        assertEquals(to.id, dbAlbumOf(1))
        assertEquals(to.id, dbAlbumOf(2))
    }

    @Test
    fun 名前を付けて移しても_タグと編集の設定は付いたまま() = runTest {
        val jpg = db.photos().byMediaStoreIds(listOf(2)).single()
        val tag = (TagRepository(db).create("旅") as TagRepository.CreateResult.Created).id
        TagRepository(db).add(tag, listOf(jpg.id))
        db.editRecipes().put(EditRecipeEntity(2, 1, 1, 0f, -0.5f, -0.5f, 0.5f, 0.5f, null, 0))
        // 移したあとの索引の更新も走らせる（MediaStore の世代が進む）
        source.generation++
        assertEquals(1, mover.move(prepared(taken = setOf("l1.jpg")), ConflictPolicy.KeepBoth))

        val after = db.photos().allInAlbum(to.id).sortedBy { it.mediaStoreId }
        assertEquals(listOf("L1_2.DNG", "L1_2.JPG"), after.map { it.fileName })
        assertEquals("行はそのまま", jpg.id, after.single { it.mediaStoreId == 2L }.id)
        assertEquals(0, db.photos().allInAlbum(from.id).size)
        assertEquals("組の両方に付いたまま", 2, db.tags().linksOf(after.map { it.id }).count { it.tagId == tag })
        assertEquals(1, db.editRecipes().get(2)!!.quarterTurns)
    }

    @Test
    fun 名前が重なるときにスキップすると_移さない() = runTest {
        source.generation++
        assertEquals(0, mover.move(prepared(taken = setOf("l1.dng")), ConflictPolicy.Skip))

        assertEquals(File("DCIM/M262/", "L1.DNG", 300), media.files[1])
        assertEquals(File("DCIM/M262/", "L1.JPG", 100), media.files[2])
        assertEquals(listOf("L1.DNG", "L1.JPG"), db.photos().allInAlbum(from.id).map { it.fileName }.sorted())
        assertEquals(0, db.photos().allInAlbum(to.id).size)
    }

    /**
     * 2026-12-03（利用者が決めた）：DCIM・Pictures の外のアルバムの写真は、Pictures の同じ名前のフォルダにある編集の書き出しも
     * 組のファイルとして一緒に移す（DCIM のアルバムで、組の編集済みを一緒に移すのと同じ。SPEC 4.3.5）
     */
    @Test
    fun 外のアルバムの写真は_Pictures_にある編集の書き出しも一緒に移す() = runTest {
        val outside = db.albums().get(db.albums().insert(AlbumEntity(bucketId = 3, relativePath = "Download/LtC6/", createdAt = 0)))!!
        db.albums().insert(AlbumEntity(bucketId = 4, relativePath = "Pictures/LtC6/", createdAt = 0))
        media.files[3] = File("Download/LtC6/", "C6.JPG", 100)
        media.files[4] = File("Pictures/LtC6/", "C6_edit.JPG", 80)
        source.generation++
        indexer.sync()
        val export = db.photos().byMediaStoreIds(listOf(4)).single()
        mover = PhotoMover(RuntimeEnvironment.getApplication(), db, indexer, exports = { p -> if (p.mediaStoreId == 3L) listOf(export) else emptyList() })
        val photo = db.photos().allInAlbum(outside.id).single()

        val ready = mover.prepare(listOf(photo.id), to)
        assertEquals(listOf(listOf(3L, 4L)), ready.groups.map { g -> g.map { it.mediaStoreId } })
        assertEquals(1, mover.move(ready, ConflictPolicy.Skip))

        assertEquals(File("Pictures/Archive/", "C6.JPG", 100), media.files[3])
        assertEquals(File("Pictures/Archive/", "C6_edit.JPG", 80), media.files[4])
    }

    /** K-9：新しいフォルダに移すとき、端末の確認を断ると 0 枚のアルバムが残っていた。登録は、確認のあとの移し始める直前 */
    @Test
    fun 新しいフォルダは_移し始めるまで登録しない() = runTest {
        val albums = AlbumRepository(db, source, IndexScheduler(RuntimeEnvironment.getApplication(), indexer, backgroundScope) {})
        val dest = albums.newFolder("旅", parent = "Pictures")!!
        val ready = mover.prepare(db.photos().allInAlbum(from.id).filter { it.isPairPrimary }.map { it.id }, dest)
        assertNull("準備だけでは登録しない（ここで断れる）", db.albums().byRelativePath("Pictures/旅/"))

        source.generation++
        assertEquals(1, mover.move(ready, ConflictPolicy.KeepBoth))
        val album = db.albums().byRelativePath("Pictures/旅/")!!
        assertTrue(album.isRegistered)
        assertEquals(listOf(1L, 2L), db.photos().allInAlbum(album.id).map { it.mediaStoreId }.sorted())
    }

    @Test
    fun 写真を_1_枚も移せなければ_新しいフォルダを登録しない() = runTest {
        val dest = AlbumEntity(bucketId = 0, relativePath = "Pictures/旅/", createdAt = 0)
        val ready = mover.prepare(db.photos().allInAlbum(from.id).filter { it.isPairPrimary }.map { it.id }, dest)
        media.failOn = setOf(1)
        assertEquals(0, mover.move(ready, ConflictPolicy.KeepBoth))
        assertEquals("0 枚のアルバムを出さない", emptyList<String>(), db.albums().registered().map { it.relativePath }.filter { it == "Pictures/旅/" })
    }

    /** 移している途中でアプリが終わっても、次の索引の更新で写真が出るように、ファイルを動かす前に登録しておく */
    @Test
    fun ファイルを動かすときには_新しいフォルダが登録されている() = runTest {
        val dest = AlbumEntity(bucketId = 0, relativePath = "Pictures/旅/", createdAt = 0)
        val ready = mover.prepare(db.photos().allInAlbum(from.id).filter { it.isPairPrimary }.map { it.id }, dest)
        var registered: Boolean? = null
        media.onUpdate = { if (registered == null) registered = kotlinx.coroutines.runBlocking { db.albums().byRelativePath("Pictures/旅/")?.isRegistered } }
        mover.move(ready, ConflictPolicy.KeepBoth)
        assertEquals(true, registered)
    }

    @Test
    fun 登録を解除したフォルダの名前なら_移したあとに登録し直す() = runTest {
        db.albums().update(to.copy(isRegistered = false))
        val albums = AlbumRepository(db, source, IndexScheduler(RuntimeEnvironment.getApplication(), indexer, backgroundScope) {})
        val dest = albums.newFolder("archive", parent = "Pictures")!!
        assertEquals("大文字と小文字だけが違う名前も同じフォルダ", to.id, dest.id)
        val ready = mover.prepare(db.photos().allInAlbum(from.id).filter { it.isPairPrimary }.map { it.id }, dest)
        assertFalse(db.albums().get(to.id)!!.isRegistered)
        assertEquals(1, mover.move(ready, ConflictPolicy.KeepBoth))
        assertTrue(db.albums().get(to.id)!!.isRegistered)
        assertEquals(to.id, dbAlbumOf(1))
    }

    @Test
    fun 移す準備のあとに固定した表紙は_移しても外れない() = runTest {
        val ready = prepared()
        // 移す前の確認（端末のダイアログなど）のあいだに、ビューアで表紙を固定した
        val jpg = db.photos().byMediaStoreIds(listOf(2)).single()
        db.photos().setCoverPin(jpg.id, 123L)
        assertEquals(1, mover.move(ready, ConflictPolicy.Skip))

        assertEquals(123L, db.photos().get(jpg.id)!!.coverPinnedAt)
        assertEquals(to.id, dbAlbumOf(2))
    }
}
