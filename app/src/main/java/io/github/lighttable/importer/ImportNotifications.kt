package io.github.lighttable.importer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import io.github.lighttable.MainActivity
import io.github.lighttable.R
import java.text.NumberFormat

/**
 * 取り込みの通知（ImportWorker が出す）。取り込み中の通知と、終わったときの通知。
 * 取り込み中の通知は ProgressStyle で「済んだ数 / 全体」を出し、Android 16 以降では Live Update（ステータスバーのチップに「8/12」）として出るよう頼む。
 * 終わったら、チップに「完了」を [DONE_CHIP_MS] だけ出してから、ふつうの完了の通知にする（別の ID。ImportWorker.notifyFinished）。
 * Android 15 以下では、NotificationCompat が setProgress に置き換えて、ふつうの進捗バーの通知になる
 */
object ImportNotifications {
    private const val CHANNEL = "import"

    /** 終わったときに、チップに「完了」を出しておく長さ */
    const val DONE_CHIP_MS = 5_000L

    /** 「完了」のチップを出したままプロセスが終わっても残らないよう、この長さで消す（ふつうはその前に差し替える） */
    private const val DONE_CHIP_TIMEOUT_MS = 15_000L

    /** 取り込みのチャンネル。重要度は低（音も割り込みもない）。Live Update は最小の重要度では出ないので、最小にはしない */
    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.import_notification_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    /**
     * 取り込み中の通知。total が 0 なら数える前（すぐ始める仕事の最初の通知）で、進み具合の分からないバーにする。
     * Live Update の条件（ongoing、題名あり、ProgressStyle、色付け・独自のビュー・まとめの通知なし）を満たす
     */
    fun progress(context: Context, done: Int, total: Int): Notification {
        val style = NotificationCompat.ProgressStyle()
        val builder = live(context)
            .setContentTitle(context.getString(R.string.import_notification_title))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openProgress(context))
        if (total > 0) {
            // 全体を 1 つの区間にして、済んだ数まで進める（最大は区間の長さの合計）
            style.addProgressSegment(NotificationCompat.ProgressStyle.Segment(total)).setProgress(done.coerceIn(0, total))
            builder.setContentText(context.getString(R.string.import_progress, done, total))
                .setShortCriticalText(context.getString(R.string.import_chip_progress, done, total))
        } else {
            style.setProgressIndeterminate(true)
        }
        return builder.setStyle(style).build()
    }

    /**
     * 終わった取り込みの通知（押すとアプリを開く）。題名に取り込んだ枚数。失敗があれば題名で先に伝え、本文に「n 枚のうち m 枚」（完了の画面と同じ。2026-12-29 に利用者が決めた）。
     * chip が true なら、Live Update のままチップに「完了」を出す形（満ちたバー）。[DONE_CHIP_MS] たったら、これを消して chip が false の形（消せる通知）を出す
     */
    fun finished(context: Context, tally: ImportTally, chip: Boolean = false): Notification {
        val nf = NumberFormat.getIntegerInstance()
        val builder = if (chip) {
            live(context)
                .setShortCriticalText(context.getString(R.string.import_chip_done))
                .setStyle(NotificationCompat.ProgressStyle().addProgressSegment(NotificationCompat.ProgressStyle.Segment(1)).setProgress(1))
                .setTimeoutAfter(DONE_CHIP_TIMEOUT_MS)
        } else {
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_lighttable)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(openApp(context))
        }
        val failed = tally.failedFiles > 0
        builder.setContentTitle(
            if (failed) context.getString(R.string.import_failed) else context.resources.getQuantityString(R.plurals.import_done, tally.imported, nf.format(tally.imported)),
        )
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
        if (failed) {
            builder.setContentText(context.getString(R.string.import_failed_done, nf.format(tally.complete), nf.format(tally.total)))
        }
        return builder.build()
    }

    /** Live Update として出すよう頼む通知の土台（ongoing、昇格の依頼、音も表示の割り込みもない） */
    private fun live(context: Context) = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_lighttable)
        .setOngoing(true)
        .setRequestPromotedOngoing(true)
        .setOnlyAlertOnce(true)
        // フォアグラウンドの通知は既定で最大 10 秒遅れるので、取り込み中の通知は呼び出し側ですぐ出す設定にする
        .setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setContentIntent(openApp(context))

    /** 取り込み中の通知を押したとき：進み具合の画面を開く（K-16） */
    private fun openProgress(context: Context): PendingIntent = PendingIntent.getActivity(
        context, MainActivity.REQUEST_IMPORT_RUNNING,
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_IMPORT_PROGRESS)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, MainActivity.REQUEST_IMPORT_PROGRESS,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )
}
