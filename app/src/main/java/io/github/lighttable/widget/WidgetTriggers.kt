package io.github.lighttable.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.util.Log
import io.github.lighttable.LightTableApp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// ロック解除のシャッフル（SPEC 4.5）の見回りのきっかけ。WorkManager の定期の仕事（WidgetWork）のほかに 2 つ置く。
// どれも判断は ShuffleTiming.decide で、届かないものがあっても残りで成り立つ

/** ロック解除のウィジェットが 1 つでもあるか */
internal fun hasUnlockWidget(context: Context): Boolean {
    val store = (context.applicationContext as LightTableApp).container.widgets
    return WidgetUpdater.widgetIds(context).any { store.get(it)?.shuffle == WidgetShuffle.Unlock }
}

/**
 * 起こさないアラーム（ELAPSED_REALTIME。WAKEUP なし、不正確でよいので許可は要らない）。2 分ごとに鳴らし、鳴るたびに置き直す。
 * 端末が眠っているあいだは鳴らず、次に端末が起きたとき（多くは利用者が画面をつけたとき。まだロック中）にまとめて届くので、
 * ロックを解く直前に選び直せる。ロック解除のウィジェットがなくなったら取り消す
 */
object WidgetAlarm {
    const val ACTION = "io.github.lighttable.widget.TICK"
    private const val INTERVAL_MS = 2 * 60_000L

    /** 受けたら長くても数秒で切り上げる（ブロードキャストの持ち時間のうちに終える）。残りは WorkManager に回す */
    const val BUDGET_MS = 8_000L

    /** ロック解除のウィジェットがあれば次を置き、なければ取り消す */
    fun update(context: Context) {
        val app = context.applicationContext
        val alarms = app.getSystemService(AlarmManager::class.java)
        if (hasUnlockWidget(app)) {
            alarms.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + INTERVAL_MS, pendingIntent(app))
        } else {
            alarms.cancel(pendingIntent(app))
        }
    }

    fun cancel(context: Context) {
        val app = context.applicationContext
        app.getSystemService(AlarmManager::class.java).cancel(pendingIntent(app))
    }

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0,
        Intent(context, WidgetAlarmReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/** アラームの受け口（マニフェストで exported="false"） */
class WidgetAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WidgetAlarm.ACTION) return
        val app = context.applicationContext as LightTableApp
        val pending = goAsync()
        app.container.appScope.launch {
            try {
                val done = withTimeoutOrNull(WidgetAlarm.BUDGET_MS) { WidgetUpdater.tick(app, "alarm") }
                if (done == null) {
                    Log.w(WidgetUpdater.TAG, "見回り（alarm）が長引いたので、WorkManager に回す")
                    WidgetWork.tickNow(app, "alarm")
                }
                WidgetAlarm.update(app)
                WidgetScreenWatcher.update(app)
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * アプリが動いているあいだだけの受け口：ロック解除（USER_PRESENT）で「解けた状態を見た」を立て、画面が消えたら（SCREEN_OFF）
 * すぐ見回る。マニフェストでは受けられない知らせなので、LightTableApp.onCreate と設定の変更のときに registerReceiver する
 * （ロック解除のウィジェットがあるときだけ）。プロセスが止まっているあいだは届かない
 */
object WidgetScreenWatcher {
    private var registered: BroadcastReceiver? = null

    @Synchronized
    fun update(context: Context) {
        val app = context.applicationContext
        val want = hasUnlockWidget(app)
        if (want && registered == null) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    when (intent.action) {
                        Intent.ACTION_USER_PRESENT -> WidgetUpdater.markUnlocked(app)
                        // アプリが裏で凍結・終了されても途中で止まらないよう、WorkManager に置く
                        Intent.ACTION_SCREEN_OFF -> WidgetWork.tickNow(app, "screenOff")
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            registered = receiver
        } else if (!want && registered != null) {
            app.unregisterReceiver(registered)
            registered = null
        }
    }
}
