package io.github.lighttable

import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.animation.AccelerateInterpolator
import android.window.SplashScreenView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import io.github.lighttable.ui.components.ApplyScreenRotation
import io.github.lighttable.ui.components.ApplySystemBars
import io.github.lighttable.ui.components.LocalSystemBarsRequests
import io.github.lighttable.ui.components.SystemBarsRequests
import io.github.lighttable.ui.components.LocalRotationRequests
import io.github.lighttable.ui.components.LocalSplash
import io.github.lighttable.ui.components.SplashState
import io.github.lighttable.ui.components.RotationRequests
import io.github.lighttable.ui.components.ScreenRotation
import io.github.lighttable.ui.navigation.LtNavHost
import io.github.lighttable.ui.navigation.OpenRequest
import io.github.lighttable.ui.theme.LightTableTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** 通知・ウィジェットから開いたときの行き先。画面を移ったら null に戻す */
    private val openRequest = MutableStateFlow<OpenRequest?>(null)

    /** 起動画面がアプリの画面を隠しているか（初回の絵の動きが、消えるのを待つ） */
    private val splash = SplashState()

    override fun onCreate(savedInstanceState: Bundle?) {
        // 白地なので、ステータスバーとナビゲーションバーのアイコンは濃い色にする
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // スマートフォンは縦に固定する。ギャラリーなどが求めたときだけ切り替える（SPEC 4.9）
        ScreenRotation.apply(this)
        splashScreen.setOnExitAnimationListener(::exitSplash)
        // 作り直し（回転など）のときは、前に受けた行き先をもう一度使わない
        if (savedInstanceState == null) openRequest.value = OpenRequest.from(intent)
        setContent {
            val open by openRequest.collectAsStateWithLifecycle()
            val rotation = remember { RotationRequests() }
            ApplyScreenRotation(this, rotation)
            val bars = remember { SystemBarsRequests() }
            ApplySystemBars(this, bars)
            LightTableTheme {
                CompositionLocalProvider(LocalRotationRequests provides rotation, LocalSystemBarsRequests provides bars, LocalSplash provides splash) {
                    LtNavHost(openRequest = open, onOpened = { openRequest.value = null })
                }
            }
        }
    }

    /**
     * 起動画面のアイコン（design/icon の D「台に置く」）は、1 コマを引き出し終えるまで見せる。
     * アプリの準備が先にできても途中で切らない。終わったら少し置いて、先にコマを白地の上で消し、
     * そのあと白地を消してアプリを見せる（コマとアプリの画面が重なって見えないように）。
     */
    private fun exitSplash(view: SplashScreenView) {
        // 端末の「アニメーションを削除」では、アイコンは最後の形で止まっているので、待たずに閉じる
        if (!ValueAnimator.areAnimatorsEnabled()) {
            splash.phase.value = SplashState.Phase.Leaving
            view.remove()
            return
        }
        splash.phase.value = SplashState.Phase.Covering
        val start = view.iconAnimationStart?.toEpochMilli()
        val duration = view.iconAnimationDuration?.toMillis() ?: 0L
        val left = if (start == null) 0L else (start + duration - System.currentTimeMillis()).coerceAtLeast(0L)
        val revealApp = {
            splash.phase.value = SplashState.Phase.Leaving
            view.animate()
                .alpha(0f)
                .setDuration(SPLASH_REVEAL_MS)
                .setInterpolator(AccelerateInterpolator())
                .withEndAction { view.remove() }
                .start()
        }
        val icon = view.iconView
        if (icon == null) {
            view.postDelayed(revealApp, left + SPLASH_HOLD_MS)
            return
        }
        icon.animate()
            .alpha(0f)
            .setStartDelay(left + SPLASH_HOLD_MS)
            .setDuration(SPLASH_ICON_OUT_MS)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction(revealApp)
            .start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        OpenRequest.from(intent)?.let { openRequest.value = it }
    }

    override fun onStart() {
        super.onStart()
        val container = (application as LightTableApp).container
        container.appVisible = true
        // 開いているあいだに挿したカードは通知しないので、今挿さっているカードを覚えておく
        container.sdNotifier.check(appVisible = true)
        // アプリを開くたびに、登録フォルダの変化を拾う（変わっていなければすぐ終わる）
        container.indexScheduler.request()
    }

    override fun onStop() {
        super.onStop()
        (application as LightTableApp).container.appVisible = false
    }

    companion object {
        const val EXTRA_OPEN = "open"
        const val OPEN_IMPORT = "import"
        const val OPEN_IMPORT_PROGRESS = "import_progress"

        /*
         * 通知から MainActivity を開く PendingIntent の request code。通知ごとに分ける。
         * extras は PendingIntent の区別に使われないので、同じ番号だと 1 つの PendingIntent になり、
         * SD 接続の通知の FLAG_UPDATE_CURRENT で、取り込み中の通知の飛び先にも「インポートを開く」が入る
         */
        const val REQUEST_IMPORT_PROGRESS = 1
        const val REQUEST_SD_CONNECTED = 2

        /** アルバムに移す・位置を付けるの通知（TaskNotifications） */
        const val REQUEST_TASK_PROGRESS = 3

        /** 取り込み中の通知（進み具合の画面を開く。K-16）。REQUEST_IMPORT_PROGRESS は、終わったあとの通知（アプリを開くだけ） */
        const val REQUEST_IMPORT_RUNNING = 4

        /** 引き出し終えた形を見せておく長さ */
        private const val SPLASH_HOLD_MS = 60L

        /** コマを消す長さ（白地を消す前） */
        private const val SPLASH_ICON_OUT_MS = 100L

        /** 白地を消してアプリを見せる長さ */
        private const val SPLASH_REVEAL_MS = 150L
    }
}
