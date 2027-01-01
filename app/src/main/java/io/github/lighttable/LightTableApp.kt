package io.github.lighttable

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import io.github.lighttable.image.RawViewCache
import io.github.lighttable.image.ThumbCache
import io.github.lighttable.image.buildImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** open なのは、テストで WorkManager を先に用意するアプリ（WidgetTestApp）を作るため */
open class LightTableApp : Application(), SingletonImageLoader.Factory {

    /** アプリ全体で使う部品の置き場（DI ライブラリは使わない） */
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.indexScheduler.start()
        // 裏にいるあいだは索引の更新を貯めておき、画面が前に出たときに走らせる（SPEC 3.3）
        registerActivityLifecycleCallbacks(AppForeground { container.indexScheduler.setForeground(it) })
        container.sdCards.start()
        container.sdNotifier.schedule()
        container.appScope.launch(Dispatchers.IO) { ThumbCache.trim(this@LightTableApp) }
        // 位置を書いている途中で終わった写真があれば、退避から元に戻す（棚卸し E-1）
        container.appScope.launch(Dispatchers.IO) {
            container.geoResume.load()
            container.geoWriter.recover()
        }
        // ロック解除のシャッフルのウィジェットがあれば、動いているあいだだけ画面の知らせ（ロック解除・消灯）を受ける（SPEC 4.5）
        io.github.lighttable.widget.WidgetScreenWatcher.update(this)
        // アイコンの長押しの「ウィジェットを追加」は、ホーム画面がウィジェットを置く要求に応じるときだけ出す（SPEC 4.5）
        io.github.lighttable.widget.WidgetShortcut.update(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = buildImageLoader(context)

    /** 裏に回ってメモリが足りなくなったら、見比べ用に持っていた RAW の絵を捨てる */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) RawViewCache.clear()
    }
}
