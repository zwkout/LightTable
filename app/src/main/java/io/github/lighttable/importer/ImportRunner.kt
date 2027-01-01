package io.github.lighttable.importer

import android.content.Context
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import io.github.lighttable.data.db.ImportItemEntity
import io.github.lighttable.data.db.ImportItemStatus
import io.github.lighttable.data.db.ImportJobEntity
import io.github.lighttable.data.db.ImportJobStatus
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.importer.sd.SdFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 取り込みの仕事を渡す先（WorkManager）。テストでは作り物に差し替える */
interface ImportQueue {
    /**
     * 仕事を渡す（同じ仕事がまだ待っているか動いていれば何もしない）。
     * 渡し終えてから戻る（戻った直後の [states] に、渡した仕事が出ているように。出ていないと、残った仕事と見誤る）
     */
    suspend fun enqueue(jobId: Long)

    fun cancel(jobId: Long)

    /** WorkManager での仕事の状態。見つからなければ空 */
    suspend fun states(jobId: Long): List<WorkInfo.State>
}

/** WorkManager に渡す。仕事ごとに別名の unique work にする */
class WorkManagerQueue(private val context: Context) : ImportQueue {
    override suspend fun enqueue(jobId: Long) {
        val request = OneTimeWorkRequestBuilder<ImportWorker>()
            .setInputData(workDataOf(ImportWorker.KEY_JOB to jobId))
            // 待たずに始める（枠がなければ普通の仕事として始める）
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        // WorkManager は別のスレッドで記録するので、記録が済むまで待つ
        WorkManager.getInstance(context).enqueueUniqueWork(workName(jobId), ExistingWorkPolicy.KEEP, request).await()
    }

    override fun cancel(jobId: Long) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(jobId))
    }

    override suspend fun states(jobId: Long): List<WorkInfo.State> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(workName(jobId)).first().map { it.state }

    private fun workName(jobId: Long) = "import-$jobId"
}

/**
 * 取り込みの仕事を作って WorkManager に渡す。再試行・続きと中止もここ。作ったとき（アプリの起動時）に、残った仕事を片づける。
 * 取り込みは 1 つずつ：待っているか動いている仕事があるあいだは、新しい仕事を作らず、続きも始めない（同じ写真を二重にコピーしないため）
 */
