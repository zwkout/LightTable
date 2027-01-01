package io.github.lighttable.importer

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Environment
import android.os.UserHandle
import androidx.room.Room
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.exif.ExifReaderVersion
import io.github.lighttable.exif.FileKind
import io.github.lighttable.importer.sd.ImportSource
import io.github.lighttable.importer.sd.EXTERNAL_STORAGE_AUTHORITY
import io.github.lighttable.importer.sd.SdAccess
import io.github.lighttable.importer.sd.SdCard
import io.github.lighttable.importer.sd.SdFile
import io.github.lighttable.importer.sd.SdMeta
import io.github.lighttable.importer.sd.SdMetaStore
import io.github.lighttable.importer.sd.SourceScanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.StorageVolumeBuilder
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.atomic.AtomicInteger

/** SD が読めないときに、0 枚の一覧と区別できるか（SPEC 11 章「SD が読めないときの表示」） */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class ImportSessionTest {

    /** 作り物の走査。fail の間は例外を投げる */
    private class FakeScanner : SourceScanner {
        var fail = true
        var files = emptyList<SdFile>()
        override fun scan(tree: Uri, onFound: (Int) -> Unit): List<SdFile> {
            if (fail) throw IllegalStateException("読めない")
            return files
        }
        /** 名前ごとの撮影情報。なければ空（読めなかった） */
        var metas = emptyMap<String, SdMeta>()
        /** 撮影情報を読んだファイルの名前 */
        val metaRead = mutableListOf<String>()
        override fun readMeta(file: SdFile): SdMeta {
            synchronized(metaRead) { metaRead += file.name }
            return metas[file.name] ?: SdMeta(null, null)
        }
    }

    private fun file(name: String) = SdFile(Uri.parse("content://x/$name"), name, "100/$name", "image/jpeg", 100, 1)

    private val scope = CoroutineScope(SupervisorJob())
    private val scanner = FakeScanner()
    private val tree = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADCIM")

    private fun session() = ImportSession(scope, SdAccess(RuntimeEnvironment.getApplication()), scanner, flowOf(emptyList()))

    private fun ImportSession.await(predicate: (SourceState) -> Boolean): SourceState =
        runBlocking { withTimeout(5_000) { state.first(predicate) } }

    @After
    fun tearDown() {
        scope.cancel()
        metaDir.deleteRecursively()
    }

    /** A-1：別のフォルダに、同じ名前の RAW+JPG が 2 組ある SD */
    private val twoFolders = listOf(
        SdFile(Uri.parse("content://x/100/DSC_0001.NEF"), "DSC_0001.NEF", "DCIM/100NCZ_F/DSC_0001.NEF", "image/x-nikon-nef", 300, 1),
        SdFile(Uri.parse("content://x/100/DSC_0001.JPG"), "DSC_0001.JPG", "DCIM/100NCZ_F/DSC_0001.JPG", "image/jpeg", 100, 1),
        SdFile(Uri.parse("content://x/101/DSC_0001.NEF"), "DSC_0001.NEF", "DCIM/101NCZ_F/DSC_0001.NEF", "image/x-nikon-nef", 310, 2),
        SdFile(Uri.parse("content://x/101/DSC_0001.JPG"), "DSC_0001.JPG", "DCIM/101NCZ_F/DSC_0001.JPG", "image/jpeg", 110, 2),
    )

    @Test
    fun 別のフォルダの同じ名前の組は_それぞれの代表の撮影情報を読む() {
        scanner.fail = false
        scanner.files = twoFolders
        val s = session()
        s.useFolder(tree)
        val ready = s.await { it is SourceState.Ready && it.metaDone } as SourceState.Ready
        assertEquals(2, ready.metaTotal)
        assertEquals(setOf(twoFolders[1].uri, twoFolders[3].uri), ready.meta.keys)
    }

    @Test
    fun 別のフォルダの同じ名前の組は_一覧で_2_枚になる() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(app, LtDatabase::class.java).allowMainThreadQueries().build()
        try {
            val ready = SourceState.Ready(ImportSource("1411-C46D", "SD", tree), twoFolders, emptyMap(), 2)
            val catalog = ImportCatalogBuilder(db, app.contentResolver).build(ready, destAlbumId = null)
            assertEquals(2, catalog.shots.size)
            assertEquals(setOf(twoFolders[1], twoFolders[3]), catalog.shots.map { it.primary }.toSet())
            catalog.shots.forEach { assertEquals(2, it.files.size) }
            assertEquals("組の撮影日時は、その組の代表から", setOf(1L, 2L), catalog.takenAt.values.toSet())
        } finally {
            db.close()
        }
    }

    /** 機種ごとに分けて入れるときは、その機種の取り込み先にあるファイルとだけ比べる（2026-12-31 に利用者が決めた） */
    @Test
    fun 機種ごとの取り込み先で_取込済を決める() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(app, LtDatabase::class.java).allowMainThreadQueries().build()
        try {
            fun sd(folder: String) = SdFile(Uri.parse("content://x/$folder/A.JPG"), "A.JPG", "$folder/A.JPG", "image/jpeg", 300, 1)
            val m = sd("100")
            val z = sd("200")
            val ready = SourceState.Ready(ImportSource("1411-C46D", "SD", tree), listOf(m, z), mapOf(m.uri to SdMeta(1_000, "M"), z.uri to SdMeta(900_000_000, "Z")), 2)
            val a = db.albums().insert(AlbumEntity(bucketId = 1, relativePath = "DCIM/A/", createdAt = 0, position = 0))
            val b = db.albums().insert(AlbumEntity(bucketId = 2, relativePath = "DCIM/B/", createdAt = 0, position = 1))
            db.photos().insertAll(
                listOf(
                    PhotoEntity(
                        mediaStoreId = nextId++, albumId = a, mediaKind = MediaKind.Image, fileKind = FileKind.JPEG, fileName = "A.JPG",
                        mimeType = "image/jpeg", sizeBytes = 300, dateModified = 0, generation = 0, takenAt = null,
                    ),
                ),
            )
            suspend fun statuses(dest: ImportDest) = ImportCatalogBuilder(db, app.contentResolver).build(ready, dest).let { cat ->
                cat.shots.associate { cat.shotCameras[it.primary] to it.status }
            }
            assertEquals(mapOf("M" to ImportJudge.ShotStatus.Imported, "Z" to ImportJudge.ShotStatus.New), statuses(ImportDest.PerCamera(mapOf("M" to a, "Z" to b))))
            assertEquals(mapOf("M" to ImportJudge.ShotStatus.New, "Z" to ImportJudge.ShotStatus.New), statuses(ImportDest.PerCamera(mapOf("M" to b))))
        } finally {
            db.close()
        }
    }

    /** K-1：取り込み先に、同じ名前・同じ大きさの、別の日に撮った RAW がある（圧縮なしの RAW で番号が一周したとき） */
    @Test
    fun 取り込み先の同じ名前と大きさの_RAW_も_撮影日時が違えば取込済にしない() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(app, LtDatabase::class.java).allowMainThreadQueries().build()
        try {
            val shotAt = 1_790_000_000_000L
            val sd = SdFile(Uri.parse("content://x/L1.DNG"), "L1.DNG", "100/L1.DNG", "image/x-adobe-dng", 300, shotAt)
            val ready = SourceState.Ready(ImportSource("1411-C46D", "SD", tree), listOf(sd), mapOf(sd.uri to SdMeta(shotAt, null)), 1)
            val album = db.albums().insert(AlbumEntity(bucketId = 1, relativePath = "DCIM/A/", createdAt = 0, position = 0))
            suspend fun statusWith(takenAt: Long?, takenClock: Long?, exifVersion: Int): ImportJudge.ShotStatus {
                db.photos().presentInAlbum(album).forEach { db.photos().updateAll(listOf(it.copy(missingSince = 1))) }
                db.photos().insertAll(
                    listOf(
                        PhotoEntity(
                            mediaStoreId = nextId++, albumId = album, mediaKind = MediaKind.Image, fileKind = FileKind.RAW, fileName = "L1.DNG",
                            mimeType = "image/x-adobe-dng", sizeBytes = 300, dateModified = 0, generation = 0,
                            takenAt = takenAt, takenClock = takenClock, exifVersion = exifVersion,
                        ),
                    ),
                )
                return ImportCatalogBuilder(db, app.contentResolver).build(ready, destAlbumId = album).shots.single().status
            }
            val other = shotAt - 100 * 86_400_000L - 7 * 60_000L
            assertEquals("別の日の写真", ImportJudge.ShotStatus.New, statusWith(other, other, ExifReaderVersion))
            assertEquals("同じ写真", ImportJudge.ShotStatus.Imported, statusWith(shotAt, shotAt, ExifReaderVersion))
            // MediaStore の撮影日時はずれることがあるので、Exif から読んだ日時だけを比べる
            assertEquals("Exif をまだ読んでいない", ImportJudge.ShotStatus.Imported, statusWith(other, null, 0))
            assertEquals("Exif を読めなかった", ImportJudge.ShotStatus.Imported, statusWith(other, null, ExifReaderVersion))
            assertEquals("付け替えて、Exif を読み直す前", ImportJudge.ShotStatus.Imported, statusWith(other, other, 0))
        } finally {
            db.close()
        }
    }

    private var nextId = 1L

    @Test
    fun 走査に失敗したら_空の一覧ではなく失敗() {
        val s = session()
        s.useFolder(tree)
        val failed = s.await { it is SourceState.Failed || it is SourceState.Ready }
        assertTrue("0 枚の Ready にしない: $failed", failed is SourceState.Failed)
        assertEquals("folder:primary:DCIM", (failed as SourceState.Failed).source.id)
    }

    @Test
    fun 読み直すと_読めれば一覧になる() {
        val s = session()
        s.useFolder(tree)
        s.await { it is SourceState.Failed }

        scanner.fail = false
        scanner.files = listOf(SdFile(Uri.parse("content://x/L1.JPG"), "L1.JPG", "100/L1.JPG", "image/jpeg", 100, 1))
        s.refresh()
        val ready = s.await { it is SourceState.Ready } as SourceState.Ready
        assertEquals(listOf("L1.JPG"), ready.files.map { it.name })
    }

    @Test
    fun 読めて_0_枚なら空の一覧() {
        scanner.fail = false
        val s = session()
        s.useFolder(tree)
        val ready = s.await { it is SourceState.Failed || it is SourceState.Ready }
        assertTrue(ready is SourceState.Ready)
        assertEquals(0, (ready as SourceState.Ready).files.size)
    }

    @Test
    fun 静かに読み直すと_消したファイルが一覧から消え_残りの撮影情報は読み直さない() {
        scanner.fail = false
        scanner.files = listOf(file("L1.JPG"), file("L2.JPG"), file("L3.JPG"))
        val s = session()
        s.useFolder(tree)
        s.await { it is SourceState.Ready && it.metaDone }
        // 最初の読み取りが終わるのを待つ（読み取りの途中は recheck しない）
        Thread.sleep(200)
        synchronized(scanner.metaRead) { scanner.metaRead.clear() }

        scanner.files = listOf(file("L1.JPG"), file("L3.JPG"), file("L4.JPG"))
        val seen = mutableListOf<SourceState>()
        val watch = scope.launch(kotlinx.coroutines.Dispatchers.Unconfined) { s.state.collect { seen += it } }
        s.recheck()
        val ready = s.await { it is SourceState.Ready && it.metaDone && it.files.size == 3 && it.files.none { f -> f.name == "L2.JPG" } } as SourceState.Ready
        watch.cancel()
        assertEquals(listOf("L1.JPG", "L3.JPG", "L4.JPG"), ready.files.map { it.name })
        assertEquals(listOf("L4.JPG"), synchronized(scanner.metaRead) { scanner.metaRead.toList() })
        assertTrue("読み込み中の表示に戻さない: $seen", seen.none { it is SourceState.Scanning })
    }

    @Test
    fun 取り込みのあとに読み直すと_撮影情報を使い回し_中身が同じでも一覧を出し直す() {
        // 取り込みのあと（中止の取り消しのあとも）の読み直し：SD の中身は同じだが、取込済の印を付け直すために一覧を出し直す。
        // 撮影情報を捨てて最初から読むと、読み終えるまでの十数秒、日付の区切りがファイルの更新日時でずれる（2026-11-18 に実機で見つけた）
        scanner.fail = false
        scanner.files = listOf(file("L1.JPG"), file("L2.JPG"))
        val s = session()
        s.useFolder(tree)
        val first = s.await { it is SourceState.Ready && it.metaDone } as SourceState.Ready
        Thread.sleep(200)
        synchronized(scanner.metaRead) { scanner.metaRead.clear() }

        val seen = mutableListOf<SourceState>()
        val watch = scope.launch(kotlinx.coroutines.Dispatchers.Unconfined) { s.state.collect { seen += it } }
        s.refresh()
        val again = s.await { it is SourceState.Ready && it !== first } as SourceState.Ready
        watch.cancel()
        assertTrue("撮影情報は読み終えたまま", again.metaDone)
        assertEquals("読み直さない", emptyList<String>(), synchronized(scanner.metaRead) { scanner.metaRead.toList() })
        assertTrue("読み込み中の表示に戻さない: $seen", seen.none { it is SourceState.Scanning })
    }

    /**
     * F-25：同じ取り込み元を読み直す（カードの挿し直し）ときは、前に読んだ撮影情報を使い回す。
     * 読み直すと、読み終えるまで並びが更新日時で変わり、1,000 枚ほどのカードでは一覧の位置が別の写真を指していた
     */
    @Test
    fun 同じ取り込み元を開き直したら_前に読んだ撮影情報を使い回す() {
        scanner.fail = false
        scanner.metas = twoFolders.associate { it.name to SdMeta(1, "Z") }
        scanner.files = twoFolders
        val s = session()
        s.useFolder(tree)
        s.await { it is SourceState.Ready && it.metaDone }
        val read = synchronized(scanner.metaRead) { scanner.metaRead.size }

        s.useFolder(tree)
        val again = s.await { it is SourceState.Ready && it.revision >= 2 } as SourceState.Ready
        assertTrue("はじめから撮影情報がそろっている", again.metaDone)
        assertEquals("読み直していない", read, synchronized(scanner.metaRead) { scanner.metaRead.size })
    }

    @Test
    fun 抜く間際に読めなかった写真は_挿し直したら読み直す() {
        scanner.fail = false
        val meta = SdMeta(1, "M")
        scanner.files = listOf(file("L1.JPG"), file("L2.JPG"))
        // L2 を読むときには、カードが抜けていた
        scanner.metas = mapOf("L1.JPG" to meta)
        val s = session()
        s.useFolder(tree)
        s.await { it is SourceState.Ready && it.metaDone }
        synchronized(scanner.metaRead) { scanner.metaRead.clear() }

        scanner.metas = mapOf("L1.JPG" to meta, "L2.JPG" to meta)
        s.useFolder(tree)
        val again = s.await { it is SourceState.Ready && it.revision >= 2 && it.metaDone } as SourceState.Ready
        assertEquals("M", again.meta.getValue(file("L2.JPG").uri).cameraKey)
        assertEquals("読めた写真は読み直さない", listOf("L2.JPG"), synchronized(scanner.metaRead) { scanner.metaRead.toList() })
    }

    // 起動のたびに全部の撮影情報を読み直さない（2026-12-31）

    private val metaDir = java.nio.file.Files.createTempDirectory("sd-meta").toFile()

    /** アプリを起動し直したときと同じく、新しく作った読み取り。覚えた撮影情報だけが残っている */
    private fun restarted() = ImportSession(scope, SdAccess(RuntimeEnvironment.getApplication()), scanner, flowOf(emptyList()), SdMetaStore(metaDir))

    private fun ImportSession.readAll(): SourceState.Ready {
        synchronized(scanner.metaRead) { scanner.metaRead.clear() }
        useFolder(tree)
        val ready = await { it is SourceState.Ready && it.metaDone } as SourceState.Ready
        // 覚え終わるのを待つ
        Thread.sleep(200)
        return ready
    }

    @Test
    fun 起動し直しても_前に読んだ撮影情報を使い_増えた写真と変わった写真だけを読む() {
        scanner.fail = false
        val meta = SdMeta(1_790_000_000_000L, "M", durationMs = null, takenClock = 5)
        scanner.metas = mapOf("L1.JPG" to meta, "L2.JPG" to SdMeta(null, null, durationMs = 7), "L4.JPG" to meta, "L5.JPG" to meta)
        // L3 は撮影情報を読めなかった写真
        scanner.files = listOf("L1.JPG", "L2.JPG", "L3.JPG", "L4.JPG").map(::file)
        restarted().readAll()

        // L4 は中身が変わり（更新日時が違う）、L5 が増えた
        scanner.files = listOf(file("L1.JPG"), file("L2.JPG"), file("L3.JPG"), file("L4.JPG").copy(lastModified = 2), file("L5.JPG"))
        val again = restarted().readAll()
        assertEquals(setOf("L3.JPG", "L4.JPG", "L5.JPG"), synchronized(scanner.metaRead) { scanner.metaRead.toSet() })
        assertEquals(meta, again.meta[file("L1.JPG").uri])
        assertEquals(SdMeta(null, null, durationMs = 7), again.meta[file("L2.JPG").uri])
    }

    @Test
    fun 覚えたファイルが壊れていたら_読み直す() {
        scanner.fail = false
        scanner.metas = mapOf("L1.JPG" to SdMeta(1, "M"))
        scanner.files = listOf(file("L1.JPG"))
        restarted().readAll()
        metaDir.listFiles()!!.single().let { it.writeBytes(it.readBytes().copyOf(10)) }
        assertEquals("M", restarted().readAll().meta.values.single().cameraKey)
        assertEquals(listOf("L1.JPG"), synchronized(scanner.metaRead) { scanner.metaRead.toList() })
    }

    @Test
    fun 撮影情報は_新しい写真から読む() {
        scanner.fail = false
        scanner.files = listOf(file("L1.JPG").copy(lastModified = 1), file("L3.JPG").copy(lastModified = 3), file("L2.JPG").copy(lastModified = 2))
        session().readAll()
        assertEquals(listOf("L3.JPG", "L2.JPG", "L1.JPG"), synchronized(scanner.metaRead) { scanner.metaRead.toList() })
    }

    @Test
    fun 機種は最近使った順に並べ_まだ読んでいない写真が分かる() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(app, LtDatabase::class.java).allowMainThreadQueries().build()
        try {
            val (a, b, c, d) = listOf("A.JPG", "B.JPG", "C.JPG", "D.JPG").map(::file)
            val meta = mapOf(a.uri to SdMeta(400, "Z"), b.uri to SdMeta(300, "M"), c.uri to SdMeta(200, "M"))
            val cat = ImportCatalogBuilder(db, app.contentResolver).build(SourceState.Ready(ImportSource("1411-C46D", "SD", tree), listOf(c, b, a, d), meta, 4), destAlbumId = null)
            assertEquals("いちばん新しい写真の順", listOf("Z", "M"), cat.cameras)
            assertEquals("カードの全体では、いちばん多い機種", "M", cat.cameraKey)
            assertEquals(setOf(d), cat.unread)
        } finally {
            db.close()
        }
    }

    // K-19：カードを挿した直後、端末の側（SAF の提供元）の用意が済む前に問い合わせて失敗しても、登録を外さない

    /** 作り物の SAF の提供元。ready になるまでは「No root for …」で失敗する */
    private class FakeStorage : ContentProvider() {
        @Volatile var ready = false
        val queries = AtomicInteger()
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
            queries.incrementAndGet()
            if (!ready) throw FileNotFoundException("No root for AAAA-0001")
            return MatrixCursor(arrayOf("document_id"))
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    private val storage = FakeStorage().also { ShadowContentResolver.registerProviderInternal(EXTERNAL_STORAGE_AUTHORITY, it) }
    private val cards = MutableStateFlow<List<SdCard>>(emptyList())

    private fun card(uuid: String): SdCard {
        val volume = StorageVolumeBuilder(uuid, File("/storage/$uuid"), "SD", UserHandle.getUserHandleForUid(0), Environment.MEDIA_MOUNTED).build()
        return SdCard(uuid, "SD", volume)
    }

    private fun treeOf(uuid: String, path: String = "DCIM") = Uri.parse("content://$EXTERNAL_STORAGE_AUTHORITY/tree/$uuid%3A$path")

    /** 登録済みのカードを持った SdAccess */
    private fun accessWith(vararg uuids: String) = SdAccess(RuntimeEnvironment.getApplication()).also { a -> uuids.forEach { a.remember(card(it), treeOf(it)) } }

    private fun cardSession(access: SdAccess, tries: Int = 25) = ImportSession(scope, access, scanner, cards, readTries = tries)

    /** 状態の移り変わりを全部ためる */
    private fun ImportSession.record(): List<SourceState> = java.util.concurrent.CopyOnWriteArrayList<SourceState>().also { seen ->
        scope.launch(kotlinx.coroutines.Dispatchers.Unconfined) { state.collect { seen += it } }
    }

    private fun awaitQueries(n: Int) {
        val end = System.currentTimeMillis() + 5_000
        while (storage.queries.get() < n) {
            assertTrue("問い合わせが来ない", System.currentTimeMillis() < end)
            Thread.sleep(10)
        }
    }

    @Test
    fun 登録済みのカードが初めは読めなくても_読めるようになれば一覧になる() {
        scanner.fail = false
        val s = cardSession(accessWith("AAAA-0001"))
        val seen = s.record()
        cards.value = listOf(card("AAAA-0001"))
        awaitQueries(2)
        assertTrue("待つあいだは読み込み中: ${s.state.value}", s.state.value is SourceState.Scanning)
        storage.ready = true
        s.await { it is SourceState.Ready }
        assertTrue("フォルダ選びを挟まない: $seen", seen.none { it is SourceState.NeedsAccess })
    }

    @Test
    fun 登録済みのカードが最後まで読めなければ_フォルダ選びにし_登録は残す() {
        val access = accessWith("AAAA-0001")
        val s = cardSession(access, tries = 2)
        cards.value = listOf(card("AAAA-0001"))
        s.await { it is SourceState.NeedsAccess }
        assertEquals(setOf("AAAA-0001"), access.remembered.value)
        assertEquals(treeOf("AAAA-0001"), access.sourceFor(card("AAAA-0001"))?.tree)
    }

    @Test
    fun 登録のないカードと_許可を失ったカードは_待たずにフォルダ選びにする() {
        val app = RuntimeEnvironment.getApplication()
        val access = accessWith("AAAA-0001")
        app.contentResolver.releasePersistableUriPermission(treeOf("AAAA-0001"), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val s = cardSession(access)
        val seen = s.record()
        cards.value = listOf(card("AAAA-0001"))
        s.await { it is SourceState.NeedsAccess && it.card.uuid == "AAAA-0001" }
        cards.value = listOf(card("BBBB-0002"))
        s.await { it is SourceState.NeedsAccess && it.card.uuid == "BBBB-0002" }
        assertTrue("読み込み中を挟まない: $seen", seen.none { it is SourceState.Scanning })
        assertEquals("問い合わせない", 0, storage.queries.get())
    }

    @Test
    fun 待つあいだにカードを抜いたら_あとで読めるようになっても戻らない() {
        scanner.fail = false
        val s = cardSession(accessWith("AAAA-0001"))
        cards.value = listOf(card("AAAA-0001"))
        awaitQueries(1)
        cards.value = emptyList()
        s.await { it is SourceState.None }
        storage.ready = true
        Thread.sleep(600)
        assertEquals(SourceState.None, s.state.value)
    }

    @Test
    fun 待つあいだに別のカードに替えたら_前のカードの結果で書き換えない() {
        scanner.fail = false
        val s = cardSession(accessWith("AAAA-0001"), tries = 3)
        cards.value = listOf(card("AAAA-0001"))
        awaitQueries(1)
        cards.value = listOf(card("BBBB-0002"))
        s.await { it is SourceState.NeedsAccess && it.card.uuid == "BBBB-0002" }
        Thread.sleep(800)
        assertEquals("BBBB-0002", (s.state.value as SourceState.NeedsAccess).card.uuid)
    }

    @Test
    fun 待つあいだにフォルダを選んだら_選んだフォルダを読み_フォルダ選びに戻らない() {
        scanner.fail = false
        val s = cardSession(accessWith("AAAA-0001"), tries = 3)
        val a = card("AAAA-0001")
        cards.value = listOf(a)
        awaitQueries(1)
        assertTrue(s.onPicked(a, treeOf("AAAA-0001", "DCIM%2F100AAAAA")))
        s.await { it is SourceState.Ready }
        Thread.sleep(800)
        assertEquals(treeOf("AAAA-0001", "DCIM%2F100AAAAA"), (s.state.value as SourceState.Ready).source.tree)
    }

    @Test
    fun 待つあいだに任意のフォルダを選んだら_そのフォルダの一覧のまま() {
        scanner.fail = false
        val s = cardSession(accessWith("AAAA-0001"), tries = 3)
        cards.value = listOf(card("AAAA-0001"))
        awaitQueries(1)
        s.useFolder(tree)
        s.await { it is SourceState.Ready }
        Thread.sleep(800)
        assertEquals("folder:primary:DCIM", (s.state.value as SourceState.Ready).source.id)
    }

    @Test
    fun フォルダ選びのまま画面に戻ったとき_読めるようになっていれば一覧になる() {
        scanner.fail = false
        val s = cardSession(accessWith("AAAA-0001"), tries = 1)
        cards.value = listOf(card("AAAA-0001"))
        s.await { it is SourceState.NeedsAccess }
        Thread.sleep(200)

        val seen = s.record()
        val before = storage.queries.get()
        s.recheck()
        awaitQueries(before + 1)
        Thread.sleep(200)
        assertTrue("まだ読めなければ、読み込み中を挟まずフォルダ選びのまま: $seen", seen.all { it is SourceState.NeedsAccess })

        storage.ready = true
        s.recheck()
        s.await { it is SourceState.Ready }
    }
}
