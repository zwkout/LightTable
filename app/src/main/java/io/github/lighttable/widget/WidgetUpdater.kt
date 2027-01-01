package io.github.lighttable.widget

import android.app.KeyguardManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.PowerManager
import android.util.Log
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import io.github.lighttable.BuildConfig
import io.github.lighttable.LightTableApp
import io.github.lighttable.R
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.data.media.MediaAccess
import io.github.lighttable.data.media.MediaPermission
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * シャッフルのウィジェットの中身を作って、ホーム画面に渡す（SPEC 4.5）。
 *
 * 写真の入れ物は 2 つ（ViewFlipper の子）。見えている方に今の写真、見えていない方に次の写真を先に入れておく。
 * タップされたら（[next]）入れ物を入れ替え（下から上へ平行に送る動きはホーム画面の側が描く）、空いた方に次の 1 枚を引いて入れる。
 * 写真は、選んだアルバム・タグ・カメラから毎回でたらめに 1 枚ずつ引く（決まった枚数でひと回りしない）。
 * 設定のタイミング（ロック解除／1 時間ごと／毎日）では、見回り（[WidgetWork]・[WidgetAlarm]・[WidgetScreenWatcher]）が
 * 今の写真ごと入れ替える（[refresh]）。
 */
object WidgetUpdater {
    const val TAG = "LtWidget"

    /** 出した写真を覚えておく数。次に引くとき、ほかに引けるものがあれば避ける */
    const val RECENT = 50

    /** 1 回に候補として読む数（読めない写真を飛ばしても足りるように） */
    private const val CANDIDATES = 20

    /** 大きさが分からないときの 2×2 の大きさ（dp） */
    private const val FALLBACK_DP = 180f

    private val mutex = Mutex()

    /** 見回りは 1 つずつ（アラーム・画面の知らせ・WorkManager が重なっても、判断と選び直しを 2 回しない） */
    private val tickMutex = Mutex()

