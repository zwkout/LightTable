package io.github.lighttable.ui.viewer

import android.app.Activity
import android.app.Application
import android.net.Uri
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 動画を端末のプレーヤーに渡す（SPEC 4.3.1） */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class PlayVideoTest {

    @Test
    fun 動画を開けるアプリがなければ何もしない() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        // 受け手のない Intent を開こうとすると、端末と同じく例外になるようにする
        shadowOf(activity.application).checkActivities(true)
        playVideo(activity, Uri.parse("content://media/external/video/media/1"), "video/mp4")
        assertNull(shadowOf(activity).nextStartedActivity)
    }
}
