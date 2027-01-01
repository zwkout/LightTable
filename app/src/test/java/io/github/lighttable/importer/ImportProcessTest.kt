package io.github.lighttable.importer

import android.app.Application
import android.net.Uri
import androidx.room.Room
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.ImportHistoryEntity
import io.github.lighttable.data.db.ImportItemEntity
import io.github.lighttable.data.db.ImportItemStatus
import io.github.lighttable.data.db.ImportJobEntity
import io.github.lighttable.data.db.ImportJobStatus
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.media.DeviceFolder
import io.github.lighttable.data.media.MediaAccess
import io.github.lighttable.data.media.MediaIndexer
import io.github.lighttable.data.media.MediaRow
import io.github.lighttable.data.media.MediaSource
import io.github.lighttable.data.repo.DestinationRepository
import io.github.lighttable.data.repo.TagRepository
import io.github.lighttable.exif.ExifReader
import io.github.lighttable.importer.sd.ImportSource
import io.github.lighttable.importer.sd.SdFile
import kotlinx.coroutines.Job
import androidx.work.WorkInfo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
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

/** 取り込みの中止と、途中で落ちたあとの再実行で、記録が漏れたり二重にコピーしたりしないか（docs/ideas/04-plan.md A2） */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class ImportProcessTest {

    private class FakeSource : MediaSource {
        var generation = 1L
        val folders = HashMap<String, MutableList<MediaRow>>()
        override fun currentGeneration() = generation
        override fun listFolders() = emptyList<DeviceFolder>()
        override fun queryFolder(relativePath: String) = folders[relativePath].orEmpty().toList()
        override fun folderHead(relativePath: String, limit: Int) = queryFolder(relativePath).take(limit)
    }

    /** 作り物のコピー。コピーしたファイルを FakeSource に足す */
    private inner class FakeCopier : ImportCopier {
        var nextId = 100L
        val copiedNames = ArrayList<String>()
        val own = ArrayList<DestFile>()
        val deleted = ArrayList<Long>()
        var onCopy: (ImportItemEntity) -> Unit = {}
        /** コピーに失敗させるファイル */
        var failNames = setOf<String>()

        override fun copy(item: ImportItemEntity, relativePath: String): MediaStoreCopier.Result {
            onCopy(item)
            if (item.fileName in failNames) return MediaStoreCopier.Result.Failed("test")
            val id = nextId++
            copiedNames += item.destFileName
            addFile(id, relativePath, item.destFileName, item.sizeBytes)
            source.generation++
            return MediaStoreCopier.Result.Done(id, item.destFileName)
        }

        /** own のファイルのフォルダ。なければどのフォルダにもあるものとして返す */
        val ownFolder = HashMap<Long, String>()

        override fun ownFiles(relativePath: String) = own.filter { (ownFolder[it.mediaStoreId] ?: relativePath) == relativePath }
        /** 消せないことにするファイル（取り消しの失敗を試す） */
        var undeletable = setOf<Long>()

        override fun delete(mediaStoreId: Long): Boolean {
            if (mediaStoreId in undeletable) return false
            deleted += mediaStoreId
            val inSource = source.folders.values.any { rows -> rows.removeIf { it.id == mediaStoreId } }
            if (inSource) source.generation++
            return own.removeIf { it.mediaStoreId == mediaStoreId } || inSource
        }
    }

    private val source = FakeSource()
    private val copier = FakeCopier()
    private lateinit var db: LtDatabase
    private lateinit var indexer: MediaIndexer
    private lateinit var tags: TagRepository
    private lateinit var process: ImportProcess
    private var refreshed = 0
    private val path = "DCIM/LtTest/"
    private val createdAt = 1_000_000_000_000L
    private var albumId = 0L
    private var tagId = 0L
    /** 今の時刻（取込済の記録の importedAt と、再試行で始めた回の時刻に使う） */
    private var clock = createdAt + 60_000

    private fun addFile(id: Long, relativePath: String, name: String, size: Long) {
        source.folders.getOrPut(relativePath) { ArrayList() } +=
            MediaRow(id, 0, relativePath, name, "image/jpeg", MediaKind.Image, size, 5_000, 10, id, 6000, 4000, 0, null)
    }

    @Before
    fun setUp() = runTest {
        val app = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(app, LtDatabase::class.java).allowMainThreadQueries().build()
        indexer = MediaIndexer(db, source, ExifReader(app.contentResolver))
        tags = TagRepository(db)
        process = ImportProcess(db, copier, indexer, tags, DestinationRepository(db), onFinished = { refreshed++ }, now = { clock })
        albumId = db.albums().insert(AlbumEntity(bucketId = 1, relativePath = path, createdAt = 0))
        source.folders[path] = ArrayList()
        tagId = (tags.create("旅") as TagRepository.CreateResult.Created).id
    }

    @After
    fun tearDown() = db.close()

    private fun item(name: String, size: Long) = ImportItemEntity(
        jobId = 0, sourceUri = "content://sd/$name", sourcePath = "DCIM/100TEST/$name", fileName = name, destFileName = name,
        mimeType = "image/jpeg", sizeBytes = size, takenAt = 5_000,
    )

    private suspend fun newJob(vararg items: ImportItemEntity): Long = db.imports().createJob(
        ImportJobEntity(createdAt = createdAt, volumeId = "1411-C46D", destAlbumId = albumId, tagIds = "$tagId", cameraKey = "Test"),
        items.toList(),
    )

    private suspend fun taggedNames(): List<String> =
        db.photos().allInAlbum(albumId).filter { tagId in db.tags().tagIdsOf(it.id) }.map { it.fileName }.sorted()

    @Test
    fun 写真の許可が一部のあいだに取り込んだ写真には_すべて許可されたあとでタグが付く() = runTest {
        val file = java.io.File.createTempFile("tags-later", ".txt").apply { delete() }
        val later = ImportTagsLater(file)
        var access = MediaAccess.Partial
        val partial = MediaIndexer(db, source, ExifReader(RuntimeEnvironment.getApplication().contentResolver), access = { access })
        val p = ImportProcess(db, copier, partial, tags, DestinationRepository(db), onFinished = {}, now = { clock }, tagsLater = later)
        val jobId = newJob(item("A.JPG", 100), item("B.JPG", 200))

        p.run(jobId, null, isStopped = { false }) { _, _ -> }
        assertEquals("コピーはできる", listOf("A.JPG", "B.JPG"), copier.copiedNames)
        assertEquals("一覧にはまだ出ない", emptyList<String>(), taggedNames())
        assertEquals(2, later.pending().size)

        // 設定で「すべて許可」にして、索引が更新された
        access = MediaAccess.Full
        partial.sync()
        p.addLeftTags()
        assertEquals(listOf("A.JPG", "B.JPG"), taggedNames())
        assertTrue("付けたら忘れる", later.pending().isEmpty())
        assertFalse(file.exists())
    }

    @Test
    fun 止められたら_コピーし終えた最後の_1_枚も記録し_取り込み中のまま残す() = runTest {
        val jobId = newJob(item("A.JPG", 100), item("B.JPG", 200), item("C.JPG", 300))
        lateinit var running: Job
        // B のコピー中に中止された（コピーは止められないので、最後まで書いてから戻る）
        copier.onCopy = { if (it.fileName == "B.JPG") running.cancel() }
        // 中止のあとの setProgress・setForeground は、取り消しの例外を投げる
        running = launch { process.run(jobId, "w", isStopped = { running.isCancelled }) { _, _ -> yield() } }
        running.join()

        val items = db.imports().items(jobId).associateBy { it.fileName }
        assertEquals(ImportItemStatus.Done, items.getValue("A.JPG").status)
        assertEquals("コピーし終えた最後の 1 枚", ImportItemStatus.Done, items.getValue("B.JPG").status)
        assertEquals(ImportItemStatus.Pending, items.getValue("C.JPG").status)
        assertEquals(listOf("A.JPG", "B.JPG"), copier.copiedNames)
        assertEquals("取込済の判定に使う記録", 2, db.imports().historyFor(listOf("A.JPG", "B.JPG", "C.JPG")).size)
        assertEquals("WorkManager が入れ直すまで、取り込み中のまま（A-3）", ImportJobStatus.Running, db.imports().job(jobId)!!.status)
        assertEquals("コピーした分にはタグを付ける", listOf("A.JPG", "B.JPG"), taggedNames())
        assertEquals(1, refreshed)
    }

    // 利用者が中止したら、取り込みそのものを取り消す（2026-11-18 に利用者が決めた。SPEC 4.2）

    /** 利用者の中止として扱う process（ImportRunner が中止を頼んだ仕事） */
    private fun userCancelProcess(userCancelled: Set<Long>) = ImportProcess(
        db, copier, indexer, tags, DestinationRepository(db), onFinished = { refreshed++ }, now = { clock },
        cancelledByUser = { it in userCancelled },
    )

    @Test
    fun 利用者が中止したら_コピーしたファイルを消し_記録もタグも取り込み先も残さない() = runTest {
        val jobId = newJob(item("A.JPG", 100), item("B.JPG", 200), item("C.JPG", 300))
        val p = userCancelProcess(setOf(jobId))
        var stopped = false
        copier.onCopy = { if (it.fileName == "B.JPG") stopped = true }
        p.run(jobId, "w", isStopped = { stopped }) { _, _ -> }

        assertEquals(listOf("A.JPG", "B.JPG"), copier.copiedNames)
        assertEquals("コピーした 2 つを消す", 2, copier.deleted.size)
        assertEquals("取り込み先に残らない", emptyList<String>(), source.queryFolder(path).map { it.fileName })
        assertEquals("取込済の記録を消す（もう一度取り込める）", 0, db.imports().historyFor(listOf("A.JPG", "B.JPG", "C.JPG")).size)
        assertEquals("行は待ちに戻す", setOf(ImportItemStatus.Pending), db.imports().items(jobId).map { it.status }.toSet())
        assertEquals("一覧にも残らない", emptyList<String>(), db.photos().allInAlbum(albumId).filter { it.missingSince == null }.map { it.fileName })
        assertEquals("機種の取り込み先を覚えない", null, DestinationRepository(db).get("Test"))
        assertEquals(ImportJobStatus.Cancelled, db.imports().job(jobId)!!.status)
        assertEquals("取り込み元の一覧を読み直す", 1, refreshed)
    }

    /** 1 回目：A と C を取り込み、B は失敗して終わる（後始末まで進む）。そのあと失敗分を再試行に回す（ImportRunner.retry と同じ） */
    private suspend fun firstRoundFailsB(): Long {
        val jobId = newJob(item("A.JPG", 100), item("B.JPG", 200), item("C.JPG", 300))
        copier.failNames = setOf("B.JPG")
        process.run(jobId, "w1", isStopped = { false }) { _, _ -> }
        assertEquals(ImportJobStatus.Failed, db.imports().job(jobId)!!.status)
        assertEquals(listOf("A.JPG", "C.JPG"), taggedNames())
        copier.failNames = emptySet()
        clock += 60_000
        db.imports().resetFailed(jobId)
        db.imports().requeue(jobId, clock)
        clock += 1_000
        return jobId
    }

    /** A-12：中止で消すのは、その回（最初の取り込み、または 1 回の再試行）でコピーした分だけ（2026-11-27 に利用者が決めた） */
    @Test
    fun 再試行の途中で中止したら_その回の分だけを消し_前の回の分は写真もタグも残す() = runTest {
        val jobId = firstRoundFailsB()
        var stopped = false
        copier.onCopy = { if (it.fileName == "B.JPG") stopped = true }
        userCancelProcess(setOf(jobId)).run(jobId, "w2", isStopped = { stopped }) { _, _ -> }

        assertEquals("再試行の回でコピーした B だけを消す", listOf("A.JPG", "C.JPG"), source.queryFolder(path).map { it.fileName }.sorted())
        assertEquals(listOf("A.JPG", "C.JPG"), db.imports().historyFor(listOf("A.JPG", "B.JPG", "C.JPG")).map { it.fileName }.sorted())
        assertEquals(listOf("A.JPG", "C.JPG"), taggedNames())
        val items = db.imports().items(jobId).associate { it.fileName to it.status }
        assertEquals(mapOf("A.JPG" to ImportItemStatus.Done, "B.JPG" to ImportItemStatus.Pending, "C.JPG" to ImportItemStatus.Done), items)
        assertEquals(ImportJobStatus.Cancelled, db.imports().job(jobId)!!.status)
    }

    /** A-12：再試行の回の途中でプロセスが落ちても、落ちる前のコピーはその回の分。前の回の分とは見分けられる */
    @Test
    fun 再試行の回で落ちて再開してから中止しても_前の回の分は残る() = runTest {
        val jobId = firstRoundFailsB()
        // 再試行の回：B をコピーして記録したところで、後始末の前に落ちた（仕事は実行中のまま）
        var stopped = false
        copier.onCopy = { if (it.fileName == "B.JPG") stopped = true }
        process.run(jobId, "w2", isStopped = { stopped }) { _, _ -> }
        db.imports().updateJob(db.imports().job(jobId)!!.copy(status = ImportJobStatus.Running))
        clock += 60_000

        // WorkManager が入れ直して再開した実行を、利用者が中止した
        userCancelProcess(setOf(jobId)).run(jobId, "w2", isStopped = { true }) { _, _ -> }

        assertEquals(listOf("A.JPG", "C.JPG"), source.queryFolder(path).map { it.fileName }.sorted())
        assertEquals(listOf("A.JPG", "C.JPG"), db.imports().historyFor(listOf("A.JPG", "B.JPG", "C.JPG")).map { it.fileName }.sorted())
        assertEquals(ImportItemStatus.Pending, db.imports().items(jobId).single { it.fileName == "B.JPG" }.status)
    }

    /** A-12：ワーカーが動いていないときの中止（ImportRunner.cancel から revert）も、同じ範囲を消す */
    @Test
    fun 再試行の回で落ちて再実行を待つ仕事を中止しても_前の回の分は残る() = runTest {
        val jobId = firstRoundFailsB()
        var stopped = false
        copier.onCopy = { if (it.fileName == "B.JPG") stopped = true }
        process.run(jobId, "w2", isStopped = { stopped }) { _, _ -> }
        db.imports().updateJob(db.imports().job(jobId)!!.copy(status = ImportJobStatus.Running))
        clock += 60_000

        userCancelProcess(setOf(jobId)).revert(jobId)

        assertEquals(listOf("A.JPG", "C.JPG"), source.queryFolder(path).map { it.fileName }.sorted())
        assertEquals(listOf("A.JPG", "C.JPG"), db.imports().historyFor(listOf("A.JPG", "B.JPG", "C.JPG")).map { it.fileName }.sorted())
        assertEquals(ImportItemStatus.Pending, db.imports().items(jobId).single { it.fileName == "B.JPG" }.status)
    }

    @Test
    fun 消せなかったファイルは取込済のまま残す() = runTest {
        val jobId = newJob(item("A.JPG", 100), item("B.JPG", 200))
        val p = userCancelProcess(setOf(jobId))
        copier.undeletable = setOf(100L)  // A（最初にコピーしたファイル）
        var stopped = false
        copier.onCopy = { if (it.fileName == "B.JPG") stopped = true }
        p.run(jobId, "w", isStopped = { stopped }) { _, _ -> }

        assertEquals(listOf("A.JPG"), source.queryFolder(path).map { it.fileName })
        assertEquals("残ったファイルは取込済のまま（二重に取り込まない）", listOf("A.JPG"), db.imports().historyFor(listOf("A.JPG", "B.JPG")).map { it.fileName })
        val items = db.imports().items(jobId).associateBy { it.fileName }
        assertEquals(ImportItemStatus.Done, items.getValue("A.JPG").status)
        assertEquals(ImportItemStatus.Pending, items.getValue("B.JPG").status)
    }

    @Test
    fun システムに止められたときは取り消さず_取り込み中のまま_入れ直されたら続きを取り込む() = runTest {
        // 利用者は中止していない（cancelledByUser が false）。コピーした分は残す
        val jobId = newJob(item("A.JPG", 100), item("B.JPG", 200))
        val p = userCancelProcess(emptySet())
        var stopped = false
        copier.onCopy = { if (it.fileName == "A.JPG") stopped = true }
        p.run(jobId, "w", isStopped = { stopped }) { _, _ -> }

        assertEquals(listOf("A.JPG"), source.queryFolder(path).map { it.fileName })
        assertEquals("中止とは書かない（A-3）", ImportJobStatus.Running, db.imports().job(jobId)!!.status)

        // WorkManager が入れ直した
        stopped = false
        copier.onCopy = {}
        assertTrue(p.run(jobId, "w", isStopped = { stopped }) { _, _ -> })
        assertEquals(listOf("A.JPG", "B.JPG"), copier.copiedNames)
        assertEquals(listOf("A.JPG", "B.JPG"), taggedNames())
        assertEquals(ImportJobStatus.Done, db.imports().job(jobId)!!.status)
    }

    // 機種ごとに分けて入れる（2026-12-31 に利用者が決めた。SPEC 4.2）

    private val otherPath = "DCIM/LtOther/"

    private suspend fun otherAlbum(): Long {
        source.folders[otherPath] = ArrayList()
        return db.albums().insert(AlbumEntity(bucketId = 2, relativePath = otherPath, createdAt = 0))
    }

    /** A は M の写真で仕事の取り込み先へ、B は Z の写真で other へ */
    private suspend fun splitJob(other: Long): Long = db.imports().createJob(
        ImportJobEntity(createdAt = createdAt, volumeId = "1411-C46D", destAlbumId = albumId, tagIds = "$tagId"),
        listOf(item("A.JPG", 100).copy(destAlbumId = albumId, cameraKey = "M"), item("B.JPG", 200).copy(destAlbumId = other, cameraKey = "Z")),
    )

    @Test
    fun 写真ごとの取り込み先に分けて入れ_それぞれの機種の取り込み先を覚える() = runTest {
        val other = otherAlbum()
        val jobId = splitJob(other)
        process.run(jobId, "w", isStopped = { false }) { _, _ -> }

        assertEquals(listOf("A.JPG"), source.queryFolder(path).map { it.fileName })
        assertEquals(listOf("B.JPG"), source.queryFolder(otherPath).map { it.fileName })
        assertEquals(mapOf("A.JPG" to albumId, "B.JPG" to other), db.imports().historyFor(listOf("A.JPG", "B.JPG")).associate { it.fileName to it.destAlbumId })
        assertEquals("どのアルバムの写真にもタグを付ける", 1, db.photos().allInAlbum(other).count { tagId in db.tags().tagIdsOf(it.id) })
        assertEquals(albumId, DestinationRepository(db).get("M"))
        assertEquals(other, DestinationRepository(db).get("Z"))
        assertEquals("カードの機種にも出す", setOf("M", "Z"), db.imports().observeVolumeCameras().first().map { it.cameraKey }.toSet())
    }

    @Test
    fun 全部の機種を_1_つにまとめて入れたら_取り込み先を覚えない() = runTest {
        val jobId = db.imports().createJob(
            ImportJobEntity(createdAt = createdAt, volumeId = "1411-C46D", destAlbumId = albumId),
            listOf(item("A.JPG", 100).copy(cameraKey = "M"), item("B.JPG", 200).copy(cameraKey = "Z")),
        )
        process.run(jobId, "w", isStopped = { false }) { _, _ -> }

        assertEquals(listOf("A.JPG", "B.JPG"), source.queryFolder(path).map { it.fileName })
        assertEquals(null, DestinationRepository(db).get("M"))
        assertEquals(null, DestinationRepository(db).get("Z"))
    }

    @Test
    fun 分けて入れる途中で落ちても_写真ごとの取り込み先と照らし合わせる() = runTest {
        val other = otherAlbum()
        val jobId = splitJob(other)
        db.imports().updateJob(db.imports().job(jobId)!!.copy(status = ImportJobStatus.Running))
        // B は other へコピーし終えたところで落ちた。A と同じ名前の書きかけが other にあっても、A の取り込み先ではないので触らない
        copier.own += DestFile(50, "B.JPG", 200, pending = false, addedAt = createdAt / 1000)
        copier.own += DestFile(51, "A.JPG", 100, pending = true, addedAt = createdAt / 1000)
        copier.ownFolder[50] = otherPath
        copier.ownFolder[51] = otherPath
        process.run(jobId, "w", isStopped = { false }) { _, _ -> }

        assertEquals("B はコピーし直さない", listOf("A.JPG"), copier.copiedNames)
        assertEquals(emptyList<Long>(), copier.deleted)
        assertEquals(other, db.imports().historyFor(listOf("B.JPG")).single().destAlbumId)
    }

    @Test
    fun 分けて入れる途中で中止したら_どのアルバムからも消す() = runTest {
        val other = otherAlbum()
        val jobId = splitJob(other)
        var stopped = false
        copier.onCopy = { if (it.fileName == "B.JPG") stopped = true }
        userCancelProcess(setOf(jobId)).run(jobId, "w", isStopped = { stopped }) { _, _ -> }

        assertEquals(emptyList<String>(), (source.queryFolder(path) + source.queryFolder(otherPath)).map { it.fileName })
        assertEquals(null, DestinationRepository(db).get("Z"))
    }

    /** 作り物の WorkManager。止められた仕事は、入れ直しを待っている（ENQUEUED） */
    private class WaitingQueue : ImportQueue {
        val states = HashMap<Long, List<WorkInfo.State>>()
        val enqueued = ArrayList<Long>()
        override suspend fun enqueue(jobId: Long) {
            enqueued += jobId
            states[jobId] = listOf(WorkInfo.State.ENQUEUED)
        }
        override fun cancel(jobId: Long) {
            states[jobId] = listOf(WorkInfo.State.CANCELLED)
        }
        override suspend fun states(jobId: Long) = states[jobId].orEmpty()
    }

    private suspend fun startAnother(runner: ImportRunner): ImportRunner.Start {
        val file = SdFile(Uri.parse("content://sd/A.JPG"), "A.JPG", "100TEST/A.JPG", "image/jpeg", 100, 5_000)
        val catalog = ImportCatalog(
            source = ImportSource("1411-C46D", "SD", Uri.parse("content://sd/tree")),
            shots = emptyList(), takenAt = emptyMap(), durations = emptyMap(), cameraKey = null, existingNames = emptyMap(), metaDone = true,
        )
        return runner.start(catalog, ImportPlanner.Plan(listOf(ImportPlanner.Copy(file, file.name)), emptyList()), albumId, emptyList())
    }

    /** A-3：Android に止められて、WorkManager が入れ直すのを待っているあいだも、取り込み中とみなす（2026-11-27 に利用者が決めた） */
    @Test
    fun 止められた仕事が入れ直しを待つあいだは_動いている仕事として返し_新しい仕事を作らない() = runTest {
        val queue = WaitingQueue()
        val runner = ImportRunner(db, queue, cleanUpOnStart = false)
        val jobId = newJob(item("A.JPG", 100), item("B.JPG", 200))
        var stopped = false
        copier.onCopy = { if (it.fileName == "A.JPG") stopped = true }
        process.run(jobId, "w", isStopped = { stopped }) { _, _ -> }
        queue.states[jobId] = listOf(WorkInfo.State.ENQUEUED)

        assertEquals(jobId, runner.activeJob())
        val r = startAnother(runner)
        assertEquals(jobId, r.jobId)
        assertFalse("同じ写真を二重にコピーしない", r.created)
        assertTrue(queue.enqueued.isEmpty())
    }

    /** A-3：止められて入れ直しを待つ仕事を、利用者が中止した（ワーカーは動いていないので、ImportRunner が取り消す） */
    @Test
    fun 止められて入れ直しを待つ仕事を中止したら_取り込んだ分を消して中止で終わる() = runTest {
        val queue = WaitingQueue()
        lateinit var runner: ImportRunner
        val p = ImportProcess(
            db, copier, indexer, tags, DestinationRepository(db), onFinished = { refreshed++ }, now = { clock },
            cancelledByUser = { runner.cancelledByUser(it) },
        )
        runner = ImportRunner(db, queue, cleanUpOnStart = false, revert = { p.revert(it) })
        val jobId = newJob(item("A.JPG", 100), item("B.JPG", 200))
        assertTrue(runner.begin(jobId))
        var stopped = false
        copier.onCopy = { if (it.fileName == "A.JPG") stopped = true }
        p.run(jobId, "w", isStopped = { stopped }) { _, _ -> }
        runner.end(jobId)
        queue.states[jobId] = listOf(WorkInfo.State.ENQUEUED)

        runner.cancel(jobId)

        assertEquals(emptyList<String>(), source.queryFolder(path).map { it.fileName })
        assertEquals(0, db.imports().historyFor(listOf("A.JPG", "B.JPG")).size)
        assertEquals(ImportJobStatus.Cancelled, db.imports().job(jobId)!!.status)
        assertNull(runner.activeJob())
    }

    @Test
    fun 中止のあとの進み具合の知らせが失敗しても_後始末をする() = runTest {
        val jobId = newJob(item("A.JPG", 100), item("B.JPG", 200))
        var stopped = false
        copier.onCopy = { if (it.fileName == "A.JPG") stopped = true }
        // 止められたあとの setForeground が、取り消しではない例外を投げた
        val result = runCatching { process.run(jobId, "w", isStopped = { stopped }) { done, _ -> if (done > 0 && stopped) error("foreground") } }

        assertTrue(result.isSuccess)
        assertEquals("止められた仕事は、取り込み中のまま", ImportJobStatus.Running, db.imports().job(jobId)!!.status)
        assertEquals(listOf("A.JPG"), taggedNames())
    }

    @Test
    fun 落ちたあとの再実行では_公開まで終えたファイルをコピーし直さず_書きかけを消す() = runTest {
        val jobId = newJob(item("A.JPG", 100), item("B.JPG", 200), item("C.JPG", 300))
        // 前の実行：A はコピーと公開まで終えたが、記録の前に落ちた。B は書きかけ（IS_PENDING=1）で落ちた
        addFile(50, path, "A.JPG", 100)
        copier.own += DestFile(50, "A.JPG", 100, pending = false, addedAt = createdAt / 1000 + 5)
        copier.own += DestFile(51, "B.JPG", 37, pending = true, addedAt = createdAt / 1000 + 6)

        assertTrue(process.run(jobId, "w", isStopped = { false }) { _, _ -> })

        assertEquals("A はコピーし直さない", listOf("B.JPG", "C.JPG"), copier.copiedNames)
        assertEquals("書きかけを消す", listOf(51L), copier.deleted)
        val a = db.imports().items(jobId).single { it.fileName == "A.JPG" }
        assertEquals(ImportItemStatus.Done, a.status)
        assertEquals(50L, a.destMediaStoreId)
        assertEquals(3, db.imports().historyFor(listOf("A.JPG", "B.JPG", "C.JPG")).size)
        assertEquals(ImportJobStatus.Done, db.imports().job(jobId)!!.status)
        assertEquals(listOf("A.JPG", "B.JPG", "C.JPG"), taggedNames())
    }

    /** F1：落ちた実行は後始末（finish）まで進まないので、そこでコピーした分には誰もタグを付けていない */
    @Test
    fun 落ちる前にコピーした分にも_やり直しのあとでタグを付ける() = runTest {
        val jobId = newJob(item("A.JPG", 100), item("B.JPG", 200), item("C.JPG", 300))
        // 前の実行：A と B をコピーして記録したが、後始末の前に落ちた（仕事は Running のまま）
        addFile(50, path, "A.JPG", 100)
        addFile(51, path, "B.JPG", 200)
        for (it in db.imports().items(jobId).filter { it.fileName != "C.JPG" }) {
            val dest = if (it.fileName == "A.JPG") 50L else 51L
            db.imports().updateItem(it.copy(status = ImportItemStatus.Done, destMediaStoreId = dest))
            db.imports().insertHistory(listOf(ImportHistoryEntity(
                volumeId = "1411-C46D", sourcePath = it.sourcePath, fileName = it.fileName, sizeBytes = it.sizeBytes, takenAt = it.takenAt,
                importedAt = clock, destAlbumId = albumId, destFileName = it.fileName, destMediaStoreId = dest,
            )))
        }
        db.imports().updateJob(db.imports().job(jobId)!!.copy(status = ImportJobStatus.Running, workId = "w0"))
        // A には（索引の更新のあとで）タグが付いていた。同じタグを二度付けても壊れない
        indexer.sync()
        val a = db.photos().byMediaStoreId(50)!!
        tags.add(tagId, listOf(a.id))

        assertTrue(process.run(jobId, "w1", isStopped = { false }) { _, _ -> })

        assertEquals(listOf("C.JPG"), copier.copiedNames)
        assertEquals(listOf("A.JPG", "B.JPG", "C.JPG"), taggedNames())
        assertEquals(1, db.tags().linksOf(listOf(a.id)).size)
        assertEquals(ImportJobStatus.Done, db.imports().job(jobId)!!.status)
    }

    /** F1 の範囲：後始末まで進んだ実行の分は、再試行でタグを付け直さない（利用者が外したタグが戻らないように） */
    @Test
    fun 失敗分の再試行では_前の実行で取り込んで外したタグを付け直さない() = runTest {
        val jobId = newJob(item("A.JPG", 100), item("B.JPG", 200))
        copier.failNames = setOf("B.JPG")
        assertTrue(process.run(jobId, "w0", isStopped = { false }) { _, _ -> })
        assertEquals(ImportJobStatus.Failed, db.imports().job(jobId)!!.status)
        assertEquals(listOf("A.JPG"), taggedNames())
        tags.remove(tagId, listOf(db.photos().allInAlbum(albumId).single().id))

        copier.failNames = emptySet()
        db.imports().resetFailed(jobId)
        assertTrue(process.run(jobId, "w1", isStopped = { false }) { _, _ -> })

        assertEquals(listOf("B.JPG"), taggedNames())
        assertEquals(ImportJobStatus.Done, db.imports().job(jobId)!!.status)
    }

    /** F6：中止が、ワーカーが始まる前に DB に届いた（WorkManager の取り消しと、ワーカーの起動が重なった） */
    @Test
    fun 始まる前に中止した仕事は_ワーカーが動いてもコピーせず_中止のまま() = runTest {
        val jobId = newJob(item("A.JPG", 100))
        db.imports().updateJob(db.imports().job(jobId)!!.copy(status = ImportJobStatus.Cancelled))

        assertTrue(process.run(jobId, "w", isStopped = { false }) { _, _ -> })

        assertTrue(copier.copiedNames.isEmpty())
        assertEquals(ImportJobStatus.Cancelled, db.imports().job(jobId)!!.status)
        assertEquals(ImportItemStatus.Pending, db.imports().items(jobId).single().status)
    }

    /** F6・A-4：ImportRunner.cancel が、ワーカーの動いていない仕事に書く印。待ちの仕事にも、落ちて再実行を待っている実行中の仕事にも付く */
    @Test
    fun 中止の印が付いた仕事は_ワーカーが動いてもコピーせず_中止のまま() = runTest {
        val queued = newJob(item("A.JPG", 100))
        assertEquals(1, db.imports().cancelIdle(queued))
        assertEquals(ImportJobStatus.Cancelled, db.imports().job(queued)!!.status)
        assertTrue(process.run(queued, "w", isStopped = { false }) { _, _ -> })
        assertTrue("ワーカーが重なって動いてもコピーしない", copier.copiedNames.isEmpty())
        assertEquals(ImportJobStatus.Cancelled, db.imports().job(queued)!!.status)

        val stalled = newJob(item("B.JPG", 200))
        db.imports().updateJob(db.imports().job(stalled)!!.copy(status = ImportJobStatus.Running, workId = "w0"))
        assertEquals(1, db.imports().cancelIdle(stalled))
        assertTrue(process.run(stalled, "w0", isStopped = { false }) { _, _ -> })
        assertTrue(copier.copiedNames.isEmpty())
        assertEquals(ImportJobStatus.Cancelled, db.imports().job(stalled)!!.status)

        assertEquals("終わった仕事には付けない", 0, db.imports().cancelIdle(stalled))
    }

    /** A-4：プロセスが落ちて再実行を待っている仕事を、利用者が中止した（ワーカーは動かないので ImportRunner が呼ぶ） */
    @Test
    fun 動いていない仕事の取り消しは_前の実行で取り込んだ分と_記録し損ねた分と_書きかけを消す() = runTest {
        val jobId = newJob(item("A.JPG", 100), item("B.JPG", 200), item("C.JPG", 300))
        // 前の実行：A はコピーして記録した。B は公開まで終えたが記録の前に、C は書きかけで落ちた
        var stopped = false
        copier.onCopy = { if (it.fileName == "A.JPG") stopped = true }
        process.run(jobId, "w0", isStopped = { stopped }) { _, _ -> }
        db.imports().updateJob(db.imports().job(jobId)!!.copy(status = ImportJobStatus.Running))
        addFile(60, path, "B.JPG", 200)
        copier.own += DestFile(60, "B.JPG", 200, pending = false, addedAt = createdAt / 1000 + 5)
        copier.own += DestFile(61, "C.JPG", 37, pending = true, addedAt = createdAt / 1000 + 6)
        val before = refreshed

        userCancelProcess(setOf(jobId)).revert(jobId)

        assertEquals(listOf("A.JPG"), copier.copiedNames)
        assertEquals("取り込み先に残らない", emptyList<String>(), source.queryFolder(path).map { it.fileName })
        assertEquals(setOf(100L, 60L, 61L), copier.deleted.toSet())
        assertEquals("取込済の記録を消す", 0, db.imports().historyFor(listOf("A.JPG", "B.JPG", "C.JPG")).size)
        assertEquals("行は待ちに戻す", setOf(ImportItemStatus.Pending), db.imports().items(jobId).map { it.status }.toSet())
        assertEquals("一覧にも残らない", emptyList<String>(), db.photos().allInAlbum(albumId).filter { it.missingSince == null }.map { it.fileName })
        assertEquals("取り込み元の一覧を読み直す", before + 1, refreshed)
    }

    @Test
    fun 残った仕事は_WorkManager_の側で終わっているかないときだけ片づける() {
        assertEquals(null, ImportRunner.staleStatus(listOf(WorkInfo.State.ENQUEUED)))
        assertEquals(null, ImportRunner.staleStatus(listOf(WorkInfo.State.RUNNING)))
        assertEquals(null, ImportRunner.staleStatus(listOf(WorkInfo.State.CANCELLED, WorkInfo.State.ENQUEUED)))
        assertEquals(ImportJobStatus.Cancelled, ImportRunner.staleStatus(listOf(WorkInfo.State.CANCELLED)))
        assertEquals(ImportJobStatus.Cancelled, ImportRunner.staleStatus(emptyList()))
        assertEquals(ImportJobStatus.Failed, ImportRunner.staleStatus(listOf(WorkInfo.State.FAILED)))
    }

    @Test
    fun 残った仕事を片づけるとき_その間に終わった仕事には触れない() = runTest {
        val jobId = newJob(item("A.JPG", 100))
        assertEquals(listOf(jobId), db.imports().unfinishedJobs(createdAt + 1).map { it.id })
        assertTrue("作ってすぐの仕事は対象にしない", db.imports().unfinishedJobs(createdAt).isEmpty())
        db.imports().updateJob(db.imports().job(jobId)!!.copy(status = ImportJobStatus.Done))
        assertEquals(0, db.imports().closeUnfinished(jobId, ImportJobStatus.Cancelled))
        assertEquals(ImportJobStatus.Done, db.imports().job(jobId)!!.status)
    }

    /** P1：中止で終わった仕事の「続きから取り込む」（再試行）。残りだけをコピーし、利用者が外したタグを戻さない（F1 の注意） */
    @Test
    fun 中止したあと続きから取り込むと_残りだけをコピーし_外したタグを戻さない() = runTest {
        val enqueued = ArrayList<Long>()
        val runner = ImportRunner(db, object : ImportQueue {
            override suspend fun enqueue(jobId: Long) { enqueued += jobId }
            override fun cancel(jobId: Long) {}
            override suspend fun states(jobId: Long) = emptyList<WorkInfo.State>()
        }, cleanUpOnStart = false)
        val jobId = newJob(item("A.JPG", 100), item("B.JPG", 200), item("C.JPG", 300))
        var stopped = false
        copier.onCopy = { if (it.fileName == "B.JPG") stopped = true }
        // Android に止められ、WorkManager の側では仕事が見つからなくなった（再試行の前の片づけで中止になる）
        assertTrue(process.run(jobId, "w0", isStopped = { stopped }) { _, _ -> })
        assertEquals(ImportJobStatus.Running, db.imports().job(jobId)!!.status)
        assertEquals(listOf("A.JPG", "B.JPG"), taggedNames())
        // 中止の画面を見ているあいだに、A のタグを外した
        tags.remove(tagId, listOf(db.photos().allInAlbum(albumId).single { it.fileName == "A.JPG" }.id))

        assertTrue(runner.retry(jobId))
        assertEquals(listOf(jobId), enqueued)
        stopped = false
        assertTrue(process.run(jobId, "w1", isStopped = { stopped }) { _, _ -> })

        assertEquals("二重にコピーしない", listOf("A.JPG", "B.JPG", "C.JPG"), copier.copiedNames)
        assertEquals(3, db.imports().historyFor(listOf("A.JPG", "B.JPG", "C.JPG")).size)
        assertEquals("外したタグは戻さない", listOf("B.JPG", "C.JPG"), taggedNames())
        assertEquals(ImportJobStatus.Done, db.imports().job(jobId)!!.status)
    }

    /**
     * A-3 の前の形で止められた仕事（中止と書き、workId を残していた）が DB に残っていた。中止の仕事は、再試行（待ちに戻す）でしか動かさない。
     * WorkManager が入れ直しても動かず、ほかの取り込みと同じ写真を二重にコピーしない。残りの写真は、インポートで新規として選び直せる
     */
    @Test
    fun 前の形で止められた中止の仕事は_入れ直されても動かない() = runTest {
        val jobId = newJob(item("A.JPG", 100))
        db.imports().updateJob(db.imports().job(jobId)!!.copy(status = ImportJobStatus.Cancelled, workId = "w0"))

        assertTrue(process.run(jobId, "w0", isStopped = { false }) { _, _ -> })

        assertTrue(copier.copiedNames.isEmpty())
        assertEquals(ImportJobStatus.Cancelled, db.imports().job(jobId)!!.status)
    }
}
