package io.github.lighttable.importer

import android.app.Application
import android.net.Uri
import androidx.room.Room
import androidx.work.WorkInfo
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.ImportItemEntity
import io.github.lighttable.data.db.ImportItemStatus
import io.github.lighttable.data.db.ImportJobEntity
import io.github.lighttable.data.db.ImportJobStatus
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.importer.sd.ImportSource
import io.github.lighttable.importer.sd.SdFile
import kotlinx.coroutines.test.runTest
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

/** 取り込みを 2 つ同時に走らせないことと、中止した仕事の続き（docs/ideas/04-plan.md の P1） */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class ImportRunnerTest {

    /** 作り物の WorkManager。仕事ごとの状態を持つ */
    private class FakeQueue : ImportQueue {
        val states = HashMap<Long, List<WorkInfo.State>>()
        val enqueued = ArrayList<Long>()
        val cancelled = ArrayList<Long>()
        override suspend fun enqueue(jobId: Long) {
            enqueued += jobId
            states[jobId] = listOf(WorkInfo.State.ENQUEUED)
        }
        override fun cancel(jobId: Long) {
            cancelled += jobId
            states[jobId] = listOf(WorkInfo.State.CANCELLED)
        }
        override suspend fun states(jobId: Long) = states[jobId].orEmpty()
    }

    private lateinit var db: LtDatabase
    private val queue = FakeQueue()
    private lateinit var runner: ImportRunner
    private var albumId = 0L

    @Before
    fun setUp() = runTest {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LtDatabase::class.java).allowMainThreadQueries().build()
        runner = ImportRunner(db, queue, cleanUpOnStart = false)
        albumId = db.albums().insert(AlbumEntity(bucketId = 1, relativePath = "DCIM/LtTest/", createdAt = 0))
    }

    @After
    fun tearDown() = db.close()

    private fun item(name: String, status: ImportItemStatus = ImportItemStatus.Pending) = ImportItemEntity(
        jobId = 0, sourceUri = "content://sd/$name", sourcePath = "DCIM/100TEST/$name", fileName = name, destFileName = name,
        mimeType = "image/jpeg", sizeBytes = 100, takenAt = 5_000, status = status,
    )

    private suspend fun newJob(status: ImportJobStatus, vararg items: ImportItemEntity, workId: String? = null): Long {
        val id = db.imports().createJob(ImportJobEntity(createdAt = 1, volumeId = "1411-C46D", destAlbumId = albumId, tagIds = "", cameraKey = null), items.toList())
        db.imports().updateJob(db.imports().job(id)!!.copy(status = status, workId = workId))
        return id
    }

    private fun sdFile(name: String) = SdFile(Uri.parse("content://sd/$name"), name, "100TEST/$name", "image/jpeg", 100, 5_000)

    /** SD の写真 1 枚を取り込む仕事を始める。left は v1 では取り込めず SD に残るファイル */
    private suspend fun startNew(left: List<SdFile> = emptyList()): ImportRunner.Start {
        val file = sdFile("N.JPG")
        val catalog = ImportCatalog(
            source = ImportSource("1411-C46D", "SD", Uri.parse("content://sd/tree")),
            shots = emptyList(), takenAt = emptyMap(), durations = emptyMap(), cameraKey = null, existingNames = emptyMap(), metaDone = true,
        )
        return runner.start(catalog, ImportPlanner.Plan(listOf(ImportPlanner.Copy(file, file.name)), left), albumId, emptyList())
    }

    /** J-2：ライブラリや通知から入り直した進捗の画面も、仕事から読んで「SD に残っています」を出す */
    @Test
    fun 仕事に_SD_に残るファイルの数と形式を書く() = runTest {
        val r = startNew(left = listOf(sdFile("IMG_1.CR3"), sdFile("IMG_2.cr3"), sdFile("V.MOV")))
        val job = db.imports().job(r.jobId)!!
        assertEquals(3, job.leftCount)
        assertEquals("CR3・MOV", job.leftLabel)
    }

    @Test
    fun SD_に残るファイルがなければ_仕事の数は_0() = runTest {
        val job = db.imports().job(startNew().jobId)!!
        assertEquals(0, job.leftCount)
        assertEquals("", job.leftLabel)
    }

    @Test
    fun 中止で待ちのまま残った行も_続きから取り込める() = runTest {
        val jobId = newJob(ImportJobStatus.Cancelled, item("A.JPG", ImportItemStatus.Done), item("B.JPG"), item("C.JPG", ImportItemStatus.Failed), workId = "w0")

        assertTrue(runner.retry(jobId))

        assertEquals(listOf(jobId), queue.enqueued)
        assertEquals(ImportJobStatus.Queued, db.imports().job(jobId)!!.status)
        val items = db.imports().items(jobId).associate { it.fileName to it.status }
        assertEquals("済んだ行はそのまま", ImportItemStatus.Done, items["A.JPG"])
        assertEquals(ImportItemStatus.Pending, items["B.JPG"])
        assertEquals("失敗した行も待ちに戻す", ImportItemStatus.Pending, items["C.JPG"])
    }

    /** A-12：再試行は新しい回。中止で消すのは、この時刻から取り込んだ分だけ（ImportProcess.undo） */
    @Test
    fun 再試行は_仕事の時刻を今にして新しい回を始める() = runTest {
        val r = ImportRunner(db, queue, cleanUpOnStart = false, now = { 5_000_000L })
        val jobId = newJob(ImportJobStatus.Failed, item("A.JPG", ImportItemStatus.Done), item("B.JPG", ImportItemStatus.Failed), workId = "w0")

        assertTrue(r.retry(jobId))

        assertEquals(5_000_000L, db.imports().job(jobId)!!.createdAt)
    }

    @Test
    fun 失敗がなく_待ちの行だけが残った中止の仕事も_続きから取り込める() = runTest {
        val jobId = newJob(ImportJobStatus.Cancelled, item("A.JPG", ImportItemStatus.Done), item("B.JPG"), workId = "w0")
        assertTrue(runner.retry(jobId))
        assertEquals(listOf(jobId), queue.enqueued)
        assertEquals(ImportJobStatus.Queued, db.imports().job(jobId)!!.status)
    }

    @Test
    fun 始まる前に中止した仕事も_続きから取り込める() = runTest {
        // cancelIdle の印（Cancelled で workId が空）。待ちに戻せば、ワーカーは markRunning で始められる
        val jobId = newJob(ImportJobStatus.Queued, item("A.JPG"))
        runner.cancel(jobId)
        assertEquals(ImportJobStatus.Cancelled, db.imports().job(jobId)!!.status)

        assertTrue(runner.retry(jobId))
        assertEquals(ImportJobStatus.Queued, db.imports().job(jobId)!!.status)
        assertEquals(1, db.imports().markRunning(jobId, "w1"))
    }

    @Test
    fun 残りのない仕事は_続きを始めない() = runTest {
        val jobId = newJob(ImportJobStatus.Cancelled, item("A.JPG", ImportItemStatus.Done), workId = "w0")
        assertFalse(runner.retry(jobId))
        assertTrue(queue.enqueued.isEmpty())
        assertEquals(ImportJobStatus.Cancelled, db.imports().job(jobId)!!.status)
    }

    @Test
    fun 動いている仕事があるあいだは_新しい仕事を作らず_その仕事を返す() = runTest {
        val running = newJob(ImportJobStatus.Running, item("A.JPG"), workId = "w0")
        queue.states[running] = listOf(WorkInfo.State.RUNNING)

        assertEquals(running, runner.activeJob())
        val r = startNew()

        assertEquals(running, r.jobId)
        assertFalse(r.created)
        assertTrue("WorkManager に渡さない", queue.enqueued.isEmpty())
        assertNull("仕事を作らない", db.imports().job(running + 1))
    }

    @Test
    fun 待ちの仕事があるあいだも_新しい仕事を作らない() = runTest {
        val queued = newJob(ImportJobStatus.Queued, item("A.JPG"))
        queue.states[queued] = listOf(WorkInfo.State.ENQUEUED)
        val r = startNew()
        assertEquals(queued, r.jobId)
        assertFalse(r.created)
    }

    @Test
    fun 動いている仕事がなければ_新しい仕事を作って渡す() = runTest {
        newJob(ImportJobStatus.Done, item("A.JPG", ImportItemStatus.Done))
        val r = startNew()
        assertTrue(r.created)
        assertEquals(listOf(r.jobId), queue.enqueued)
        assertEquals(r.jobId, runner.activeJob())
    }

    @Test
    fun WorkManager_の側で終わっている残った仕事は_片づけてから新しい仕事を作る() = runTest {
        // 前のプロセスで落ちた仕事（WorkManager では取り消し済み・見つからない）。closeStale と同じ扱い
        val stale = newJob(ImportJobStatus.Running, item("A.JPG"), workId = "w0")
        queue.states[stale] = listOf(WorkInfo.State.CANCELLED)
        val lost = newJob(ImportJobStatus.Queued, item("B.JPG"))

        val r = startNew()

        assertTrue(r.created)
        assertEquals(ImportJobStatus.Cancelled, db.imports().job(stale)!!.status)
        assertEquals(ImportJobStatus.Cancelled, db.imports().job(lost)!!.status)
    }

    @Test
    fun 中止を頼んで後始末をしているあいだの仕事は_動いているものとみなす() = runTest {
        // 中止すると WorkManager ではすぐ取り消し済みになるが、ワーカーはコピー中の 1 枚と後始末を終えるまで動いている
        val jobId = newJob(ImportJobStatus.Running, item("A.JPG"), workId = "w0")
        queue.states[jobId] = listOf(WorkInfo.State.RUNNING)
        assertTrue(runner.begin(jobId))
        runner.cancel(jobId)

        assertEquals(jobId, runner.activeJob())
        assertEquals("片づけない", ImportJobStatus.Running, db.imports().job(jobId)!!.status)
        val r = startNew()
        assertFalse(r.created)

        // ワーカーが後始末を終えて中止と書いたら、もう動いていない
        db.imports().updateJob(db.imports().job(jobId)!!.copy(status = ImportJobStatus.Cancelled))
        assertNull(runner.activeJob())
    }

    /** A-4：プロセスが落ちて、WorkManager の再実行を待っている仕事（DB では実行中） */
    @Test
    fun 再実行を待っている実行中の仕事を中止したら_中止で終わり_動いている仕事はなくなる() = runTest {
        val jobId = newJob(ImportJobStatus.Running, item("A.JPG", ImportItemStatus.Done), item("B.JPG"), workId = "w0")
        queue.states[jobId] = listOf(WorkInfo.State.ENQUEUED)

        runner.cancel(jobId)

        assertEquals(listOf(jobId), queue.cancelled)
        assertEquals(ImportJobStatus.Cancelled, db.imports().job(jobId)!!.status)
        assertNull("終わらない進捗の画面を出さない", runner.activeJob())
        assertEquals("ワーカーが重なって始まっても動かない", 0, db.imports().markRunning(jobId, "w0"))
    }

    @Test
    fun 動いていない仕事の中止は_取り込んだ分を取り消してから中止と書く() = runTest {
        val reverted = ArrayList<Pair<Long, ImportJobStatus>>()
        val r = ImportRunner(db, queue, cleanUpOnStart = false, revert = { reverted += it to db.imports().job(it)!!.status })
        val jobId = newJob(ImportJobStatus.Running, item("A.JPG", ImportItemStatus.Done), item("B.JPG"), workId = "w0")
        queue.states[jobId] = listOf(WorkInfo.State.ENQUEUED)

        r.cancel(jobId)

        assertEquals("取り消すあいだは、まだ動いているものとみなす", listOf(jobId to ImportJobStatus.Running), reverted)
        assertEquals(ImportJobStatus.Cancelled, db.imports().job(jobId)!!.status)
        assertTrue("取り消し終えたら、インポートの画面へ戻る（進捗の画面が見る印）", r.cancelledByUser(jobId))
        assertFalse("あとから始まったワーカーは何もしない", r.begin(jobId))
    }

    @Test
    fun ワーカーが動いている仕事の中止は_ワーカーに任せる() = runTest {
        val reverted = ArrayList<Long>()
        val r = ImportRunner(db, queue, cleanUpOnStart = false, revert = { reverted += it })
        val jobId = newJob(ImportJobStatus.Running, item("A.JPG"), workId = "w0")
        queue.states[jobId] = listOf(WorkInfo.State.RUNNING)
        assertTrue(r.begin(jobId))

        r.cancel(jobId)

        assertTrue(reverted.isEmpty())
        assertEquals("ワーカーが中止を受けて書く", ImportJobStatus.Running, db.imports().job(jobId)!!.status)
        assertEquals(jobId, r.activeJob())
        r.end(jobId)
    }

    /** A-3：ワーカーが「Android に止められた」と決めて後始末をしているところへ、利用者の中止が届いた。ワーカーは取り消さないので、終わったら ImportRunner が取り消す */
    @Test
    fun 止められたワーカーの後始末中に届いた中止は_ワーカーが終わってから取り消す() = runTest {
        val reverted = ArrayList<Long>()
        val r = ImportRunner(db, queue, cleanUpOnStart = false, revert = { reverted += it })
        val jobId = newJob(ImportJobStatus.Running, item("A.JPG", ImportItemStatus.Done), item("B.JPG"), workId = "w0")
        queue.states[jobId] = listOf(WorkInfo.State.RUNNING)
        assertTrue(r.begin(jobId))

        r.cancel(jobId)
        assertTrue("ワーカーが動いているあいだは任せる", reverted.isEmpty())
        // ワーカーは止められたとして後始末を終えた（仕事は実行中のまま）
        r.end(jobId)

        assertEquals(listOf(jobId), reverted)
        assertEquals(ImportJobStatus.Cancelled, db.imports().job(jobId)!!.status)
        assertNull(r.activeJob())
    }

    @Test
    fun ワーカーが中止を受けて取り消したあとは_終わっても取り消し直さない() = runTest {
        val reverted = ArrayList<Long>()
        val r = ImportRunner(db, queue, cleanUpOnStart = false, revert = { reverted += it })
        val jobId = newJob(ImportJobStatus.Running, item("A.JPG"), workId = "w0")
        assertTrue(r.begin(jobId))
        r.cancel(jobId)
        db.imports().updateJob(db.imports().job(jobId)!!.copy(status = ImportJobStatus.Cancelled))

        r.end(jobId)

        assertTrue(reverted.isEmpty())
    }

    @Test
    fun 終わった仕事に中止が遅れて届いても_取り消さない() = runTest {
        val reverted = ArrayList<Long>()
        val r = ImportRunner(db, queue, cleanUpOnStart = false, revert = { reverted += it })
        val jobId = newJob(ImportJobStatus.Done, item("A.JPG", ImportItemStatus.Done), workId = "w0")
        queue.states[jobId] = listOf(WorkInfo.State.SUCCEEDED)

        r.cancel(jobId)

        assertTrue(reverted.isEmpty())
        assertEquals(ImportJobStatus.Done, db.imports().job(jobId)!!.status)
    }

    @Test
    fun ほかの仕事が動いているあいだは_続きを始めない() = runTest {
        val running = newJob(ImportJobStatus.Running, item("A.JPG"), workId = "w0")
        queue.states[running] = listOf(WorkInfo.State.RUNNING)
        val cancelled = newJob(ImportJobStatus.Cancelled, item("B.JPG"), workId = "w1")

        assertFalse(runner.retry(cancelled))
        assertTrue(queue.enqueued.isEmpty())
        assertEquals(ImportJobStatus.Cancelled, db.imports().job(cancelled)!!.status)
    }
}
