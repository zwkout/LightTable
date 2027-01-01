package io.github.lighttable.widget

import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.impl.WorkManagerImpl
import io.github.lighttable.LightTableApp

/**
 * ウィジェットのテスト用のアプリ。Robolectric では WorkManager が自動で用意されないので、アプリの起動の前に用意する。
 * 仕事は置くだけで走らせない（置いた仕事の中身を確かめる）。テストごとにアプリが作り直されるので、前のテストの状態を外す
 */
class WidgetTestApp : LightTableApp() {
    override fun onCreate() {
        // テストごとにアプリが作り直されるので、前のテストの WorkManager を外してから用意する
        @Suppress("RestrictedApi") WorkManagerImpl.setDelegate(null)
        WorkManager.initialize(this, Configuration.Builder().setTaskExecutor(java.util.concurrent.Executors.newSingleThreadExecutor()).setExecutor { }.build())
        // 画面の知らせの受け口は前のテストのアプリに付いたままなので、外したことにする
        WidgetScreenWatcher::class.java.getDeclaredField("registered").apply { isAccessible = true }.set(null, null)
        super.onCreate()
    }
}