class ImportRunner(
    private val db: LtDatabase,
    private val queue: ImportQueue,
    /** 作ったときに、残った仕事を片づける（テストでは切る） */
    cleanUpOnStart: Boolean = true,
    /**
     * ワーカーが動いていない仕事を、利用者の中止で取り消す（ImportProcess.revert）。
     * 動いている仕事の中止と同じく、この仕事で取り込んだファイルと取込済の記録を消す
     */
    private val revert: suspend (jobId: Long) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    constructor(context: Context, db: LtDatabase, revert: suspend (jobId: Long) -> Unit) :
        this(db, WorkManagerQueue(context.applicationContext), revert = revert)

    /** 動いている仕事の確かめと、仕事を作って渡すまでを 1 つずつ行う（2 回押しても仕事が 2 つにならないように） */
    private val lock = Mutex()

    /**
     * このプロセスで中止を頼んだ仕事。WorkManager ではすぐ取り消し済みになるが、ワーカーはコピー中の 1 枚と後始末を終えるまで動いている。
     * そのあいだは動いているものとみなす（ワーカーが中止と書けば、待ち・実行中の一覧から外れる）
     */
    private val cancelling: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    /**
     * このプロセスでワーカーが動かしている仕事（begin から end まで）。中止のとき、ワーカーに任せるか、ここで取り消すかを分ける。
     * cancelling と一緒に、synchronized(working) の中で見て書く（中止とワーカーの始まりが重なっても、どちらか一方だけが受け持つ）
     */
    private val working = HashSet<Long>()

    init {
        if (cleanUpOnStart) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching { closeStale() }.onFailure { Log.w(TAG, "残った仕事を片づけられない", it) }
            }
        }
    }

    /** 始めた仕事。created が false なら、ほかの仕事が待っているか動いていたので作っていない（jobId はその仕事） */
    data class Start(val jobId: Long, val created: Boolean)

    /**
     * 計画から仕事を作って始める。positions はファイルごとに書く位置（位置ログで照合できたものだけ）。
     * 機種ごとに分けて入れるときは、destAlbumId はいちばん多く入れるアルバムで、写真ごとの取り込み先は計画（Copy.albumId）から行に書く
     */
    suspend fun start(
        catalog: ImportCatalog,
        plan: ImportPlanner.Plan<SdFile>,
        destAlbumId: Long,
        tagIds: Collection<Long>,
        positions: Map<SdFile, Pair<Double, Double>> = emptyMap(),
    ): Start = lock.withLock {
        active()?.let { return@withLock Start(it, created = false) }
        val shotTime = catalog.shots.flatMap { s -> s.files.map { it to catalog.takenAt[s.primary] } }.toMap()
        // 機種は、全部の機種を並べているときだけ行に書く（1 つの機種なら仕事に書く）
        val camera = if (catalog.cameraKey != null) emptyMap() else catalog.shots.flatMap { s -> s.files.map { it to catalog.shotCameras[s.primary] } }.toMap()
        val job = ImportJobEntity(
            createdAt = now(),
            volumeId = catalog.source.id,
            destAlbumId = destAlbumId,
            tagIds = tagIds.joinToString(","),
            cameraKey = catalog.cameraKey,
            leftCount = plan.leftOnCard.size,
            leftLabel = ImportPlanner.leftLabel(plan.leftOnCard.map { it.name }),
        )
        val items = plan.copies.map { c ->
            ImportItemEntity(
                jobId = 0,
                sourceUri = c.file.uri.toString(),
                sourcePath = c.file.path,
                fileName = c.file.name,
                destFileName = c.destName,
                mimeType = c.file.mimeType,
                sizeBytes = c.file.sizeBytes,
                takenAt = shotTime[c.file],
                latitude = positions[c.file]?.first,
                longitude = positions[c.file]?.second,
                destAlbumId = c.albumId.takeIf { catalog.dest is ImportDest.PerCamera },
                cameraKey = camera[c.file],
            )
        }
        val id = db.imports().createJob(job, items)
        queue.enqueue(id)
        Start(id, created = true)
    }

    /** 利用者が中止を頼んだ仕事か。ワーカーは、これが true のときだけ取り込みを取り消す（Android に止められたときは残す） */
    fun cancelledByUser(jobId: Long): Boolean = jobId in cancelling

    /**
     * ワーカーが仕事を始める前に呼ぶ（ImportWorker）。中止を頼んだあとなら false：中止の側が取り消すので、ワーカーは何もせずに終わる。
     * true なら、終わったら end を呼ぶ
     */
    fun begin(jobId: Long): Boolean = synchronized(working) {
        if (jobId in cancelling) {
            false
        } else {
            working += jobId
            true
        }
    }

    /**
     * ワーカーが仕事を終えたら呼ぶ（begin が true だったとき）。
     * ワーカーが Android に止められたと決めて後始末をしているあいだに、利用者の中止が届いていたら（仕事は実行中のまま残る）、ここで取り消す
     */
    suspend fun end(jobId: Long) {
        val cancelledMeanwhile = synchronized(working) {
            working -= jobId
            jobId in cancelling
        }
        if (cancelledMeanwhile) revertIdle(jobId)
    }

    /** 待っているか動いている仕事。なければ null。WorkManager の側でもう終わっている仕事は、ここで片づける（closeStale と同じ） */
    suspend fun activeJob(): Long? = lock.withLock { active() }

    /**
     * 残りを取り込む：失敗した行を待ちに戻し、待ちの行（中止で残った分を含む）があれば、もう一度渡す。
     * 済んだ行はコピーし直さない。仕事は待ちに戻すので、ImportProcess は前の実行で取り込んだ分にタグを付け直さない（利用者が外したタグを戻さない）。
     * 再試行は新しい回として始める（requeue が仕事の createdAt を今にする）。この回で中止すると、この回でコピーした分だけを消す（A-12）。
     * ほかの仕事が待っているか動いているときと、残りがないときは何もせず false
     */
    suspend fun retry(jobId: Long): Boolean = lock.withLock {
        if (active() != null) return@withLock false
        db.imports().resetFailed(jobId)
        if (db.imports().items(jobId).none { it.status == ImportItemStatus.Pending }) return@withLock false
        // 中止した仕事（始まる前に中止したものも）でも動くように、待ちに戻す（ImportDao.markRunning）
        db.imports().requeue(jobId, now())
        cancelling -= jobId
        queue.enqueue(jobId)
        true
    }

    /**
     * 中止する。ワーカーが動いている仕事は、ワーカーが中止を受けて取り消し、Cancelled と書く。
     * ワーカーが動いていない仕事（まだ始まっていない、プロセスが落ちて再実行を待っている、Android に止められて入れ直しを待っている）は、
     * WorkManager で取り消すとワーカーが動かないので、ここで取り消して（revert）Cancelled と書く。中止の仕事は markRunning で止まるので、ワーカーが重なって始まっても動かない。
     * ワーカーがちょうど始まるところと重なっても、begin がこの印を見て false を返すので、取り消しは一方だけが行う
     * （ワーカーが終わるところと重なったときは、end が取り消す）
     */
    suspend fun cancel(jobId: Long) {
        val idle = synchronized(working) {
            cancelling += jobId
            jobId !in working
        }
        queue.cancel(jobId)
        if (idle) revertIdle(jobId)
    }

    /** ワーカーが動いていない仕事を、利用者の中止で取り消して Cancelled と書く（cancel と end から、どちらか一方だけが呼ぶ） */
    private suspend fun revertIdle(jobId: Long) {
        // 画面を閉じて呼び出し元が取り消されても最後まで行う。ファイルを消すので、画面から呼ばれても主スレッドの外で行う
        withContext(NonCancellable + Dispatchers.IO) {
            val status = db.imports().job(jobId)?.status
            // 終わった仕事に中止が遅れて届いたときは、取り込んだ分を消さない
            if (status != ImportJobStatus.Queued && status != ImportJobStatus.Running) return@withContext
            try {
                revert(jobId)
            } catch (e: Exception) {
                Log.w(TAG, "中止で取り消せない：$jobId", e)
            }
            db.imports().cancelIdle(jobId)
        }
    }

    /**
     * 待っているか動いている仕事（lock の中で呼ぶ）。DB で Queued・Running の仕事を、WorkManager の状態と照らす。
     * WorkManager でまだ待っているか動いていれば動いている（Android に止められて、入れ直しを待っている仕事も。A-3）。
     * このプロセスで中止を頼み、ワーカーが後始末をしているあいだも動いている。
     * WorkManager の側でもう終わっているか見つからない仕事は、前のプロセスで残ったもの。closeStale と同じ状態を書いて片づける
     * （仕事を作ってから WorkManager に渡すまでは lock の中なので、渡す前の仕事を見誤らない）
     */
    private suspend fun active(): Long? {
        var found: Long? = null
        for (job in db.imports().unfinishedJobs(Long.MAX_VALUE)) {
            if (job.id in cancelling) {
                found = found ?: job.id
                continue
            }
            val states = queue.states(job.id)
            val status = staleStatus(states)
            if (status == null) {
                found = found ?: job.id
            } else if (db.imports().closeUnfinished(job.id, status) > 0) {
                Log.i(TAG, "残った仕事 ${job.id} を $status にした（WorkManager：$states）")
            }
        }
        return found
    }

    /**
     * Queued・Running のまま残った仕事のうち、WorkManager の側ではもう終わっているか、ないものを終わりにする。
     * 落ちたあとの再実行を待っている仕事（WorkManager では ENQUEUED）には触れない
     */
    private suspend fun closeStale() = lock.withLock {
        for (job in db.imports().unfinishedJobs(System.currentTimeMillis() - STALE_AFTER_MS)) {
            // 中止を受けて取り消している仕事は、中止の側（cancel）が終わりの状態を書く
            if (job.id in cancelling) continue
            val states = queue.states(job.id)
            val status = staleStatus(states) ?: continue
            if (db.imports().closeUnfinished(job.id, status) > 0) Log.i(TAG, "残った仕事 ${job.id} を $status にした（WorkManager：$states）")
        }
    }

    companion object {
        private const val TAG = "LtImport"

        /** 作ってすぐの仕事は、WorkManager に渡す前のことがあるので片づけない */
        private val STALE_AFTER_MS = TimeUnit.MINUTES.toMillis(1)

        /**
         * Queued・Running のまま残った仕事に書く状態。WorkManager の仕事がまだ待っているか動いていれば null（触れない）。
         * 取り消された・見つからない（渡す前に落ちた、記録が消えた）なら中止、失敗・成功で終わったのに状態を書いていなければ失敗
         */
        fun staleStatus(states: List<WorkInfo.State>): ImportJobStatus? = when {
            states.any { !it.isFinished } -> null
            states.isEmpty() || WorkInfo.State.CANCELLED in states -> ImportJobStatus.Cancelled
            else -> ImportJobStatus.Failed
        }
    }
}
