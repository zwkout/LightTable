package io.github.lighttable.manage

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.lighttable.MainActivity
import io.github.lighttable.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat

/**
 * 写真一覧の操作（アルバムに移す、位置を付ける）の進み具合の通知。取り込みの通知（ImportNotifications）と同じ形にそろえる：
 * - 進んでいるあいだは ProgressStyle で「済んだ数 / 全体」を出し、Android 16 以降ではステータスバーのチップ（Live Update）に「8/12」と出るよう頼む
 * - 終わったら、チップに「完了」を [DONE_CHIP_MS] だけ出してから、消せる完了の通知に差し替える（取り込みと同じく別の ID）
 * 通知の許可がなければ出さない（許可は求めない。G-2）。位置を付ける仕事は前面の仕事なので、進み具合の通知は WorkManager が出す（E-1）。
 * 3 秒以内に終わる作業は、進み具合も完了も出さない（QuietNotice。G-20）
 */
class TaskNotifications(context: Context, private val scope: CoroutineScope) {
    private val context = context.applicationContext

    /** 通知の種類。channel はチャンネル、progressId は進み具合、chipId は「完了」のチップ、doneId は完了の通知の ID */
    enum class Task(
        val channel: String,
        @param:StringRes val channelName: Int,
        @param:StringRes val title: Int,
        @param:PluralsRes val done: Int,
        val progressId: Int,
        val chipId: Int,
        val doneId: Int,
    ) {
        Move("move", R.string.move_notification_channel, R.string.move_notification_title, R.plurals.move_done, 1101, 1102, 1103),
        Geo("geo", R.string.geo_notification_channel, R.string.geo_notification_title, R.plurals.geo_done, 1201, 1202, 1203),
    }

    /** 通知を出せるか（許可があるか） */
    fun canPost(): Boolean = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** 始める前に、前の完了の通知を消す（取り込みと同じ） */
    fun begin(task: Task) {
        NotificationManagerCompat.from(context).apply {
            cancel(task.chipId)
            cancel(task.doneId)
        }
    }

    /** 進み具合の通知を出す（出し直す）。許可がなければ出さない */
    fun showProgress(task: Task, done: Int, total: Int) {
        if (!canPost()) return
        try {
            NotificationManagerCompat.from(context).notify(task.progressId, progress(task, done, total))
        } catch (e: SecurityException) {
            Log.w(TAG, "進み具合の通知を出せない", e)
        }
    }

    /** 進み具合の通知を消す */
    fun hideProgress(task: Task) = NotificationManagerCompat.from(context).cancel(task.progressId)

    /**
     * 進み具合の通知の中身。total が 0 なら数える前で、進み具合の分からないバーにする。
     * Live Update の条件（ongoing、題名あり、ProgressStyle、色付け・独自のビュー・まとめの通知なし）を満たす
     */
    fun progress(task: Task, done: Int, total: Int): Notification {
        ensureChannel(task)
        val style = NotificationCompat.ProgressStyle()
        val builder = live(task)
            .setContentTitle(context.getString(task.title))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (total > 0) {
            style.addProgressSegment(NotificationCompat.ProgressStyle.Segment(total)).setProgress(done.coerceIn(0, total))
            builder.setContentText(context.getString(R.string.task_progress, done, total))
                .setShortCriticalText(context.getString(R.string.task_chip_progress, done, total))
        } else {
            style.setProgressIndeterminate(true)
        }
        return builder.setStyle(style).build()
    }

    /**
     * 終わった通知を出す。まずチップに「完了」を出す形を出し、[DONE_CHIP_MS] たったら消して、消せる完了の通知（題名に count 枚）を出す。
     * そのあいだに次が始まって「完了」を消していたら出さない。許可がなければ出さない
     */
    fun showFinished(task: Task, count: Int) {
        hideProgress(task)
        if (!canPost()) return
        try {
            val nm = NotificationManagerCompat.from(context)
            nm.notify(task.chipId, finished(task, count, chip = true))
            scope.launch {
                delay(DONE_CHIP_MS)
                val stillChip = context.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == task.chipId }
                if (!stillChip) return@launch
                nm.cancel(task.chipId)
                nm.notify(task.doneId, finished(task, count, chip = false))
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "完了の通知を出せない", e)
        }
    }

    private fun finished(task: Task, count: Int, chip: Boolean): Notification {
        ensureChannel(task)
        val builder = if (chip) {
            live(task)
                .setShortCriticalText(context.getString(R.string.task_chip_done))
                .setStyle(NotificationCompat.ProgressStyle().addProgressSegment(NotificationCompat.ProgressStyle.Segment(1)).setProgress(1))
                .setTimeoutAfter(DONE_CHIP_TIMEOUT_MS)
        } else {
            NotificationCompat.Builder(context, task.channel)
                .setSmallIcon(R.drawable.ic_stat_lighttable)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(openApp())
        }
        return builder.setContentTitle(context.resources.getQuantityString(task.done, count, NumberFormat.getIntegerInstance().format(count)))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
    }

    /** チャンネル。重要度は低（音も割り込みもない）。Live Update は最小の重要度では出ないので、最小にはしない */
    private fun ensureChannel(task: Task) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(task.channel) == null) {
            nm.createNotificationChannel(NotificationChannel(task.channel, context.getString(task.channelName), NotificationManager.IMPORTANCE_LOW))
        }
    }

    /** Live Update として出すよう頼む通知の土台（ongoing、昇格の依頼、音も表示の割り込みもない） */
    private fun live(task: Task) = NotificationCompat.Builder(context, task.channel)
        .setSmallIcon(R.drawable.ic_stat_lighttable)
        .setOngoing(true)
        .setRequestPromotedOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setContentIntent(openApp())

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context, MainActivity.REQUEST_TASK_PROGRESS,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        /** 終わったときに、チップに「完了」を出しておく長さ（取り込みと同じ） */
        const val DONE_CHIP_MS = 5_000L

        /** 「完了」のチップを出したままプロセスが終わっても残らないよう、この長さで消す */
        private const val DONE_CHIP_TIMEOUT_MS = 15_000L

        private const val TAG = "LtTask"
    }
}
