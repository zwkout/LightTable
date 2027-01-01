package io.github.lighttable.importer.sd

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import io.github.lighttable.LightTableApp
import io.github.lighttable.MainActivity
import io.github.lighttable.R
import java.time.Duration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 「接続したら通知」（SPEC 4.2）。選んだカードを挿したら、インポートへ進む通知を出す。
 * - 通知するカードは UUID で覚える。覚えていないカードでは何もしない
 * - アプリが閉じていても気づけるように、2 つの経路で [check] を呼ぶ。
 *   - [SdMountReceiver]：MEDIA_MOUNTED など（暗黙のブロードキャストの例外）。Android 16 まではすぐ届く
 *   - [SdWatchWorker]：端末のストレージの一覧の変化で起きる仕事。Android 17 では MEDIA_MOUNTED が送られないので、こちらで気づく
 * - 前に見たときに挿さっていたカードを覚えておき、新しく挿さったカードだけに通知する
 * - アプリを開いているときは出さない（ライブラリの SD 通知カードとインポート画面で分かるため）
 * - カードを抜いたら、そのカードの通知を消す
 */
class SdConnectNotifier(private val context: Context) {
    private val prefs = context.getSharedPreferences("sd_notify", Context.MODE_PRIVATE)
    private val nm = context.getSystemService(NotificationManager::class.java)
    private val storage = context.getSystemService(StorageManager::class.java)
    private val _cards = MutableStateFlow(prefs.getStringSet(KEY_CARDS, null).orEmpty().toSet())

    /** 通知するカードの UUID */
    val cards: StateFlow<Set<String>> = _cards.asStateFlow()

    fun setEnabled(uuid: String, enabled: Boolean) {
        val next = if (enabled) _cards.value + uuid else _cards.value - uuid
        prefs.edit { putStringSet(KEY_CARDS, next) }
        _cards.value = next
        if (!enabled) nm.cancel(uuid, NOTIFICATION_ID)
        // 入れた時点で挿さっているカードは、もう知っているものとする（次の変化で通知しないように）
        check(appVisible = true)
        schedule()
    }

    /**
     * 通知するカードがあれば、ストレージの一覧の変化を見張る仕事を置く（すでにあればそのまま）。
     * 置き直す（REPLACE）と、仕事がアプリを起こしたときの onCreate で、動き出した仕事を取り消してしまう
     */
    fun schedule() {
        val wm = WorkManager.getInstance(context)
        if (_cards.value.isEmpty()) wm.cancelUniqueWork(WORK) else wm.enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, watchRequest())
    }

    /** 見張りの仕事の中から、次の変化を待つ仕事をつなぐ */
    internal fun scheduleNext() {
        if (_cards.value.isNotEmpty()) WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, watchRequest())
    }

    /**
     * 今挿さっているカードを読み、前に見たときから新しく挿さったカードに通知を出し、抜かれたカードの通知を消す。
     * appVisible のときは通知せず、挿さっているカードを覚えるだけにする
     */
    @Synchronized
    fun check(appVisible: Boolean) {
        val mounted = storage.storageVolumes
            .filter { it.isSdCard() }
            .associate { it.uuid!! to it.getDescription(context) }
        val known = prefs.getStringSet(KEY_MOUNTED, null).orEmpty()
        if (!appVisible) mounted.filterKeys { it !in known }.forEach { (uuid, label) -> notify(uuid, label) }
        (known - mounted.keys).forEach { nm.cancel(it, NOTIFICATION_ID) }
        if (known != mounted.keys) prefs.edit { putStringSet(KEY_MOUNTED, mounted.keys) }
    }

    /** インポート画面を開いたら、接続の通知はもう要らない */
    fun dismissAll() = nm.activeNotifications.filter { it.id == NOTIFICATION_ID }.forEach { nm.cancel(it.tag, it.id) }

    private fun notify(uuid: String, label: String) {
        if (uuid !in _cards.value) return
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        Log.i(TAG, "通知 $uuid")
        ensureChannel()
        val open = PendingIntent.getActivity(
            context, MainActivity.REQUEST_SD_CONNECTED,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_IMPORT)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_lighttable)
            .setContentTitle(context.getString(R.string.sd_notification_title))
            .setContentText(label)
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.import_button), open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        nm.notify(uuid, NOTIFICATION_ID, n)
    }

    private fun ensureChannel() {
        if (nm.getNotificationChannel(CHANNEL) != null) return
        // 挿したときに気づけるように、画面の上に出す
        nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.sd_notification_channel), NotificationManager.IMPORTANCE_HIGH))
    }

    /**
     * 端末のストレージの一覧（ExternalStorageProvider の root）が変わったら起きる仕事。挿してから通知まで、待つのは 1 秒ほど。
     * MediaStore（content://media）は、カードを挿しても変化を知らせない機種がある（Nothing Phone (4a) Pro、Android 17）
     */
    private fun watchRequest() = OneTimeWorkRequestBuilder<SdWatchWorker>()
        .setConstraints(
            Constraints.Builder()
                .addContentUriTrigger(DocumentsContract.buildRootsUri(EXTERNAL_STORAGE_AUTHORITY), true)
                .setTriggerContentUpdateDelay(Duration.ofMillis(500))
                .setTriggerContentMaxDelay(Duration.ofSeconds(2))
                .build(),
        )
        .build()

    private companion object {
        const val TAG = "LtSd"
        const val KEY_CARDS = "cards"
        const val KEY_MOUNTED = "mounted"
        const val CHANNEL = "sd_connect"
        const val NOTIFICATION_ID = 1002
        const val WORK = "sd_watch"
    }
}

/** SD の抜き差しのブロードキャスト（Android 16 まで）を受けて、[SdConnectNotifier.check] を呼ぶ */
class SdMountReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // 受け口は外に開いているので、SD の抜き差しの知らせだけを受ける（ほかのアプリからの呼び出しでは動かない）
        if (intent.action !in ACTIONS) return
        val container = (context.applicationContext as LightTableApp).container
        container.sdNotifier.check(container.appVisible)
    }

    private companion object {
        /** AndroidManifest.xml の受け口に書いたものと同じ */
        val ACTIONS = setOf(
            Intent.ACTION_MEDIA_MOUNTED,
            Intent.ACTION_MEDIA_UNMOUNTED,
            Intent.ACTION_MEDIA_EJECT,
            Intent.ACTION_MEDIA_REMOVED,
            Intent.ACTION_MEDIA_BAD_REMOVAL,
        )
    }
}

/** ストレージの一覧の変化で起きて、[SdConnectNotifier.check] を呼び、次の変化を待つ */
class SdWatchWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val container = (applicationContext as LightTableApp).container
        container.sdNotifier.check(container.appVisible)
        container.sdNotifier.scheduleNext()
        return Result.success()
    }
}