    fun widgetIds(context: Context): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, SlideshowWidget::class.java))

    /**
     * ids のウィジェット（null ならすべて）の写真を選び直す。
     * 見回りからでないとき（置いた・設定し直した・大きさが変わった）は、ロック解除の「解けた状態を見た」を立てたまま始める。
     * もう置いていないウィジェット（消す知らせのあとに頼まれた）は飛ばす（消したウィジェットの設定や絵を書き残さない）
     */
    suspend fun refresh(context: Context, ids: IntArray? = null, fromTick: Boolean = false) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val placed = widgetIds(app)
            for (id in ids ?: placed) {
                if (id !in placed) continue
                runCatching { refreshOne(app, id, seenUnlocked = !fromTick) }.onFailure {
                    if (it is CancellationException) throw it
                    Log.w(TAG, "ウィジェット $id の更新に失敗", it)
                }
            }
        }
    }

    /**
     * ロゴを出しているウィジェットだけを選び直す（索引の更新のあと。写真の許可が戻った、空のアルバムに取り込んだ、など）。
     * 写真を出しているウィジェットは、設定のタイミングまでそのまま
     */
    suspend fun refreshLogos(context: Context) {
        val app = context.applicationContext
        val store = (app as LightTableApp).container.widgets
        val ids = widgetIds(app).filter { store.showsLogo(it) }
        if (ids.isNotEmpty()) refresh(app, ids.toIntArray())
    }

    /** いまの画面の状態（画面がついているか、ロック中か） */
    fun screenState(context: Context): ScreenState = ScreenState(
        interactive = context.getSystemService(PowerManager::class.java).isInteractive,
        locked = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked,
    )

    /**
     * 見回り：ウィジェットごとに、設定のタイミングに当たれば選び直す（[ShuffleTiming.decide]）。
     * why はログ用のきっかけ（work / alarm / screenOff / debug）。force は確かめる用（画面が消えてロック中のものとして判断する）
     */
    suspend fun tick(context: Context, why: String, force: Boolean = false) = tickMutex.withLock {
        val app = context.applicationContext
        val store = (app as LightTableApp).container.widgets
        val screen = if (force) ScreenState(interactive = false, locked = true) else screenState(app)
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val due = widgetIds(app).filter { id ->
            val config = store.get(id) ?: return@filter false
            val last = store.lastShuffledAt(id)
            val seen = store.seenUnlocked(id)
            val d = ShuffleTiming.decide(config.shuffle, last, now, screen, seen, zone)
            if (!d.reshuffle && d.seenUnlocked != seen) store.setSeenUnlocked(id, d.seenUnlocked)
            // 見回りは、ロック解除のウィジェットがある限り 2 分ごとに来るので、ログはデバッグ版だけ
            if (BuildConfig.DEBUG) {
                val ago = last?.let { "${(now - it) / 60_000} 分前" } ?: "なし"
                Log.i(
                    TAG,
                    "見回り（$why）：ウィジェット $id ${config.shuffle} 前回 $ago 画面 ${if (screen.interactive) "オン" else "オフ"}" +
                        "${if (screen.locked) "・ロック中" else ""} 解除を見た $seen → ${if (d.reshuffle) "選び直す" else "そのまま"}",
                )
            }
            d.reshuffle
        }
        if (due.isNotEmpty()) refresh(app, due.toIntArray(), fromTick = true)
    }

    /** ロックが解けた（使い始めた）知らせ：ロック解除のウィジェットに「解けた状態を見た」を立てる */
    fun markUnlocked(context: Context) {
        val app = context.applicationContext
        val store = (app as LightTableApp).container.widgets
        widgetIds(app).filter { store.get(it)?.shuffle == WidgetShuffle.Unlock }.forEach {
            store.setSeenUnlocked(it, true)
            if (BuildConfig.DEBUG) Log.i(TAG, "ロック解除：ウィジェット $it 解除を見た")
        }
    }

    /**
     * タップで次の写真へ。先に用意しておいた次の写真（[NextCache]）を見えていない入れ物に入れ、同じ更新で入れ物を入れ替える
     * （下から上へ送る動きはホーム画面の側が描く）。そのあと、次の 1 枚をアプリの中だけで用意しておく。
     * 入れ替えのあとでホーム画面に何かを送ると、ホーム画面は前の指示（入れ替え）も一緒にやり直し、送る動きがもう一度出てしまう。
     * そのため、次のタップまではホーム画面に何も送らない。用意がない（すばやく続けて押した、用意に失敗した）ときは、
     * その場で 1 枚を引いてから入れ替える。用意した写真がもう出せない（用意したあとでゴミ箱に移した、登録を解除した）ときも引き直す。
     * 何も出せない（写真の許可がない、選んだものが空になった、写真がすべて消された）ときは、ロゴ（タップで設定）に切り替える。
     * 許可がないときは、用意した写真も出さない
     */
    suspend fun next(context: Context, id: Int) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val app = context.applicationContext as LightTableApp
            if (id !in widgetIds(app)) return@withContext
            val store = app.container.widgets
            val config = store.get(id)
            val manager = AppWidgetManager.getInstance(app)
            if (config == null || !config.hasSource || MediaPermission.access(app) == MediaAccess.Denied) {
                showEmpty(app, manager, id, config)
                return@withContext
            }
            val frames = framesPx(app, manager, id, config.square)
            val slots = store.slots(id)
            // 用意したあとでゴミ箱に移した・登録を解除した写真は出さず、引き直す
            val ready = slots.next
                ?.takeIf { app.container.db.photos().isWidgetPhoto(it, config.albumIds, config.tagIds, config.cameraKeys, config.unknownCamera) }
                ?.let { NextCache.read(app, id) }
            val bitmap = ready ?: drawNext(app, id, config, frames)?.second
            if (bitmap == null) {
                showEmpty(app, manager, id, config)
                return@withContext
            }
            manager.partiallyUpdateAppWidget(
                id,
                RemoteViews(app.packageName, layoutOf(config)).apply {
                    setImageViewBitmap(photoIdOf(slots.hidden), bitmap)
                    setDisplayedChild(R.id.widget_flipper, slots.hidden)
                },
            )
            store.setSlots(id, WidgetStore.Slots(shown = slots.hidden, next = null))
            store.setShowsLogo(id, false)
            NextCache.delete(app, id)
            prepareNext(app, id, config, frames)
        }
    }

    /** 次の 1 枚を引いて絵にし、アプリの中（キャッシュのファイル）に置いておく。ホーム画面には送らない */
    private suspend fun prepareNext(app: LightTableApp, id: Int, config: WidgetConfig, frames: List<WidgetFrame>) {
        val store = app.container.widgets
        val (photo, bitmap) = drawNext(app, id, config, frames) ?: return
        // 読んでいるあいだに消されたウィジェットには、絵を残さない
        if (id !in widgetIds(app)) return
        if (NextCache.write(app, id, bitmap)) store.setSlots(id, store.slots(id).copy(next = photo.id))
    }

    /** 今の写真を引き直して渡し、次の写真を用意し直す（置いた・設定し直した・大きさが変わった・シャッフルのタイミング） */
    private suspend fun refreshOne(context: Context, id: Int, seenUnlocked: Boolean) {
        val app = context as LightTableApp
        val container = app.container
        val manager = AppWidgetManager.getInstance(app)
        val config = container.widgets.get(id)
        val frames = framesPx(app, manager, id, config?.square == true)

        NextCache.delete(app, id)
        var current: Pair<PhotoEntity, Bitmap>? = null
        if (config != null && config.hasSource && MediaPermission.access(app) != MediaAccess.Denied) {
            current = drawNext(app, id, config, frames)
        }
        if (config != null) {
            container.widgets.setLastShuffledAt(id, System.currentTimeMillis())
            container.widgets.setSeenUnlocked(id, seenUnlocked)
        }

        if (current == null || config == null) {
            showEmpty(app, manager, id, config)
        } else {
            container.widgets.setSlots(id, WidgetStore.Slots(shown = 0, next = null))
            container.widgets.setShowsLogo(id, false)
            manager.updateAppWidget(id, photoViews(app, id, config, current.second))
        }
        if (BuildConfig.DEBUG) Log.i(TAG, "ウィジェット $id：${current?.first?.fileName ?: "写真なし"}（入れ物 ${frames.joinToString { "${it.w}x${it.h}" }} px）")
        // 大きさの知らせが同じ大きさなら選び直さないよう、この大きさで選び直したことを覚える（D-18）
        container.widgets.setFrames(id, framesDp(manager.getAppWidgetOptions(id)))
        if (current != null && config != null) prepareNext(app, id, config, frames)
    }

    /**
     * 大きさの知らせで選び直すか。前に選び直したときの枠の大きさと違うとき（大きさを変えた、横向きの枠が増えた）だけ。
     * 再起動のあと、ホーム画面はウィジェットごとに同じ大きさを送り直してくるので、そこでは選び直さない（D-18）
     */
    fun sizeChanged(context: Context, id: Int, options: Bundle): Boolean {
        val store = (context.applicationContext as LightTableApp).container.widgets
        return store.frames(id) != framesDp(options)
    }

    /** 写真がないときの表示：ロゴを出し、タップで設定を開く。用意した次の写真は捨てる */
    private fun showEmpty(app: LightTableApp, manager: AppWidgetManager, id: Int, config: WidgetConfig?) {
        NextCache.delete(app, id)
        app.container.widgets.setSlots(id, WidgetStore.Slots(shown = 0, next = null))
        app.container.widgets.setShowsLogo(id, true)
        manager.updateAppWidget(id, emptyViews(app, id, config))
    }

    /**
     * 写真を出す中身。見えている入れ物に写真を入れ、タップで次の写真へ。
     * ホーム画面は、同じレイアウトなら前の表示の上に指示を当て直すので、ロゴの表示を必ず戻す（戻さないとロゴのまま残る）
     */
    internal fun photoViews(app: Context, id: Int, config: WidgetConfig, bitmap: Bitmap) = RemoteViews(app.packageName, layoutOf(config)).apply {
        setViewVisibility(R.id.widget_clip, View.VISIBLE)
        setViewVisibility(R.id.widget_empty, View.GONE)
        setImageViewBitmap(photoIdOf(0), bitmap)
        setDisplayedChild(R.id.widget_flipper, 0)
        setOnClickPendingIntent(R.id.widget_clip, SlideshowWidget.nextIntent(app, id))
    }

    /** ロゴを出す中身。タップで設定を開く */
    internal fun emptyViews(app: Context, id: Int, config: WidgetConfig?) =
        RemoteViews(app.packageName, if (config != null) layoutOf(config) else R.layout.widget_slideshow).apply {
            setViewVisibility(R.id.widget_clip, View.GONE)
            setViewVisibility(R.id.widget_empty, View.VISIBLE)
            setOnClickPendingIntent(R.id.widget_empty, configIntent(app, id))
        }

    private fun layoutOf(config: WidgetConfig): Int = if (config.square) R.layout.widget_slideshow_square else R.layout.widget_slideshow

    private fun photoIdOf(slot: Int): Int = if (slot == 0) R.id.widget_photo_0 else R.id.widget_photo_1

    /** 写真を入れる入れ物（余白の内側）の大きさ（px）。ホーム画面の縦と横の枠ごと。正方形なら、台は枠の短いほうに合わせる */
    private fun framesPx(context: Context, manager: AppWidgetManager, id: Int, square: Boolean): List<WidgetFrame> {
        val density = context.resources.displayMetrics.density
        val margin = context.resources.getDimensionPixelSize(R.dimen.widget_margin)
        return framesDp(manager.getAppWidgetOptions(id)).map { if (square) squareOf(it) else it }.map {
            WidgetFrame(
                ((it.width * density).roundToInt() - margin * 2).coerceAtLeast(1),
                ((it.height * density).roundToInt() - margin * 2).coerceAtLeast(1),
            )
        }
    }

    /** 枠に収まるいちばん大きい正方形（widget_slideshow_square の台と同じ） */
    internal fun squareOf(frame: SizeF): SizeF = minOf(frame.width, frame.height).let { SizeF(it, it) }

    /**
     * 次の 1 枚を引いて絵にする。でたらめに引き、最近出した写真（[RECENT] 枚まで）は、ほかに引けるものがあれば避ける。
     * 読めない写真は飛ばす。引いた写真は「最近出した」の先頭に足す
     */
    private suspend fun drawNext(app: LightTableApp, id: Int, config: WidgetConfig, frames: List<WidgetFrame>): Pair<PhotoEntity, Bitmap>? {
        val store = app.container.widgets
        val recent = store.recent(id)
        val found = app.container.db.photos().randomForWidget(config.albumIds, config.tagIds, config.cameraKeys, config.unknownCamera, CANDIDATES + recent.size)
        if (found.isEmpty()) return null
        for (photo in avoidRecent(found, recent) { it.id }) {
            val bitmap = WidgetRenderer.render(app.contentResolver, photo, frames, config.square, config.monochrome) ?: continue
            store.setRecent(id, pushRecent(recent, photo.id))
            return photo to bitmap
        }
        return null
    }

    /**
     * 引いた候補を、試す順に並べる。避ける強さの順：最近出していない → 最近出したもののうち古いもの（直前の写真は最後）。
     * recent は新しい順
     */
    internal fun <T> avoidRecent(found: List<T>, recent: List<Long>, id: (T) -> Long): List<T> {
        val recentSet = recent.toSet()
        return found.filter { id(it) !in recentSet } + found.filter { id(it) in recentSet }.sortedByDescending { recent.indexOf(id(it)) }
    }

    /** 出した写真を「最近出した」の先頭に足す（前にあれば先頭へ移す）。[RECENT] 枚まで */
    internal fun pushRecent(recent: List<Long>, photoId: Long): List<Long> =
        (listOf(photoId) + recent.filter { it != photoId }).take(RECENT)

    /**
     * ホーム画面でのウィジェットの大きさ（dp）。縦と横の枠ごと（ホーム画面は向きを変えても絵を作り直さないので、両方に足りる絵を作る）。
     * 大きさの一覧（OPTION_APPWIDGET_SIZES）がなければ、縦は（最小の幅・最大の高さ）、横は（最大の幅・最小の高さ）
     */
    internal fun framesDp(options: Bundle): List<SizeF> {
        val sizes = options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            ?.filter { it.width > 0 && it.height > 0 }
        if (!sizes.isNullOrEmpty()) return sizes
        val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)
        val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        val frames = buildList {
            if (minW > 0 && maxH > 0) add(SizeF(minW.toFloat(), maxH.toFloat()))
            if (maxW > 0 && minH > 0) add(SizeF(maxW.toFloat(), minH.toFloat()))
        }.distinct()
        return frames.ifEmpty { listOf(SizeF(FALLBACK_DP, FALLBACK_DP)) }
    }

    private fun configIntent(context: Context, id: Int): PendingIntent = PendingIntent.getActivity(
        context, id,
        Intent(context, WidgetConfigActivity::class.java)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/**
 * タップで出す次の写真の絵の置き場（ウィジェットごとに 1 枚）。アプリの中のキャッシュのファイルなので、
 * アプリが止められても残り、次のタップですぐに出せる。写真の id は [WidgetStore.Slots.next]
 */
internal object NextCache {
    private fun file(context: Context, id: Int) = File(File(context.cacheDir, "widget").apply { mkdirs() }, "next_$id.png")

    fun write(context: Context, id: Int, bitmap: Bitmap): Boolean = runCatching {
        val f = file(context, id)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(f)
    }.getOrDefault(false)

    fun read(context: Context, id: Int): Bitmap? = file(context, id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    fun delete(context: Context, id: Int) {
        file(context, id).delete()
    }

    /** 置いていないウィジェットの絵（書きかけも）を消す（D-7） */
    fun removeExcept(context: Context, placed: Set<Int>) {
        File(context.cacheDir, "widget").listFiles()?.forEach { f ->
            val id = NAME.matchEntire(f.name)?.groupValues?.get(1)?.toIntOrNull() ?: return@forEach
            if (id !in placed) f.delete()
        }
    }

    private val NAME = Regex("""next_(-?\d+)\.png(\.tmp)?""")
}
