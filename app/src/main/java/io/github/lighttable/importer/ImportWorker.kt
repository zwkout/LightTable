package io.github.lighttable.importer

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.lighttable.LightTableApp
import io.github.lighttable.data.db.ImportJobStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * 取り込み（コピー）を裏で行う。フォアグラウンドの通知に進み具合を出す。中身は ImportProcess。
 * 1 ファイルずつコピーしてサイズを照合し、失敗したものは import_item に残して、あとで再試行できるようにする。
 * 行に位置があれば、コピーに書く（SPEC 8.3）。
 * 終わったら索引を更新し、選んだタグを付け、機種ごとの取り込み先を覚える。
 * 通知の中身は ImportNotifications。終わったら、チップに「完了」を少し出してから、消せる完了の通知に差し替える。
 */
class ImportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val c get() = (applicationContext as LightTableApp).container
    private val throttle = ProgressThrottle()

    override suspend fun doWork(): Result {
        val jobId = inputData.getLong(KEY_JOB, -1)
        // 中止を頼んだあとに始まったら、中止の側（ImportRunner.cancel）が取り消すので、何もしない
        if (!c.importRunner.begin(jobId)) return Result.success()
        // 前の取り込みの完了の通知は、次の取り込みを始めたら消す
        NotificationManagerCompat.from(applicationContext).apply {
            cancel(DONE_CHIP_NOTIFICATION_ID)
            cancel(DONE_NOTIFICATION_ID)
        }
        try {
            val found = c.importProcess().run(jobId, id.toString(), isStopped = { isStopped }) { done, total ->
                // アプリの中の進捗の画面には 1 枚ごとに出す。通知は間引く
                setProgress(workDataOf(KEY_DONE to done, KEY_TOTAL to total))
                if (throttle.shouldNotify(done, total, SystemClock.elapsedRealtime())) notify(done, total)
            }
            return if (found) Result.success() else Result.failure()
        } finally {
            c.importRunner.end(jobId)
            // 止められたとき（利用者の中止と、Android の都合）は出さない。中止は取り込みの画面に戻り、Android の都合なら入れ直されて続きを取り込む
            if (!isStopped) notifyFinished(jobId)
        }
    }

    private fun foregroundInfo(done: Int, total: Int): ForegroundInfo {
        ImportNotifications.ensureChannel(applicationContext)
        return ForegroundInfo(NOTIFICATION_ID, ImportNotifications.progress(applicationContext, done, total), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    /** 同じ ID で出し直す（setForeground は、前の通知を差し替える） */
    private suspend fun notify(done: Int, total: Int) = setForeground(foregroundInfo(done, total))

    /**
     * 終わった取り込みの通知を出す（中身は ImportNotifications.finished）。まずチップに「完了」を出す形を別の ID で出し、
     * DONE_CHIP_MS たったらそれを消して、消せる完了の通知を出す。待つのはワーカーの外（appScope）で、取り込みの仕事はすぐ終える（次の取り込みを待たせない）。
     * そのあいだに次の取り込みが始まって「完了」の通知を消していたら、出さない。
     * 「完了」の形は同じ ID で差し替えない。「完了」の形の自動で消える時間（setTimeoutAfter）は、同じ ID で差し替えた通知にも効いて、完了の通知まで消えた（エミュレータ API 36）。
     * 取り込み中の通知とは別の ID にする。WorkManager は仕事が終わるとフォアグラウンドの通知をその ID ごと消すので、同じ ID だと完了の通知も消える。
     * 出せなくても（許可がない、読み出しの失敗）取り込みの結果は変わらないので、記録だけして続ける
     */
    private suspend fun notifyFinished(jobId: Long) {
        try {
            val ctx = applicationContext
            if (ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val job = c.db.imports().job(jobId) ?: return
            // 始まる前に中止された仕事と、中止が後から届いて取り消した仕事は出さない
            if (job.status != ImportJobStatus.Done && job.status != ImportJobStatus.Failed) return
            val tally = ImportTally.of(c.db.imports().items(jobId))
            ImportNotifications.ensureChannel(ctx)
            val nm = NotificationManagerCompat.from(ctx)
            nm.notify(DONE_CHIP_NOTIFICATION_ID, ImportNotifications.finished(ctx, tally, chip = true))
            c.appScope.launch {
                delay(ImportNotifications.DONE_CHIP_MS)
                val stillChip = ctx.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == DONE_CHIP_NOTIFICATION_ID }
                if (!stillChip) return@launch
                nm.cancel(DONE_CHIP_NOTIFICATION_ID)
                nm.notify(DONE_NOTIFICATION_ID, ImportNotifications.finished(ctx, tally))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "完了の通知を出せない", e)
        }
    }

    /** すぐに始める仕事（expedited）で、通知の中身として使われる */
    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(0, 0)

    companion object {
        const val KEY_JOB = "job"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        private const val NOTIFICATION_ID = 1001
        private const val DONE_NOTIFICATION_ID = 1003
        private const val DONE_CHIP_NOTIFICATION_ID = 1004
        private const val TAG = "LtImport"
    }
}
