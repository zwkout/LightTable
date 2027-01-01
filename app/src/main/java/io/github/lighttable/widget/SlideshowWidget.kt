package io.github.lighttable.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.lighttable.LightTableApp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * シャッフルのウィジェット（SPEC 4.5）。2×2 の白い台に、選んだアルバム・タグ・カメラの写真を出し、タップで次の写真へ送る。
 * 中身は [WidgetUpdater] が作る。ここは、ホーム画面からの知らせ（置いた・消した・大きさが変わった）を受ける。
 * タップと置けた知らせは、外に開かない [WidgetActionReceiver] が受ける。
 * クラスの名前は前の「スライドショー」のまま（マニフェストの receiver の名前を変えると、置いてあるウィジェットが消える）
 */
class SlideshowWidget : AppWidgetProvider() {

    /**
     * 知らせの来たウィジェットだけを選び直す。ホーム画面は、新しく置いたときはその id だけを、再起動やアプリの更新のあと
     * （ホーム画面の側に絵が残らない）はすべての id を付けて知らせてくる。置いたときに、ほかのウィジェットの写真を替えない（D-16）
     */
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        WidgetWork.schedule(context)
        WidgetWork.refreshNow(context, ids)
    }

    /**
     * 大きさが変わったウィジェットだけを選び直す（ほかのウィジェットの写真は替えない）。
     * 前に選び直したときと同じ大きさなら選び直さない（再起動のあとに送り直される知らせで、2 回選び直さないように。D-18）
     */
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        if (WidgetUpdater.sizeChanged(context, id, options)) WidgetWork.refreshNow(context, intArrayOf(id))
    }

    override fun onEnabled(context: Context) = WidgetWork.schedule(context)

    override fun onDisabled(context: Context) = WidgetWork.cancel(context)

    override fun onDeleted(context: Context, ids: IntArray) {
        val store = (context.applicationContext as LightTableApp).container.widgets
        ids.forEach {
            store.remove(it)
            NextCache.delete(context, it)
        }
        WidgetWork.schedule(context)
    }

    companion object {
        /** 写真のタップで送るブロードキャスト（ウィジェットごと）。受けるのは外に開かない [WidgetActionReceiver] */
        fun nextIntent(context: Context, id: Int): PendingIntent = PendingIntent.getBroadcast(
            context, id,
            Intent(context, WidgetActionReceiver::class.java).setAction(WidgetActionReceiver.ACTION_NEXT).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /**
         * ホーム画面にウィジェットを置いてもらう（アプリのアイコンの長押しから）。置けたら、端末が appWidgetId を足して
         * [pinnedIntent] を送ってくるので、そこで config を付ける。頼めなければ false
         */
        fun requestPin(context: Context, config: WidgetConfig): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            if (!manager.isRequestPinAppWidgetSupported) return false
            return manager.requestPinAppWidget(ComponentName(context, SlideshowWidget::class.java), null, pinnedIntent(context, config))
        }

        /** 置けたときに端末が送る知らせ。端末が appWidgetId を足すので MUTABLE。受けるのは外に開かない [WidgetActionReceiver] */
        internal fun pinnedIntent(context: Context, config: WidgetConfig): PendingIntent = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, WidgetActionReceiver::class.java).setAction(WidgetActionReceiver.ACTION_PINNED)
                .putExtra(WidgetActionReceiver.EXTRA_CONFIG, config.encode()),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/**
 * アプリの独自の知らせ（写真のタップ、置けた知らせ）の受け口（マニフェストで exported="false"）。
 * どちらも、このアプリが作った PendingIntent からだけ届く。ウィジェット本体（[SlideshowWidget]）はホーム画面からの知らせを
 * 受けるために外に開いているので、そこでは受けない（ほかのアプリが設定を書き換えたり、読み込みを何度も走らせたりできないように）
 */
class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
        when (intent.action) {
            // 写真をタップ：次の写真へ。用意してある写真に入れ替え、そのあと次の 1 枚を読むので、持ち時間のうちに終える
            ACTION_NEXT -> {
                val app = context.applicationContext as LightTableApp
                val pending = goAsync()
                app.container.appScope.launch {
                    try {
                        withTimeoutOrNull(NEXT_BUDGET_MS) { WidgetUpdater.next(app, id) } ?: Log.w(WidgetUpdater.TAG, "次の写真が長引いた")
                    } finally {
                        pending.finish()
                    }
                }
            }
            // アプリのアイコンの長押しから置いたとき：先に決めておいた設定を、できたウィジェットに付ける
            ACTION_PINNED -> {
                val config = WidgetConfig.decode(intent.getStringExtra(EXTRA_CONFIG)) ?: return
                // 選び直しの仕事は、設定を書き終えてから置く（D-17）
                (context.applicationContext as LightTableApp).container.widgets.putNow(id, config)
                WidgetWork.schedule(context)
                WidgetWork.refreshNow(context, intArrayOf(id))
            }
        }
    }

    companion object {
        const val ACTION_NEXT = "io.github.lighttable.widget.NEXT"
        const val ACTION_PINNED = "io.github.lighttable.widget.PINNED"
        const val EXTRA_CONFIG = "config"

        /** タップを受けてから、長くてもこれだけで切り上げる（ブロードキャストの持ち時間のうち） */
        private const val NEXT_BUDGET_MS = 8_000L
    }
}

