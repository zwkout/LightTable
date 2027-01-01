package io.github.lighttable

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * 始まっているアクティビティを数えて、アプリが前にいるか（どれかの画面が見えているか）を知らせる。
 * アプリの画面のほか、ウィジェットの設定画面なども数える。lifecycle-process を足さずに済ませるため、自前で数える
 */
class AppForeground(private val onChange: (foreground: Boolean) -> Unit) : Application.ActivityLifecycleCallbacks {
    private var started = 0

    override fun onActivityStarted(activity: Activity) {
        if (started++ == 0) onChange(true)
    }

    override fun onActivityStopped(activity: Activity) {
        if (started > 0 && --started == 0) onChange(false)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
