package io.github.lighttable.ui.components

import android.app.Activity
import android.content.pm.ActivityInfo
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import io.github.lighttable.ui.theme.LtWindow

/** 画面が求める縦横の切り替え */
enum class RotationRule {
    /** スマートフォンでは端末の自動回転の設定によらず切り替える。大画面では端末の設定に従う（ギャラリー） */
    Always,

    /** 端末の自動回転が有効なときだけ切り替える（ビューア） */
    FollowSetting,
}

/**
 * 画面の向き（SPEC 4.9）。
 * - スマートフォン（窓の外枠の短い辺が 600dp 未満。並べ方の LtWindow と同じ測り方）は縦に固定する。
 * - ギャラリーは、スマートフォンでは端末の向きに合わせて縦横を切り替える（端末の自動回転の設定によらない）。
 *   大画面ではほかの画面と同じく端末の設定に従う（2026-12-05 に利用者が決めた）。
 * - ビューアは、端末の自動回転が有効なときだけ切り替える。無効なときは、開いたときの向きのまま。
 * - タブレット・折りたたみの内側の画面など、短い辺が 600dp 以上なら固定しない（端末の設定に従う）。
 */
object ScreenRotation {
    /**
     * 窓の外枠（px）と画面の密度から、大画面か。並べ方（LightTableTheme が LocalWindowInfo.containerSize から作る LtWindow）と
     * 同じ測り方・同じ境目で決める。前は端数を丸めた smallestScreenWidthDp で比べていたので、599.5dp の窓で
     * 並べ方はスマホなのに向きは固定しない、と食い違った（I-32）
     */
    fun isLarge(widthPx: Int, heightPx: Int, density: Float): Boolean =
        LtWindow.isLarge((widthPx / density).dp, (heightPx / density).dp)

    /** large は大画面か（isLarge） */
    fun requested(large: Boolean, rule: RotationRule?, autoRotate: Boolean): Int = when {
        // ギャラリーは、スマホなら回転ロックによらず回す。大画面では端末の設定に従う（2026-12-05 に利用者が決めた）
        rule == RotationRule.Always -> if (large) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else ActivityInfo.SCREEN_ORIENTATION_SENSOR
        rule == RotationRule.FollowSetting ->
            if (autoRotate) ActivityInfo.SCREEN_ORIENTATION_SENSOR else ActivityInfo.SCREEN_ORIENTATION_LOCKED
        !large -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    /** 作ったときの向き（画面を出す前に決めて、横で開いてから縦へ回るのを避ける）。窓の外枠は WindowManager から読む */
    fun apply(activity: Activity) {
        val bounds = activity.windowManager.currentWindowMetrics.bounds
        val large = isLarge(bounds.width(), bounds.height(), activity.resources.displayMetrics.density)
        val want = requested(large, rule = null, autoRotate = false)
        // 作り直された Activity（表示サイズ・密度の変更など）は、前に求めた向きをマニフェストの値（UNSPECIFIED）で覚え直し、
        // requestedOrientation も -1 を返すが、端末の側には前の Activity が求めた PORTRAIT が残っている。
        // setRequestedOrientation は覚えている値と同じなら端末に送らないので、そのまま UNSPECIFIED を求めても捨てられ、
        // 縦の固定が残っていた（I-33。エミュレータで、289dpi → 288dpi で並べ方は大画面なのに PORTRAIT のままだった）。
        // 同じ値のときは、回転を止めない別の値（USER）を一度求めて、覚えている値と端末の値をそろえてから求め直す
        // （USER なので、横の大画面でも一瞬回ることはない）
        if (activity.requestedOrientation == want) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
        activity.requestedOrientation = want
    }
}

/** 縦横の切り替えを求めている画面。ギャラリー（Always）が 1 つでもあればそれを、なければビューアの決まりを使う */
@Stable
class RotationRequests {
    private val tokens = mutableStateListOf<Pair<Any, RotationRule>>()
    val rule: RotationRule?
        get() = when {
            tokens.any { it.second == RotationRule.Always } -> RotationRule.Always
            tokens.isNotEmpty() -> RotationRule.FollowSetting
            else -> null
        }

    internal fun add(token: Any, rule: RotationRule) = tokens.add(token to rule)
    internal fun remove(token: Any) = tokens.removeAll { it.first === token }
}

val LocalRotationRequests = staticCompositionLocalOf<RotationRequests?> { null }

/** この画面が出ているあいだ（[enabled] のあいだ）、[rule] のとおりに縦横の切り替えを許す */
@Composable
fun AllowRotation(enabled: Boolean = true, rule: RotationRule = RotationRule.Always) {
    val requests = LocalRotationRequests.current ?: return
    DisposableEffect(requests, enabled, rule) {
        val token = Any()
        if (enabled) requests.add(token, rule)
        onDispose { requests.remove(token) }
    }
}

/**
 * 画面の向きを、求めている画面・端末の自動回転の設定・窓の大きさ（折りたたみの開閉・表示サイズの変更で変わる）に合わせる。
 * 窓の大きさは並べ方（LightTableTheme）と同じ LocalWindowInfo.containerSize から読むので、並べ方が大画面に変われば、
 * 同じときに向きも求め直す（I-33。前は LocalConfiguration の smallestScreenWidthDp を読んでいて、画面を出したまま
 * 短い辺が 600 をまたぐと、並べ方は大画面になったのに縦の固定が残った）
 */
@Composable
fun ApplyScreenRotation(activity: Activity, requests: RotationRequests) {
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current.density
    val rule = requests.rule
    val autoRotate = rememberAutoRotate(activity)
    SideEffect {
        // 窓の大きさを測れないあいだ（0×0）は、作ったときに決めた向きのまま
        if (size.width == 0 || size.height == 0) return@SideEffect
        val want = ScreenRotation.requested(ScreenRotation.isLarge(size.width, size.height, density), rule, autoRotate)
        if (activity.requestedOrientation != want) activity.requestedOrientation = want
    }
}

/** 端末の自動回転の設定（クイック設定で切り替えたら、その場で追う） */
@Composable
private fun rememberAutoRotate(activity: Activity): Boolean {
    val resolver = activity.contentResolver
    fun read() = Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
    var on by remember { mutableStateOf(read()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                on = read()
            }
        }
        resolver.registerContentObserver(Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION), false, observer)
        on = read()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return on
}