/**
 * ウィジェットの写真を選び直す仕事。
 * - すぐに 1 回（置いた直後・設定し直した直後・大きさが変わったとき）：[refreshNow]。そのウィジェットだけを選び直す
 *   （再起動やアプリの更新のあとは、onUpdate にすべての id が来る）。アプリが裏で凍結・終了されても途中で止まらないよう、WorkManager に置く
 * - 定期の見回り（[WidgetTickWorker]）：ウィジェットごとに、設定のタイミング（ロック解除／1 時間ごと／毎日）に当たれば選び直す。
 *   間隔は、ロック解除のウィジェットが 1 つでもあれば 15 分（WorkManager の下限）、なければ 60 分。
 *   ロック解除には、ほかに起こさないアラーム（[WidgetAlarm]）と、動いているあいだの画面の知らせ（[WidgetScreenWatcher]）も使う
 */
object WidgetWork {
    private const val NOW = "widget_refresh"
    private const val TICK = "widget_tick"
    internal const val TICK_NOW = "widget_tick_now"

    /** 選び直すウィジェットの id（仕事に渡す値。ないときはすべて） */
    internal const val KEY_IDS = "ids"

    /** 見回りのきっかけ（ログ用） */
    internal const val KEY_WHY = "why"

    /** 前の版の、30 分ごとにすべて選び直す定期の仕事（置き換えたので消す。この後始末をいつまで残すかは未定。台帳 D-13） */
    private const val OLD_PERIODIC = "widget_rotate"

    /** ids のウィジェット（null ならすべて）を、すぐに選び直す。同じウィジェットの前の依頼は置き換える */
    fun refreshNow(context: Context, ids: IntArray? = null) {
        val request = OneTimeWorkRequestBuilder<WidgetRefreshWorker>()
            .apply { if (ids != null) setInputData(workDataOf(KEY_IDS to ids)) }
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(refreshName(ids), ExistingWorkPolicy.REPLACE, request)
    }

    /** すぐの選び直しの仕事の名前。ウィジェットごとに分け、ほかのウィジェットの依頼を置き換えないようにする */
    internal fun refreshName(ids: IntArray?): String = if (ids == null) NOW else "$NOW:${ids.sorted().joinToString(",")}"

    /** 見回りを置く。設定が変わって間隔が変わったら、間隔を変えて置き直す。ウィジェットがなければ止める */
    fun schedule(context: Context) {
        val app = context.applicationContext
        val store = (app as LightTableApp).container.widgets
        val wm = WorkManager.getInstance(app)
        wm.cancelUniqueWork(OLD_PERIODIC)
        val ids = WidgetUpdater.widgetIds(app)
        // 消したウィジェットの設定と次の写真の絵が残っていれば消す
        store.removeExcept(ids.toSet())
        NextCache.removeExcept(app, ids.toSet())
        if (ids.isEmpty()) {
            cancel(app)
            return
        }
        val minutes = ShuffleTiming.tickMinutes(ids.toList().mapNotNull { store.get(it)?.shuffle })
        val policy = if (store.tickMinutes == minutes) ExistingPeriodicWorkPolicy.KEEP else ExistingPeriodicWorkPolicy.UPDATE
        // 置いた直後は別に 1 回選ぶので、見回りの 1 回目は間隔をあけてから
        val request = PeriodicWorkRequestBuilder<WidgetTickWorker>(minutes, TimeUnit.MINUTES)
            .setInitialDelay(minutes, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(TICK, policy, request)
        if (store.tickMinutes != minutes) Log.i(WidgetUpdater.TAG, "見回りの間隔：$minutes 分")
        store.tickMinutes = minutes
        // ロック解除のきっかけ（起こさないアラーム、動いているあいだの画面の知らせ）も、ロック解除のウィジェットの有無に合わせる
        WidgetAlarm.update(app)
        WidgetScreenWatcher.update(app)
    }

    /** 見回りを今すぐ 1 回（アラームの受け口で長引いたとき、画面が消えたとき）。why はログ用のきっかけ */
    fun tickNow(context: Context, why: String) {
        val request = OneTimeWorkRequestBuilder<WidgetTickWorker>().setInputData(workDataOf(KEY_WHY to why)).build()
        WorkManager.getInstance(context).enqueueUniqueWork(TICK_NOW, ExistingWorkPolicy.KEEP, request)
    }

    fun cancel(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.cancelUniqueWork(TICK)
        wm.cancelUniqueWork(OLD_PERIODIC)
        (context.applicationContext as LightTableApp).container.widgets.tickMinutes = 0
        WidgetAlarm.cancel(context)
        WidgetScreenWatcher.update(context)
    }
}

/** すぐに選び直す */
class WidgetRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        WidgetUpdater.refresh(applicationContext, inputData.getIntArray(WidgetWork.KEY_IDS))
        return Result.success()
    }
}

/** 定期の見回り：選び直す時が来たウィジェットだけを選び直す */
class WidgetTickWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        WidgetUpdater.tick(applicationContext, inputData.getString(WidgetWork.KEY_WHY) ?: "work")
        // 再起動のあとなど、アラームが消えていれば置き直す
        WidgetAlarm.update(applicationContext)
        WidgetScreenWatcher.update(applicationContext)
        return Result.success()
    }
}
