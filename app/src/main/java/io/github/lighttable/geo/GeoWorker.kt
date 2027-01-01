package io.github.lighttable.geo

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.SystemClock
import android.util.Log
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.lighttable.LightTableApp
import io.github.lighttable.importer.ProgressThrottle
import io.github.lighttable.manage.QuietNotice
import io.github.lighttable.manage.TaskNotifications
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * カメラの一覧で選んだ写真に位置を書く、前面の仕事（2026-12-07 に利用者が決めた。棚卸し E-1）。
 * 画面を閉じても最後まで書く。書いているあいだは進み具合の通知を出し（取り込みと同じ形。TaskNotifications）、終わったら完了の通知。
 * 3 秒以内に終わる仕事は、どちらも出さない（G-20）。前面の仕事に上げるのも 3 秒を超えてから（G-21）。
 * 書く中身（GeoTask）は画面で照合して決め、ファイルに書いてその場所を受け取る。ほかのアプリのファイルの書く許可（createWriteRequest）は、
 * 画面で取ってから仕事を始める。書く前の退避と書き戻し（GeoWriter・GeoJournal）は今までどおり。
 * 「中止」は写真ごとの切れ目で効く（GeoBatch）。書いた写真までは索引に入れ直す
 */
class GeoWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val c get() = (applicationContext as LightTableApp).container
    private val throttle = ProgressThrottle()

    /**
     * 前面の仕事に上げたか（G-21）。null はまだ上げていない（3 秒を超えるまでは上げない）。false は上げられなかった
     * （裏に回ったあとなど）ので、進み具合はふつうの通知で出す
     */
    @Volatile private var foreground: Boolean? = null

    override suspend fun doWork(): Result {
        val file = inputData.getString(KEY_TASK)?.let(::File) ?: return Result.failure()
        val task = withContext(Dispatchers.IO) { runCatching { GeoTask.decode(file.readText()) }.getOrNull() }
        if (task == null) {
            file.delete()
            return Result.failure()
        }
        val total = task.items.size
        c.taskNotifications.begin(TASK)
        // 3 秒以内に終わる仕事は、進み具合も完了も通知を出さない（2026-12-08 に利用者が決めた。G-20）。始めは前面の仕事に上げず
        // （すぐ始める仕事のまま書く。Android 12 以降は前面のサービスなしで走るので通知が出ない）、3 秒を超えたら前面に上げて
        // 進み具合を出す。前は始めから上げ、通知を Android に遅らせてもらっていたが、遅らせはアプリごとに 2 分に 1 回しか効かず、
        // 続けて付けると短い仕事でも通知が出た（G-21）
        val quiet = QuietNotice(SystemClock.elapsedRealtime())
        var touched = false
        var finished = false
        // 書く許可がなくて書けなかった写真（強制停止・再起動のあとのやり直し）。ライブラリのお知らせから続ける（E-19）
        val blocked = ArrayList<GeoTask.Item>()
        try {
            val latest = AtomicInteger(0)
            val written = coroutineScope {
                // 3 秒を超えたら前面に上げて進み具合を出す（1 枚目を書き終えていなくても。大きな RAW）
                val timer = launch {
                    delay(QuietNotice.QUIET_MS + 1)
                    val now = SystemClock.elapsedRealtime()
                    if (!quiet.progress(now)) return@launch
                    val done = latest.get()
                    val promoted = promote(done, total)
                    synchronized(throttle) {
                        foreground = promoted
                        if (throttle.shouldNotify(done, total, now) && !promoted) c.taskNotifications.showProgress(TASK, done, total)
                    }
                }
                try {
                    withContext(Dispatchers.IO) {
                        // 前に書きかけで終わった写真があれば、書き直す前に元に戻す（起動時の書き戻しより先にこの仕事が始まっても）
                        c.geoWriter.recover()
                        GeoBatch.writeEach(task.items, onStart = { i ->
                            touched = true
                            latest.set(i)
                            setProgressAsync(workDataOf(KEY_DONE to i, KEY_TOTAL to total))
                            showProgress(quiet, i, total)
                        }) { item ->
                            val results = item.files.map { f -> c.geoWriter.write(f.uri.toUri(), f.fileName, item.lat, item.lon, f.takenAt) }
                            GeoResume.leftover(item, results)?.let { blocked += it }
                            GeoWriter.Result.Written in results
                        }
                    }
                } finally {
                    // 時計の進み具合を出し終えてから完了を決める
                    withContext(NonCancellable) { timer.cancelAndJoin() }
                }
            }
            finished = true
            if (quiet.finished(SystemClock.elapsedRealtime())) c.taskNotifications.showFinished(TASK, written)
            return Result.success(workDataOf(KEY_WRITTEN to written))
        } finally {
            // 書けなかった写真は、中止しても止められても残す（同じファイルは新しいほうに置き換わるので、やり直しで重ならない）
            if (blocked.isNotEmpty()) withContext(NonCancellable + Dispatchers.IO) { c.geoResume.add(blocked) }
            // 前面に上げられずにふつうの通知で出した進み具合は、自分で消す（前面の通知は WorkManager が消す）
            if (!finished && foreground == false) c.taskNotifications.hideProgress(TASK)
            // 中止しても、書いた写真は索引に入れ直す
            if (touched) c.appScope.launch { c.indexer.sync() }
            // 終えたか、利用者が中止したときは中身を消す。Android の都合で止められたときは、入れ直されてやり直すので残す
            // （書いた写真は位置があるので書かない）
            if (finished || stopReason == WorkInfo.STOP_REASON_CANCELLED_BY_APP) file.delete()
        }
    }

    /**
     * 前面の仕事にして、進み具合の通知を出す。上げられたら true。裏に回ったあとなど端末が許さなければ
     * （ForegroundServiceStartNotAllowedException は IllegalStateException の子）、ふつうの仕事のまま最後まで書く
     */
    private suspend fun promote(done: Int, total: Int): Boolean = try {
        setForeground(foregroundInfo(done, total))
        true
    } catch (e: IllegalStateException) {
        Log.w(TAG, "前面の仕事にできない", e)
        false
    }

    /**
     * 進み具合の通知を出し直す。前面に上げるまで（3 秒を超えるまで）は出さない（上げるときに時計が出す）。
     * 上げられなかったら、ふつうの通知で出す。書く処理のスレッドから呼ぶ
     */
    private fun showProgress(quiet: QuietNotice, done: Int, total: Int) = synchronized(throttle) {
        val fg = foreground ?: return@synchronized
        val now = SystemClock.elapsedRealtime()
        if (!quiet.progress(now) || !throttle.shouldNotify(done, total, now)) return@synchronized
        if (fg) setForegroundAsync(foregroundInfo(done, total)) else c.taskNotifications.showProgress(TASK, done, total)
    }

    private fun foregroundInfo(done: Int, total: Int): ForegroundInfo =
        ForegroundInfo(TASK.progressId, c.taskNotifications.progress(TASK, done, total), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

    /**
     * すぐに始める仕事（expedited）を Android 11 以下で前面のサービスとして走らせるときの通知。minSdk 33 では呼ばれない
     * （Android 12 以降の expedited は前面のサービスなしで走る）。呼ばれたら、数える前の進み具合の通知になる
     */
    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(0, 0)

    companion object {
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_WRITTEN = "written"
        internal const val KEY_TASK = "task"
        internal const val WORK = "geo"
        private val TASK = TaskNotifications.Task.Geo
        private const val TAG = "LtGeo"

    }
}

