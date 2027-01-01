package io.github.lighttable.data

import android.app.Application
import androidx.room.Room
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.media.DeviceFolder
import io.github.lighttable.data.media.MediaAccess
import io.github.lighttable.data.media.MediaIndexer
import io.github.lighttable.data.media.MediaRow
import io.github.lighttable.data.media.IndexScheduler
import io.github.lighttable.data.media.MediaSource
import io.github.lighttable.data.media.ShotLinker
import io.github.lighttable.data.repo.AlbumRepository
import io.github.lighttable.data.repo.PhotoQuery
import io.github.lighttable.data.repo.PhotoRepository
import io.github.lighttable.data.repo.TagRepository
import io.github.lighttable.exif.ExifReader
import io.github.lighttable.exif.ExifReaderVersion
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 索引の作成とリポジトリを、メモリ上の Room と作り物の MediaStore で確かめる */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class IndexerAndRepositoryTest {

    /** 作り物の MediaStore。フォルダごとの行を差し替えて使う */
    private class FakeSource : MediaSource {
        var generation = 1L
        val folders = HashMap<String, MutableList<MediaRow>>()
        /** フォルダを読むたびに呼ぶ（索引の更新の途中で、ほかの書き込みを割り込ませるため） */
        var onQuery: () -> Unit = {}
        override fun currentGeneration() = generation
        override fun listFolders() = folders.map { (p, rows) -> DeviceFolder(p.hashCode().toLong(), p, rows.size, null) }
        override fun queryFolder(relativePath: String): List<MediaRow> {
            onQuery()
            return folders[relativePath].orEmpty().toList()
        }
        override fun queryByIds(ids: Collection<Long>) = folders.values.flatten().filter { it.id in ids }
        override fun folderHead(relativePath: String, limit: Int) = queryFolder(relativePath).take(limit)
        override fun queryFolderIgnoringCase(relativePath: String) = folders.filterKeys { it.equals(relativePath, ignoreCase = true) }.values.flatten()
    }

    private lateinit var db: LtDatabase
    private val source = FakeSource()
    private var clock = 1_000_000L
    private lateinit var indexer: MediaIndexer
    private lateinit var tags: TagRepository
    private lateinit var photos: PhotoRepository

    private fun row(id: Long, path: String, name: String, size: Long = 100, taken: Long = 5_000) = MediaRow(
        id, path.hashCode().toLong(), path, name, null, MediaKind.Image, size, taken, 10, id, 6000, 4000, 0, null,
    )

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(app, LtDatabase::class.java).allowMainThreadQueries().build()
        indexer = MediaIndexer(db, source, ExifReader(app.contentResolver)) { clock }
        tags = TagRepository(db) { clock }
        photos = PhotoRepository(db)
    }

    @After
    fun tearDown() = db.close()

    private suspend fun addAlbum(path: String): Long =
        db.albums().insert(AlbumEntity(bucketId = path.hashCode().toLong(), relativePath = path, createdAt = clock))

    private suspend fun sync() {
        source.generation++
        indexer.sync()
    }

    @Test
    fun RAW_と_JPG_は_1_枚として数え_タグは組の両方に付く() = runTest {
        val m262 = addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.DNG", 300), row(2, "DCIM/M262/", "L1.JPG"), row(3, "DCIM/M262/", "L2.JPG"))
        sync()

        val list = photos.observe(PhotoQuery.Album(m262)).first()
        assertEquals(listOf("L1.JPG", "L2.JPG").sorted(), list.map { it.fileName }.sorted())
        assertEquals(2, db.albums().observeSummaries().first().single().count)

        val kyoto = (tags.create("京都") as TagRepository.CreateResult.Created).id
        tags.add(kyoto, listOf(list.first { it.fileName == "L1.JPG" }.id))
        assertEquals("組の両方に付く", 2, db.tags().linksOf(db.photos().allInAlbum(m262).map { it.id }).size)
        assertEquals("一覧では 1 枚", 1, photos.observe(PhotoQuery.Tag(kyoto)).first().size)
        assertEquals(1, db.tags().observeSummaries().first().single().count)

        assertEquals(TagRepository.CreateResult.Exists(kyoto), tags.create("  京都 "))
        assertEquals(TagRepository.CreateResult.Blank, tags.create("   "))
    }

    @Test
    fun フォルダ間で移動しても_タグを引き継ぐ() = runTest {
        val a = addAlbum("DCIM/M262/")
        val b = addAlbum("Pictures/Archive/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.JPG"))
        source.folders["Pictures/Archive/"] = mutableListOf()
        sync()
        val tag = (tags.create("ベスト") as TagRepository.CreateResult.Created).id
        val before = photos.observe(PhotoQuery.Album(a)).first().single()
        tags.add(tag, listOf(before.id))

        // ほかのアプリで移動された：MediaStore の id が変わり、別のフォルダに現れる
        source.folders["DCIM/M262/"] = mutableListOf()
        source.folders["Pictures/Archive/"] = mutableListOf(row(99, "Pictures/Archive/", "L1.JPG"))
        sync()

        val after = photos.observe(PhotoQuery.Album(b)).first().single()
        assertEquals("同じ行を使う", before.id, after.id)
        assertEquals(99L, after.mediaStoreId)
        assertEquals(listOf(tag), db.tags().tagIdsOf(after.id))
        assertEquals(0, photos.observe(PhotoQuery.Album(a)).first().size)
    }

    @Test
    fun 組の相方が消えた行なら_タグの付け外しをしない() = runTest {
        val a = addAlbum("DCIM/M262/")
        // RAW・JPG・編集の書き出しの 3 つで 1 枚
        source.folders["DCIM/M262/"] = mutableListOf(
            row(1, "DCIM/M262/", "L1.DNG", 300), row(2, "DCIM/M262/", "L1.JPG"), row(3, "DCIM/M262/", "L1_edit.JPG", 80),
        )
        sync()
        val kept = (tags.create("残す") as TagRepository.CreateResult.Created).id
        tags.add(kept, listOf(photos.observe(PhotoQuery.Album(a)).first().single().id))

        // 編集の書き出しだけがほかのアプリで消された。消えた行は組の印を持ったまま残り、RAW と JPG は組のまま
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.DNG", 300), row(2, "DCIM/M262/", "L1.JPG"))
        sync()
        val cover = photos.observe(PhotoQuery.Album(a)).first().single()
        val edit = db.photos().allInAlbum(a).single { it.fileName == "L1_edit.JPG" }
        assertNotNull(edit.missingSince)
        assertEquals("消えた行も、組の印は同じ（相方として引かれる）", cover.pairKey, edit.pairKey)
        val all = db.photos().allInAlbum(a).map { it.id }

        // 付けるとき：消えた行には付けない（あとで別のファイルに付け替わったとき、タグを持ち込まないように）
        val added = (tags.create("足す") as TagRepository.CreateResult.Created).id
        tags.add(added, listOf(cover.id))
        assertEquals(listOf("L1.DNG", "L1.JPG"), linkedNames(added, all))

        // 外すとき：消えた行の分は触らない（消える前に付いていたまま）
        tags.remove(kept, listOf(cover.id))
        assertEquals(listOf("L1_edit.JPG"), linkedNames(kept, all))
    }

    private suspend fun linkedNames(tagId: Long, photoIds: List<Long>): List<String> =
        db.tags().linksOf(photoIds).filter { it.tagId == tagId }.mapNotNull { db.photos().get(it.photoId)?.fileName }.sorted()

    @Test
    fun 消えた行は_30_日残してから消す() = runTest {
        val a = addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.JPG"))
        sync()
        source.folders["DCIM/M262/"] = mutableListOf()
        sync()
        val gone = db.photos().allInAlbum(a).single()
        assertEquals(clock, gone.missingSince)
        assertEquals(0, photos.observe(PhotoQuery.Album(a)).first().size)

        clock += MediaIndexer.KEEP_MISSING_MS + 1
        sync()
        assertNull(db.photos().get(gone.id))
    }

    @Test
    fun 世代が変わっていなければ読みに行かない() = runTest {
        addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.JPG"))
        sync()
        source.folders["DCIM/M262/"]!!.add(row(2, "DCIM/M262/", "L2.JPG"))
        assertEquals(0, indexer.sync().albums)
        source.generation++
        assertEquals(1, indexer.sync().inserted)
    }

    /** 別のアプリでフォルダを移した（MediaStore の id はそのままで、場所と bucket だけが変わる） */
    private fun moveFiles(from: String, to: String, ids: Set<Long>? = null) {
        val moving = source.folders[from].orEmpty().filter { ids == null || it.id in ids }
        source.folders[from] = source.folders[from].orEmpty().filterNot { it in moving }.toMutableList()
        source.folders.getOrPut(to) { mutableListOf() } += moving.map { it.copy(relativePath = to, bucketId = to.hashCode().toLong(), generation = it.generation + 1) }
    }

    /**
     * C-17：大文字と小文字だけが違う綴りで登録したフォルダ（端末のフォルダは区別しないので 1 つしかない）は、
     * 端末の綴りに付け替えて写真を出す。前は完全一致で引いていて、0 枚のままだった
     */
    @Test
    fun 大文字と小文字だけが違う綴りで登録したフォルダは端末の綴りに付け替える() = runTest {
        val id = addAlbum("Pictures/LtCase/")
        source.folders["Pictures/ltcase/"] = mutableListOf(row(1, "Pictures/ltcase/", "A.JPG"))

        sync()

        assertEquals("Pictures/ltcase/", db.albums().get(id)!!.relativePath)
        assertEquals(1, db.photos().allInAlbum(id).size)
    }

    /** C-17：登録の照合も大文字と小文字を区別しない。端末の綴りのフォルダを登録すると、違う綴りの前の行を使い、綴りを端末に合わせる */
    @Test
    fun 大文字と小文字だけが違う綴りのアルバムがあれば登録はそれを使う() = runTest {
        val id = addAlbum("Pictures/LtCase/")
        db.albums().update(db.albums().get(id)!!.copy(isRegistered = false))
        val albums = AlbumRepository(db, source, IndexScheduler(RuntimeEnvironment.getApplication(), indexer, CoroutineScope(Job()))) { clock }

        val registered = albums.register(DeviceFolder(1, "Pictures/ltcase/", 1, null))

        assertEquals(id, registered)
        assertEquals("Pictures/ltcase/", db.albums().get(id)!!.relativePath)
        assertTrue(db.albums().get(id)!!.isRegistered)
    }

    @Test
    fun 別のアプリで登録フォルダの名前を変えたら_アルバムを新しい場所に付け替えてタグを残す() = runTest {
        val a = addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.JPG"), row(2, "DCIM/M262/", "L2.JPG"))
        sync()
        val tag = (tags.create("家族") as TagRepository.CreateResult.Created).id
        val before = photos.observe(PhotoQuery.Album(a)).first()
        tags.add(tag, before.map { it.id })

        moveFiles("DCIM/M262/", "DCIM/Leica/")
        source.folders.remove("DCIM/M262/")
        sync()

        val album = db.albums().get(a)!!
        assertEquals("DCIM/Leica/", album.relativePath)
        assertEquals("DCIM/Leica/".hashCode().toLong(), album.bucketId)
        assertNull("表示名を付けていなければ、新しいフォルダ名で出る", album.displayName)
        val after = photos.observe(PhotoQuery.Album(a)).first()
        assertEquals(before.map { it.id }.sorted(), after.map { it.id }.sorted())
        assertTrue(db.photos().allInAlbum(a).all { it.missingSince == null })
        assertEquals(2, photos.observe(PhotoQuery.Tag(tag)).first().size)
    }

    @Test
    fun 一部だけ移したときは_アルバムの場所を変えない() = runTest {
        val a = addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.JPG"), row(2, "DCIM/M262/", "L2.JPG"), row(3, "DCIM/M262/", "L3.JPG"))
        sync()

        // 1 枚だけ別のフォルダへ。元のフォルダには写真が残る
        moveFiles("DCIM/M262/", "DCIM/Other/", setOf(1))
        sync()
        assertEquals("DCIM/M262/", db.albums().get(a)!!.relativePath)

        // 残りを 2 つのフォルダに分けて移した（元のフォルダは空）
        moveFiles("DCIM/M262/", "DCIM/Other/", setOf(2))
        moveFiles("DCIM/M262/", "DCIM/Third/", setOf(3))
        sync()
        assertEquals("DCIM/M262/", db.albums().get(a)!!.relativePath)
        assertTrue(db.photos().allInAlbum(a).all { it.missingSince != null })
    }

    @Test
    fun 登録済みのフォルダへまるごと移したときは_写真をそのアルバムへ付け替える() = runTest {
        val a = addAlbum("DCIM/M262/")
        val b = addAlbum("Pictures/Archive/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.JPG"))
        source.folders["Pictures/Archive/"] = mutableListOf(row(5, "Pictures/Archive/", "A1.JPG"))
        sync()
        val tag = (tags.create("家族") as TagRepository.CreateResult.Created).id
        val photo = photos.observe(PhotoQuery.Album(a)).first().single()
        tags.add(tag, listOf(photo.id))

        moveFiles("DCIM/M262/", "Pictures/Archive/")
        sync()

        assertEquals("DCIM/M262/", db.albums().get(a)!!.relativePath)
        assertEquals("Pictures/Archive/", db.albums().get(b)!!.relativePath)
        assertEquals(listOf("A1.JPG", "L1.JPG"), names(photos.observe(PhotoQuery.Album(b)).first()))
        assertEquals("行はそのまま", b, db.photos().get(photo.id)!!.albumId)
        assertEquals(listOf(tag), db.tags().tagIdsOf(photo.id))
    }

    @Test
    fun 前に登録を解除したフォルダは_登録し直しても新しく作っても_同じアルバムに戻りタグも戻る() = runTest {
        val albums = AlbumRepository(db, source, IndexScheduler(RuntimeEnvironment.getApplication(), indexer, CoroutineScope(Job()))) { clock }
        val a = addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.JPG"))
        sync()
        val tag = (tags.create("家族") as TagRepository.CreateResult.Created).id
        tags.add(tag, listOf(photos.observe(PhotoQuery.Album(a)).first().single().id))

        // 「フォルダを表示」で外してから、選び直した（MediaStore の bucket が変わっていれば合わせ、読み直させる）
        albums.unregister(a)
        assertEquals(a, albums.register(DeviceFolder(99, "DCIM/M262/", 1, null)))
        val back = db.albums().get(a)!!
        assertTrue(back.isRegistered)
        assertEquals(99L, back.bucketId)
        assertEquals(0L, back.indexedGeneration)
        assertEquals(1, photos.observe(PhotoQuery.Tag(tag)).first().size)

        // 同じ名前の新しいフォルダを作ったとき（取り込み先・移し先）も、前のアルバムを戻す
        val p = albums.createFolder("Archive", parent = "Pictures")!!
        albums.unregister(p)
        assertEquals(p, albums.createFolder(" Archive ", parent = "Pictures"))
        assertTrue(db.albums().get(p)!!.isRegistered)
        assertEquals(2, db.albums().registered().size)
    }

    @Test
    fun 索引の更新中に変えた表示名と登録の解除は_更新の終わりに戻らない() = runTest {
        val a = addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.JPG"))
        // 更新がアルバムの行を読んだあと、書き終える前に、利用者が名前を変えて登録を解除した
        source.onQuery = { db.openHelper.writableDatabase.execSQL("UPDATE album SET displayName = '旅', isRegistered = 0 WHERE id = $a") }
        sync()

        val album = db.albums().get(a)!!
        assertEquals("旅", album.displayName)
        assertFalse(album.isRegistered)
        assertEquals("世代は書く", source.generation, album.indexedGeneration)
    }

    @Test
    fun 選んだ写真だけの許可では_索引を更新しない() = runTest {
        var access = MediaAccess.Full
        val limited = MediaIndexer(db, source, ExifReader(RuntimeEnvironment.getApplication().contentResolver), access = { access }) { clock }
        val a = addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.JPG"), row(2, "DCIM/M262/", "L2.JPG"))
        source.generation++
        limited.sync()

        // 選んだ写真（L1）しか MediaStore に見えない。取り込みや移す操作のあとの更新でも、見えない L2 を消えた扱いにしない
        access = MediaAccess.Partial
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.JPG"))
        source.generation++
        assertEquals(0, limited.sync().albums)
        assertTrue(db.photos().allInAlbum(a).all { it.missingSince == null })

        // すべての許可に戻すと、世代が変わっていなくても読み直す（止めていたあいだの分）
        access = MediaAccess.Full
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.JPG"), row(2, "DCIM/M262/", "L2.JPG"), row(3, "DCIM/M262/", "L3.JPG"))
        assertEquals(1, limited.sync().inserted)
    }

    @Test
    fun 登録を解除したアルバムは一覧に出ないが_タグは残る() = runTest {
        val a = addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.JPG"))
        sync()
        val tag = (tags.create("家族") as TagRepository.CreateResult.Created).id
        tags.add(tag, listOf(photos.observe(PhotoQuery.Album(a)).first().single().id))

        db.albums().update(db.albums().get(a)!!.copy(isRegistered = false))
        assertEquals(0, db.albums().observeSummaries().first().size)
        assertEquals(0, photos.observe(PhotoQuery.Tag(tag)).first().size)

        db.albums().update(db.albums().get(a)!!.copy(isRegistered = true))
        assertEquals(1, photos.observe(PhotoQuery.Tag(tag)).first().size)
    }

    @Test
    fun 編集の書き出しは元の写真の表紙になり_タグを引き継ぐ() = runTest {
        val m262 = addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.DNG", 300), row(2, "DCIM/M262/", "L1.JPG"))
        sync()
        val kyoto = (tags.create("京都") as TagRepository.CreateResult.Created).id
        tags.add(kyoto, listOf(photos.observe(PhotoQuery.Album(m262)).first().single().id))

        source.folders["DCIM/M262/"]!!.add(row(3, "DCIM/M262/", "L1_edit.JPG", 80))
        sync()

        val list = photos.observe(PhotoQuery.Album(m262)).first()
        assertEquals("一覧では 1 枚のまま、表紙は編集の書き出し", listOf("L1_edit.JPG"), list.map { it.fileName })
        assertEquals("編集の書き出しにもタグが付く", listOf("京都"), db.tags().observeOfPhoto(list.single().id).first().map { it.name })
        assertEquals(3, photos.members(list.single()).size)
    }

    @Test
    fun 地図には位置のある代表だけを出し_場所の範囲は境目の写真も含む() = runTest {
        val a = addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(
            row(1, "DCIM/M262/", "L1.DNG", 300), row(2, "DCIM/M262/", "L1.JPG"),
            row(3, "DCIM/M262/", "L2.JPG"), row(4, "DCIM/M262/", "L3.JPG"),
        )
        sync()
        val all = db.photos().allInAlbum(a).associateBy { it.fileName }
        suspend fun place(name: String, lat: Double, lon: Double) {
            val p = all.getValue(name)
            db.photos().updateExif(p.id, p.dateModified, null, null, null, null, null, null, null, null, null, null, 4, latitude = lat, longitude = lon)
        }
        place("L1.DNG", 35.0, 139.0)
        place("L1.JPG", 35.0, 139.0)
        place("L2.JPG", 35.5, 139.5)
        // L3 は位置なし
        val mapped = photos.observeMapped().first()
        assertEquals(listOf("L1.JPG", "L2.JPG"), mapped.map { it.fileName }.sorted())

        val bounds = io.github.lighttable.geo.PlaceBounds.around(mapped.map { it.latitude!! to it.longitude!! })!!
        assertEquals(2, photos.observe(PhotoQuery.Place(io.github.lighttable.geo.PlaceRange(bounds))).first().size)
        // ほかのしるしに入っている写真は除く（K-13）
        val other = mapped.first().id
        assertEquals(mapped.map { it.id } - other, photos.observe(PhotoQuery.Place(io.github.lighttable.geo.PlaceRange(bounds, setOf(other)))).first().map { it.id })
        val onlyFirst = io.github.lighttable.geo.PlaceBounds(35.0, 139.0, 35.0, 139.0)
        assertEquals(listOf("L1.JPG"), photos.observe(PhotoQuery.Place(io.github.lighttable.geo.PlaceRange(onlyFirst))).first().map { it.fileName })
        assertEquals(0, photos.observe(PhotoQuery.Place(io.github.lighttable.geo.PlaceRange.NOWHERE)).first().size)
    }

    @Test
    fun 位置を読む許可が増えたら_位置のない写真だけ読み直す() = runTest {
        var canRead = false
        val mark = MediaIndexer.LocationReadMark.InMemory(readable = false)
        val app = RuntimeEnvironment.getApplication()
        val indexer = MediaIndexer(db, source, ExifReader(app.contentResolver) { canRead }, mark) { clock }
        val a = addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.JPG"), row(2, "DCIM/M262/", "L2.JPG"), row(3, "DCIM/M262/", "L3.JPG"))
        source.generation++
        indexer.sync()
        assertEquals("許可がないまま、全部を 1 回読む", 3, indexer.readExif())
        assertEquals("許可が変わらなければ、読み直さない", 0, indexer.readExif())
        val l1 = db.photos().allInAlbum(a).first { it.fileName == "L1.JPG" }
        db.photos().updateExif(l1.id, l1.dateModified, null, null, null, null, null, null, null, null, null, null, ExifReaderVersion, latitude = 35.0, longitude = 139.0)

        canRead = true
        assertEquals("許可されたら、位置のない 2 枚を読み直す", 2, indexer.readExif())
        assertTrue(mark.readable)
        assertEquals("読み直しは 1 回だけ", 0, indexer.readExif())

        canRead = false
        assertEquals("許可を取り消しても、読み直さない", 0, indexer.readExif())
        assertFalse(mark.readable)
    }

    // 別のフォルダにある同じショット（Lightroom などで現像して書き出した JPEG と元の写真。SPEC 3.4）

    private val leica = "LEICA M (Typ 262)"
    private val shotTime = 1_790_000_000_000L

    /** Exif を読んだことにする（ExifReader は作り物の MediaStore を読めないので、値を直に書く） */
    private suspend fun exif(
        name: String, uid: String? = "4F1E2C3A", camera: String = leica, taken: Long = shotTime,
        sourceName: String? = null, made: Long? = null,
        /** カメラの時計の時刻（時差なし）。渡さなければ、taken を東京の時計で読んだもの */
        clock: Long = tokyoClock(taken),
    ) {
        val p = db.photos().byMediaStoreIds(source.folders.values.flatten().filter { it.fileName == name }.map { it.id }).single()
        db.photos().updateExif(
            p.id, p.dateModified, null, null, camera, null, null, null, null, null, taken, null, ExifReaderVersion, imageUniqueId = uid,
            sourceName = sourceName, madeAt = made, takenClock = clock,
        )
    }

    private fun tokyoClock(at: Long) =
        java.time.Instant.ofEpochMilli(at).atZone(ZoneId.of("Asia/Tokyo")).toLocalDateTime().toEpochSecond(java.time.ZoneOffset.UTC) * 1000

    /** 書き出した日時（撮った日時の 20 日後） */
    private val exportTime = shotTime + 20L * 24 * 60 * 60 * 1000

    private fun shotLinker() = ShotLinker(db, now = { clock })

    @Test
    fun 時差のない写真は_端末の時刻帯が変わっても_束ねと鍵が変わらない() = runTest {
        // 元の写真は旅行先（パリ）で、現像の書き出しは帰ってから（東京）索引に入った。どちらも時差なしで、時計の時刻は同じ（E-3）
        addAlbum("DCIM/M262/")
        addAlbum("Pictures/Lightroom/")
        source.folders["DCIM/M262/"] = mutableListOf(rowAt(1, "DCIM/M262/", "L1.JPG", 10))
        source.folders["Pictures/Lightroom/"] = mutableListOf(rowAt(2, "Pictures/Lightroom/", "L1.jpg", 50))
        sync()
        val paris = java.time.Instant.ofEpochMilli(tokyoClock(shotTime)).atZone(java.time.ZoneOffset.UTC).toLocalDateTime()
            .atZone(ZoneId.of("Europe/Paris")).toInstant().toEpochMilli()
        exif("L1.JPG", taken = paris, clock = tokyoClock(shotTime))
        exif("L1.jpg", sourceName = "L1.JPG", made = exportTime)
        shotLinker().relink()
        val keys = db.photos().inShots().map { it.shotKey }
        assertEquals(2, keys.size)
        assertEquals(1, keys.toSet().size)
        assertEquals("束ね直しても書き換える行はない", 0, shotLinker().relink())
    }

    @Test
    fun Exif_に撮影日時がない写真は一覧の最後にまとめ_索引の更新でも埋めない() = runTest {
        val a = addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(
            row(1, "DCIM/M262/", "L1.JPG", taken = 5_000), row(2, "DCIM/M262/", "SHOT.PNG", taken = 9_000), row(3, "DCIM/M262/", "L3.JPG", taken = 7_000),
        )
        sync()
        // Exif を読んだ：SHOT.PNG には撮影日時がない（MediaStore の撮影日時は、ほかのアプリが入れた値）
        val shot = db.photos().allInAlbum(a).single { it.fileName == "SHOT.PNG" }
        db.photos().updateExif(shot.id, shot.dateModified, null, null, null, null, null, null, null, null, null, null, ExifReaderVersion)
        assertEquals(listOf("L3.JPG", "L1.JPG", "SHOT.PNG"), photos.observe(PhotoQuery.Album(a)).first().map { it.fileName })
        // 名前が変わって索引を更新しても、MediaStore の撮影日時で埋めない
        source.folders["DCIM/M262/"]!![1] = row(2, "DCIM/M262/", "SHOT2.PNG", taken = 9_000).copy(generation = 99)
        sync()
        assertEquals(listOf("L3.JPG", "L1.JPG", "SHOT2.PNG"), photos.observe(PhotoQuery.Album(a)).first().map { it.fileName })
        assertNull(db.photos().allInAlbum(a).single { it.fileName == "SHOT2.PNG" }.takenAt)
    }

    private fun rowAt(id: Long, path: String, name: String, modified: Long, size: Long = 100) =
        row(id, path, name, size).copy(dateModified = modified)

    private fun names(list: List<io.github.lighttable.data.db.PhotoEntity>) = list.map { it.fileName }.sorted()

    @Test
    fun 別のフォルダの現像の書き出しは_カメラとタグの一覧で_1_枚に束ね_アルバムの一覧には両方出る() = runTest {
        val m262 = addAlbum("DCIM/M262/")
        val lr = addAlbum("Pictures/Lightroom/")
        source.folders["DCIM/M262/"] = mutableListOf(rowAt(1, "DCIM/M262/", "L1.DNG", 10, 300), rowAt(2, "DCIM/M262/", "L1.JPG", 10))
        source.folders["Pictures/Lightroom/"] = mutableListOf(rowAt(3, "Pictures/Lightroom/", "L1-2.jpg", 50))
        sync()
        exif("L1.DNG")
        exif("L1.JPG")
        exif("L1-2.jpg", sourceName = "L1.DNG", made = exportTime)
        shotLinker().relink()

        assertEquals("カメラの一覧には表紙（現像の書き出し）だけ", listOf("L1-2.jpg"), names(photos.observe(PhotoQuery.Camera(leica)).first()))
        assertEquals(1, db.photos().observeCameraSummaries().first().single { it.cameraKey == leica }.count)
        assertEquals(listOf("L1.JPG"), names(photos.observe(PhotoQuery.Album(m262)).first()))
        assertEquals(listOf("L1-2.jpg"), names(photos.observe(PhotoQuery.Album(lr)).first()))

        // タグはショットの全ファイルに付き、タグの一覧でも 1 枚
        val cover = photos.observe(PhotoQuery.Camera(leica)).first().single()
        val kyoto = (tags.create("京都") as TagRepository.CreateResult.Created).id
        tags.add(kyoto, listOf(cover.id))
        val all = db.photos().allInAlbum(m262).map { it.id } + db.photos().allInAlbum(lr).map { it.id }
        assertEquals(listOf("L1-2.jpg", "L1.DNG", "L1.JPG"), linkedNames(kyoto, all))
        assertEquals(1, photos.observe(PhotoQuery.Tag(kyoto)).first().size)
        assertEquals(1, db.tags().observeSummaries().first().single().count)

        // 版：現像の書き出しの組（新しい）→ 元の写真の組
        assertEquals(listOf(listOf("L1-2.jpg"), listOf("L1.DNG", "L1.JPG")), photos.shotGroups(cover).map { g -> g.map { it.fileName }.sorted() })

        // 外すときもショットの全ファイルから
        tags.remove(kyoto, listOf(photos.observe(PhotoQuery.Album(m262)).first().single().id))
        assertEquals(emptyList<String>(), linkedNames(kyoto, all))
    }

    @Test
    fun 自分のタグを持つ写真が後からショットに入ると_そのタグもショットのほかの写真に写る() = runTest {
        val m262 = addAlbum("DCIM/M262/")
        val lr = addAlbum("Pictures/Lightroom/")
        source.folders["DCIM/M262/"] = mutableListOf(rowAt(1, "DCIM/M262/", "L1.DNG", 10, 300), rowAt(2, "DCIM/M262/", "L1.JPG", 10))
        source.folders["Pictures/Lightroom/"] = mutableListOf(rowAt(3, "Pictures/Lightroom/", "L1-2.jpg", 50))
        sync()
        exif("L1.DNG")
        exif("L1.JPG")
        exif("L1-2.jpg", sourceName = "L1.DNG", made = exportTime)
        val linker = shotLinker()
        linker.relink()
        val kyoto = (tags.create("京都") as TagRepository.CreateResult.Created).id
        tags.add(kyoto, listOf(photos.observe(PhotoQuery.Camera(leica)).first().single().id))

        // もう一度書き出した。束ねる前に（Exif を読む前に）、その書き出しに別のタグを付けた
        source.folders["Pictures/Lightroom/"]!!.add(rowAt(4, "Pictures/Lightroom/", "L1-3.jpg", 60))
        sync()
        val night = (tags.create("夜") as TagRepository.CreateResult.Created).id
        tags.add(night, listOf(db.photos().allInAlbum(lr).single { it.fileName == "L1-3.jpg" }.id))
        exif("L1-3.jpg", sourceName = "L1.DNG", made = exportTime + 60 * 60 * 1000)
        linker.relink()

        val all = db.photos().allInAlbum(m262).map { it.id } + db.photos().allInAlbum(lr).map { it.id }
        assertEquals("新しい書き出しにショットのタグ", listOf("L1-2.jpg", "L1-3.jpg", "L1.DNG", "L1.JPG"), linkedNames(kyoto, all))
        assertEquals("ショットのほかの写真（組の両方も）に、新しい書き出しのタグ", listOf("L1-2.jpg", "L1-3.jpg", "L1.DNG", "L1.JPG"), linkedNames(night, all))
        assertEquals(1, photos.observe(PhotoQuery.Tag(night)).first().size)
    }

    @Test
    fun ImageUniqueID_が違えば束ねない() = runTest {
        addAlbum("DCIM/M262/")
        addAlbum("Pictures/Lightroom/")
        source.folders["DCIM/M262/"] = mutableListOf(rowAt(1, "DCIM/M262/", "L1.JPG", 10))
        source.folders["Pictures/Lightroom/"] = mutableListOf(rowAt(2, "Pictures/Lightroom/", "L1-2.jpg", 50))
        sync()
        exif("L1.JPG", uid = "A")
        exif("L1-2.jpg", uid = "B")
        shotLinker().relink()
        assertEquals(2, photos.observe(PhotoQuery.Camera(leica)).first().size)
    }

    @Test
    fun 後から束ねた現像の書き出しに元の写真のタグがそろい_表紙のアルバムの登録を解除すると元の写真が戻る() = runTest {
        val m262 = addAlbum("DCIM/M262/")
        val lr = addAlbum("Pictures/Lightroom/")
        source.folders["DCIM/M262/"] = mutableListOf(rowAt(1, "DCIM/M262/", "L1.DNG", 10, 300), rowAt(2, "DCIM/M262/", "L1.JPG", 10))
        source.folders["Pictures/Lightroom/"] = mutableListOf()
        sync()
        exif("L1.DNG")
        exif("L1.JPG")
        val linker = shotLinker()
        linker.relink()
        val original = photos.observe(PhotoQuery.Camera(leica)).first().single()
        val kyoto = (tags.create("京都") as TagRepository.CreateResult.Created).id
        tags.add(kyoto, listOf(original.id))

        // 現像して別のフォルダに書き出した
        source.folders["Pictures/Lightroom/"] = mutableListOf(rowAt(3, "Pictures/Lightroom/", "L1-2.jpg", 50))
        sync()
        exif("L1-2.jpg", sourceName = "L1.DNG", made = exportTime)
        linker.relink()
        val developed = photos.observe(PhotoQuery.Camera(leica)).first().single()
        assertEquals("L1-2.jpg", developed.fileName)
        assertEquals("元の写真のタグがそろう", listOf("京都"), db.tags().observeOfPhoto(developed.id).first().map { it.name })
        assertEquals(1, photos.observe(PhotoQuery.Tag(kyoto)).first().size)

        // 表紙のアルバムの登録を解除すると、元の写真がカメラの一覧に戻る
        val albums = AlbumRepository(db, source, IndexScheduler(RuntimeEnvironment.getApplication(), indexer, CoroutineScope(Job())), linker) { clock }
        albums.unregister(lr)
        assertEquals(listOf("L1.JPG"), names(photos.observe(PhotoQuery.Camera(leica)).first()))
        assertEquals(listOf("L1.JPG"), names(photos.observe(PhotoQuery.Tag(kyoto)).first()))
        assertNull(db.photos().get(original.id)!!.shotKey)
        assertEquals(1, photos.observe(PhotoQuery.Album(m262)).first().size)
    }

    @Test
    fun 表紙を固定すると同じショットのほかの固定が消え_索引の更新や束ね直しでも残り_やめると自動に戻る() = runTest {
        val m262 = addAlbum("DCIM/M262/")
        val lr = addAlbum("Pictures/Lightroom/")
        source.folders["DCIM/M262/"] = mutableListOf(rowAt(1, "DCIM/M262/", "L1.DNG", 10, 300), rowAt(2, "DCIM/M262/", "L1.JPG", 10))
        source.folders["Pictures/Lightroom/"] = mutableListOf(rowAt(3, "Pictures/Lightroom/", "L1.jpg", 50), rowAt(4, "Pictures/Lightroom/", "L1 (1).jpg", 60))
        sync()
        exif("L1.DNG")
        exif("L1.JPG")
        exif("L1.jpg", sourceName = "L1.DNG", made = exportTime)
        exif("L1 (1).jpg", sourceName = "L1.DNG", made = exportTime + 60 * 60 * 1000)
        val linker = shotLinker()
        linker.relink()
        val repo = PhotoRepository(db, linker) { clock }
        suspend fun cover() = names(repo.observe(PhotoQuery.Camera(leica)).first())
        suspend fun pinned() = (db.photos().allInAlbum(m262) + db.photos().allInAlbum(lr)).filter { it.coverPinnedAt != null }.map { it.fileName }.sorted()
        assertEquals("固定がなければ、作られた日時のいちばん新しい書き出し", listOf("L1 (1).jpg"), cover())

        // 元の写真の組（代表は JPG）を固定する
        val original = db.photos().allInAlbum(m262).single { it.fileName == "L1.JPG" }
        assertEquals(original.id, repo.setCoverPinned(original.id, true))
        assertEquals(listOf("L1.JPG"), cover())

        // 古い書き出しを固定すると、元の写真の固定は消える
        clock += 1_000
        val older = db.photos().allInAlbum(lr).single { it.fileName == "L1.jpg" }
        repo.setCoverPinned(older.id, true)
        assertEquals(listOf("L1.jpg"), pinned())
        assertEquals(listOf("L1.jpg"), cover())

        // 索引の更新と束ね直しでは消えない
        sync()
        linker.relink()
        assertEquals(listOf("L1.jpg"), pinned())
        assertEquals(listOf("L1.jpg"), cover())

        // 固定をやめると、作られた日時のいちばん新しいものに戻る
        repo.setCoverPinned(older.id, false)
        assertEquals(emptyList<String>(), pinned())
        assertEquals(listOf("L1 (1).jpg"), cover())
    }
}
