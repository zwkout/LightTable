package io.github.lighttable.ui.components

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * ステータスバーとナビゲーションバーを隠している画面の数。1 つでもあれば隠す。
 * 画面ごとに隠す・出すを直接切り替えると、閉じていく画面が出した後に、下の画面の「隠す」が戻らない
 * （横のギャラリーの上でビューアを閉じたときなど）。求めをまとめて、MainActivity が 1 か所で決める
 */
@Stable
class SystemBarsRequests {
    private val tokens = mutableStateListOf<Any>()
    val hidden: Boolean get() = tokens.isNotEmpty()

    internal fun add(token: Any) = tokens.add(token)
    internal fun remove(token: Any) = tokens.remove(token)
}

val LocalSystemBarsRequests = staticCompositionLocalOf<SystemBarsRequests?> { null }

/**
 * この画面が出ているあいだ（[hidden] のあいだ）、システムのバーを隠して画面いっぱいに使う。
 * 端からスワイプすると少しのあいだ出る。戻るジェスチャーは隠していても使える
 */
@Composable
fun HideSystemBars(hidden: Boolean = true) {
    val requests = LocalSystemBarsRequests.current ?: return
    DisposableEffect(requests, hidden) {
        val token = Any()
        if (hidden) requests.add(token)
        onDispose { requests.remove(token) }
    }
}

/** 求めに合わせて、システムのバーを隠す・出す */
@Composable
fun ApplySystemBars(activity: Activity, requests: SystemBarsRequests) {
    val view = LocalView.current
    val controller = remember(activity, view) {
        WindowCompat.getInsetsController(activity.window, view).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
    val hidden = requests.hidden
    LaunchedEffect(controller, hidden) {
        if (hidden) controller.hide(WindowInsetsCompat.Type.systemBars()) else controller.show(WindowInsetsCompat.Type.systemBars())
    }
}