/**
 * 位置を書く仕事を始める・止める・見守る（GeoWorker）。画面（PhotoListViewModel）から使う
 */
class GeoTasks(context: Context) {
    private val context = context.applicationContext
    private val wm get() = WorkManager.getInstance(context)

    /** 書く中身を置くフォルダ（端末ごとの URI なので、バックアップに入らない所） */
    private val dir = File(this.context.noBackupFilesDir, "geo-tasks")

    /** 始めた仕事：id と、書く中身のファイル */
    data class Run(val id: UUID, val file: File)

    /** 仕事を始める。中身をファイルに書き、前の仕事があれば、その後ろに並べる（同じ写真を同時に書かない） */
    suspend fun enqueue(task: GeoTask): Run {
        val file = withContext(Dispatchers.IO) {
            dir.mkdirs()
            File(dir, "${UUID.randomUUID()}.txt").apply { writeText(task.encode()) }
        }
        val request = OneTimeWorkRequestBuilder<GeoWorker>()
            .setInputData(workDataOf(GeoWorker.KEY_TASK to file.path))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        wm.enqueueUniqueWork(GeoWorker.WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        return Run(request.id, file)
    }

    /** 仕事の様子（進み具合と結果） */
    fun observe(run: Run): Flow<WorkInfo?> = wm.getWorkInfoByIdFlow(run.id)

    /** 中止する。始まる前なら中身も消す（始まっていれば、仕事が写真の切れ目で止まる。中身はもう読んである） */
    fun cancel(run: Run) {
        wm.cancelWorkById(run.id)
        run.file.delete()
    }
}
