package io.github.lighttable.data.media

import android.app.Application
import androidx.room.Room
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.EditRecipeEntity
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.data.repo.TagRepository
import io.github.lighttable.exif.ExifReader
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * MediaStore の id が振り直されたとき（機種変更の復元、端末のメディアの索引の作り直し）に、
 * タグと編集の設定がファイル名の合う写真に残るか（docs/ideas/04-plan.md A1）
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class IndexIdReuseTest {

    private class FakeSource : MediaSource {
        var generation = 1L
        val folders = HashMap<String, MutableList<MediaRow>>()
        override fun currentGeneration() = generation
        override fun listFolders() = folders.map { (p, rows) -> DeviceFolder(p.hashCode().toLong(), p, rows.size, null) }
        override fun queryFolder(relativePath: String) = folders[relativePath].orEmpty().toList()
        override fun folderHead(relativePath: String, limit: Int) = queryFolder(relativePath).take(limit)
    }

    private lateinit var db: LtDatabase
    private val source = FakeSource()
    private var clock = 1_000_000L
    private lateinit var indexer: MediaIndexer
    private lateinit var tags: TagRepository

    private fun row(id: Long, path: String, name: String, size: Long, taken: Long? = 5_000, modified: Long = 10) = MediaRow(
        id, path.hashCode().toLong(), path, name, null, MediaKind.Image, size, taken, modified, id, 6000, 4000, 0, null,
    )

    /** Exif を読んだことにする（撮影日時だけ） */
    private suspend fun exifTaken(p: PhotoEntity, takenAt: Long) =
        db.photos().updateExif(p.id, p.dateModified, null, null, null, null, null, null, null, null, takenAt, null, 1)

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(app, LtDatabase::class.java).allowMainThreadQueries().build()
        indexer = MediaIndexer(db, source, ExifReader(app.contentResolver)) { clock }
        tags = TagRepository(db) { clock }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun addAlbum(path: String, position: Int = 0): Long =
        db.albums().insert(AlbumEntity(bucketId = path.hashCode().toLong(), relativePath = path, createdAt = clock, position = position))

    private suspend fun sync() {
        source.generation++
        indexer.sync()
    }

    /** 今 MediaStore にある（消えていない）行のうち、名前の合うもの */
    private suspend fun present(name: String): PhotoEntity =
        db.photos().byMediaStoreIds(source.folders.values.flatten().map { it.id }).single { it.fileName == name && it.missingSince == null }

    private suspend fun tagNames(p: PhotoEntity): List<String> =
        db.tags().tagIdsOf(p.id).map { db.tags().get(it)!!.name }.sorted()

    private suspend fun tag(name: String, vararg photos: PhotoEntity): Long {
        val id = (tags.create(name) as TagRepository.CreateResult.Created).id
        tags.add(id, photos.map { it.id })
        return id
    }

    @Test
    fun アルバムの中で_id_が入れ替わっても_タグはファイル名の合う写真に残る() = runTest {
        addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "A.JPG", 100), row(2, "DCIM/M262/", "B.JPG", 200))
        sync()
        tag("京都", present("A.JPG"))
        tag("海", present("B.JPG"))

        // A の id を B が、B の id を A が持つ
        source.folders["DCIM/M262/"] = mutableListOf(row(2, "DCIM/M262/", "A.JPG", 100), row(1, "DCIM/M262/", "B.JPG", 200))
        sync()

        assertEquals(listOf("京都"), tagNames(present("A.JPG")))
        assertEquals(listOf("海"), tagNames(present("B.JPG")))
        assertEquals(2L, present("A.JPG").mediaStoreId)
    }

    @Test
    fun 別のアルバムとの間で_id_が入れ替わっても_タグはファイル名の合う写真に残る() = runTest {
        addAlbum("DCIM/M262/")
        addAlbum("Pictures/Archive/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "A.JPG", 100))
        source.folders["Pictures/Archive/"] = mutableListOf(row(2, "Pictures/Archive/", "B.JPG", 200))
        sync()
        tag("京都", present("A.JPG"))
        tag("海", present("B.JPG"))

        source.folders["DCIM/M262/"] = mutableListOf(row(2, "DCIM/M262/", "A.JPG", 100))
        source.folders["Pictures/Archive/"] = mutableListOf(row(1, "Pictures/Archive/", "B.JPG", 200))
        sync()

        assertEquals(listOf("京都"), tagNames(present("A.JPG")))
        assertEquals(listOf("海"), tagNames(present("B.JPG")))
    }

    @Test
    fun 消えたファイルの_id_を別のファイルが使っても_タグは移らない() = runTest {
        addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "A.JPG", 100))
        sync()
        val a = present("A.JPG")
        tag("京都", a)

        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "C.JPG", 300))
        sync()

        assertEquals(emptyList<String>(), tagNames(present("C.JPG")))
        val gone = db.photos().get(a.id)!!
        assertNotNull("A の行は消えた行として残る（30 日のあいだ付け替えを待つ）", gone.missingSince)
        assertEquals(listOf("京都"), tagNames(gone))

        // あとで A が別の id で戻ってきたら、元の行に付け替わる
        source.folders["DCIM/M262/"]!!.add(row(7, "DCIM/M262/", "A.JPG", 100))
        sync()
        assertEquals(a.id, present("A.JPG").id)
        assertEquals(listOf("京都"), tagNames(present("A.JPG")))
    }

    @Test
    fun 登録を解除したアルバムから同じ_id_のまま移ってきても_索引の更新が止まらない() = runTest {
        val a = addAlbum("DCIM/M262/")
        addAlbum("Pictures/Archive/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "A.JPG", 100))
        source.folders["Pictures/Archive/"] = mutableListOf()
        sync()
        val before = present("A.JPG")
        tag("京都", before)
        db.albums().update(db.albums().get(a)!!.copy(isRegistered = false))

        // ほかのアプリで、登録中のフォルダへ移された（MediaStore の移動なので id は同じ）
        source.folders["DCIM/M262/"] = mutableListOf()
        source.folders["Pictures/Archive/"] = mutableListOf(row(1, "Pictures/Archive/", "A.JPG", 100))
        sync()

        val after = present("A.JPG")
        assertEquals("同じ行を使う", before.id, after.id)
        assertEquals(listOf("京都"), tagNames(after))
    }

    @Test
    fun id_が入れ替わっても_編集の設定はファイル名の合う写真に残る() = runTest {
        addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(
            row(1, "DCIM/M262/", "A.JPG", 100), row(2, "DCIM/M262/", "A_edit.JPG", 80),
            row(3, "DCIM/M262/", "B.JPG", 200), row(4, "DCIM/M262/", "B_edit.JPG", 90),
        )
        sync()
        db.editRecipes().put(EditRecipeEntity(2, 1, 1, 0f, -0.5f, -0.5f, 0.5f, 0.5f, null, 0))
        db.editRecipes().put(EditRecipeEntity(4, 3, 3, 0f, -0.5f, -0.5f, 0.5f, 0.5f, null, 0))

        // A と B の id が入れ替わった
        source.folders["DCIM/M262/"] = mutableListOf(
            row(3, "DCIM/M262/", "A.JPG", 100), row(4, "DCIM/M262/", "A_edit.JPG", 80),
            row(1, "DCIM/M262/", "B.JPG", 200), row(2, "DCIM/M262/", "B_edit.JPG", 90),
        )
        sync()

        val aEdit = db.editRecipes().get(present("A_edit.JPG").mediaStoreId)!!
        assertEquals("A の編集の設定", 1, aEdit.quarterTurns)
        assertEquals(present("A.JPG").mediaStoreId, aEdit.sourceMediaStoreId)
        val bEdit = db.editRecipes().get(present("B_edit.JPG").mediaStoreId)!!
        assertEquals("B の編集の設定", 3, bEdit.quarterTurns)
        assertEquals(present("B.JPG").mediaStoreId, bEdit.sourceMediaStoreId)
    }

    @Test
    fun 消えたファイルの_id_を別のファイルが使ったら_その_id_の編集の設定は使わない() = runTest {
        addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "A.JPG", 100), row(2, "DCIM/M262/", "A_edit.JPG", 80))
        sync()
        db.editRecipes().put(EditRecipeEntity(2, 1, 1, 0f, -0.5f, -0.5f, 0.5f, 0.5f, null, 0))

        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "C.JPG", 300), row(2, "DCIM/M262/", "C_edit.JPG", 70))
        sync()

        assertNull(db.editRecipes().get(2))
    }

    /** そのフォルダの今ある行のうち、名前の合うもの（同じ名前のファイルが 2 つのフォルダにあるとき） */
    private suspend fun presentIn(path: String, name: String): PhotoEntity =
        db.photos().byMediaStoreIds(source.folders.getValue(path).map { it.id }).single { it.fileName == name && it.missingSince == null }

    /** F2：消えた行の撮影日時が Exif から読んだ値で、新しい行が MediaStore の DATE_TAKEN。時差の分（9 時間）だけ食い違う */
    @Test
    fun 撮影日時が時差の分だけ食い違っても_付け替わる() = runTest {
        addAlbum("DCIM/M262/")
        addAlbum("Pictures/Archive/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "A.JPG", 100, taken = 5_000))
        source.folders["Pictures/Archive/"] = mutableListOf()
        sync()
        val before = present("A.JPG")
        // Exif を読んだ：タイムゾーンの決め方が MediaStore と違い、9 時間ずれた値になった
        exifTaken(before, 5_000 + 9 * 3_600_000L)
        tag("京都", before)

        // ほかのアプリで移された（id が変わる）。新しい行の撮影日時は MediaStore の DATE_TAKEN
        source.folders["DCIM/M262/"] = mutableListOf()
        source.folders["Pictures/Archive/"] = mutableListOf(row(9, "Pictures/Archive/", "A.JPG", 100, taken = 5_000))
        sync()

        val after = present("A.JPG")
        assertEquals(before.id, after.id)
        assertEquals(listOf("京都"), tagNames(after))
    }

    /** F2：Nikon などは MediaStore がミリ秒まで持ち、アプリは秒まで読む */
    @Test
    fun 撮影日時が秒未満だけ食い違っても_id_の振り直しで付け替わる() = runTest {
        addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "DSC_6556.NEF", 300, taken = 1_700_000_000_960))
        sync()
        val before = present("DSC_6556.NEF")
        exifTaken(before, 1_700_000_000_000)
        tag("京都", before)

        source.folders["DCIM/M262/"] = mutableListOf(row(1_000_001_001, "DCIM/M262/", "DSC_6556.NEF", 300, taken = 1_700_000_000_960))
        sync()

        assertEquals(before.id, present("DSC_6556.NEF").id)
        assertEquals(listOf("京都"), tagNames(present("DSC_6556.NEF")))
    }

    /** F2：アプリで取り込んだファイルは MediaStore の DATE_TAKEN が空で、撮影日時の代わりが更新日時（コピーした時刻）になる */
    @Test
    fun MediaStore_の撮影日時が空なら_撮影日時を比べずに付け替える() = runTest {
        addAlbum("Pictures/LtCancel/")
        source.folders["Pictures/LtCancel/"] = mutableListOf(row(1, "Pictures/LtCancel/", "L1004206.JPG", 100, taken = null, modified = 1_762_900_000))
        sync()
        val before = present("L1004206.JPG")
        exifTaken(before, 1_600_000_000_000)
        tag("京都", before)

        source.folders["Pictures/LtCancel/"] = mutableListOf(row(1_000_001_001, "Pictures/LtCancel/", "L1004206.JPG", 100, taken = null, modified = 1_762_900_000))
        sync()

        val after = present("L1004206.JPG")
        assertEquals(before.id, after.id)
        assertEquals(listOf("京都"), tagNames(after))
        assertEquals("撮影日時は Exif で読んだ値を残す", 1_600_000_000_000L, after.takenAt)
    }

    /** F2：連番が一周して、同じ名前・同じサイズの別の写真が入った（撮影日が離れている） */
    @Test
    fun 連番が一周した別の写真は_名前とサイズが同じでも付け替えない() = runTest {
        addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1000001.DNG", 500, taken = 1_600_000_000_000))
        sync()
        val before = present("L1000001.DNG")
        exifTaken(before, 1_600_000_000_000)
        tag("京都", before)
        source.folders["DCIM/M262/"] = mutableListOf()
        sync()

        source.folders["DCIM/M262/"] = mutableListOf(row(2, "DCIM/M262/", "L1000001.DNG", 500, taken = 1_600_000_000_000 + 400L * 86_400_000))
        sync()

        val after = present("L1000001.DNG")
        assertTrue(after.id != before.id)
        assertEquals(emptyList<String>(), tagNames(after))
    }

    /** F3：同じファイルが 2 つの登録フォルダにある。先に索引を作ったフォルダ（行の id が小さい）が、並び順では後 */
    @Test
    fun 同じファイルが_2_つのフォルダにあって全部の_id_が変わっても_タグと編集の設定は元のフォルダに残る() = runTest {
        val samples = "Pictures/LtSamples/"
        val m262 = "DCIM/M262/"
        addAlbum(samples, position = 1)
        source.folders[samples] = mutableListOf(
            row(1, samples, "L1.JPG", 100), row(2, samples, "L1.DNG", 900), row(3, samples, "L1_edit.JPG", 80),
        )
        sync()
        addAlbum(m262, position = 0)
        source.folders[m262] = mutableListOf(row(4, m262, "L1.JPG", 100), row(5, m262, "L1.DNG", 900))
        sync()
        val samplesJpg = presentIn(samples, "L1.JPG")
        val m262Jpg = presentIn(m262, "L1.JPG")
        tag("見本", samplesJpg)
        tag("M262", m262Jpg)
        db.editRecipes().put(EditRecipeEntity(3, 1, 1, 0f, -0.5f, -0.5f, 0.5f, 0.5f, null, 0))

        // 端末の索引の作り直し：全部の id が変わった
        source.folders[samples] = mutableListOf(
            row(11, samples, "L1.JPG", 100), row(12, samples, "L1.DNG", 900), row(13, samples, "L1_edit.JPG", 80),
        )
        source.folders[m262] = mutableListOf(row(14, m262, "L1.JPG", 100), row(15, m262, "L1.DNG", 900))
        sync()

        assertEquals(samplesJpg.id, presentIn(samples, "L1.JPG").id)
        assertEquals(m262Jpg.id, presentIn(m262, "L1.JPG").id)
        for (name in listOf("L1.JPG", "L1.DNG")) {
            assertEquals("$samples$name", listOf("見本"), tagNames(presentIn(samples, name)))
            assertEquals("$m262$name", listOf("M262"), tagNames(presentIn(m262, name)))
        }
        val recipe = db.editRecipes().get(13)!!
        assertEquals("編集の設定は同じフォルダの元の写真を指す", 11L, recipe.sourceMediaStoreId)
        assertEquals(1, recipe.quarterTurns)
    }

    /** F4：消えた行（missingSince あり）も組の鍵を持ったまま。同じ名前の別の組が入っても、そのタグを写さない */
    @Test
    fun 消えた行のタグは_同じ名前の別の写真の組に広がらない() = runTest {
        addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(row(1, "DCIM/M262/", "L1.JPG", 100), row(2, "DCIM/M262/", "L1.DNG", 900))
        sync()
        tag("旅", present("L1.JPG"))
        assertEquals(listOf("旅"), tagNames(present("L1.DNG")))

        // 元のファイルが消え、同じ名前の別の写真の組が入った（サイズも撮影日時も違う）
        source.folders["DCIM/M262/"] = mutableListOf(
            row(3, "DCIM/M262/", "L1.JPG", 120, taken = 9_000_000), row(4, "DCIM/M262/", "L1.DNG", 950, taken = 9_000_000),
        )
        sync()

        assertEquals(emptyList<String>(), tagNames(present("L1.JPG")))
        assertEquals(emptyList<String>(), tagNames(present("L1.DNG")))
    }

    /** F5：圧縮なしの RAW は全部が同じサイズになる機種がある。名前も更新日時も違えば別のファイル */
    @Test
    fun サイズが同じ別のファイル同士で_id_が入れ替わっても_タグは入れ替わらない() = runTest {
        addAlbum("DCIM/M262/")
        source.folders["DCIM/M262/"] = mutableListOf(
            row(1, "DCIM/M262/", "A.DNG", 500, modified = 100), row(2, "DCIM/M262/", "B.DNG", 500, modified = 200),
        )
        sync()
        tag("京都", present("A.DNG"))
        tag("海", present("B.DNG"))

        source.folders["DCIM/M262/"] = mutableListOf(
            row(2, "DCIM/M262/", "A.DNG", 500, modified = 100), row(1, "DCIM/M262/", "B.DNG", 500, modified = 200),
        )
        sync()

        assertEquals(listOf("京都"), tagNames(present("A.DNG")))
        assertEquals(listOf("海"), tagNames(present("B.DNG")))
    }
}
