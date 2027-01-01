package io.github.lighttable.ui.components

import android.content.pm.ActivityInfo
import androidx.compose.ui.unit.dp
import io.github.lighttable.ui.theme.LtWindow
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenRotationTest {
    @Test
    fun phoneIsPortraitUnlessAllowed() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, ScreenRotation.requested(false, rule = null, autoRotate = true))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, ScreenRotation.requested(false, rule = null, autoRotate = false))
    }

    @Test
    fun galleryFollowsSensorEvenWhenAutoRotateIsOff() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR, ScreenRotation.requested(false, RotationRule.Always, autoRotate = false))
        // 大画面のギャラリーは、端末の設定（回転ロック）に従う（2026-12-05 に利用者が決めた）
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, ScreenRotation.requested(true, RotationRule.Always, autoRotate = false))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, ScreenRotation.requested(true, RotationRule.Always, autoRotate = true))
    }

    @Test
    fun viewerRotatesOnlyWithAutoRotate() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR, ScreenRotation.requested(false, RotationRule.FollowSetting, autoRotate = true))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED, ScreenRotation.requested(false, RotationRule.FollowSetting, autoRotate = false))
    }

    @Test
    fun boundaryIsTheSameAsTheLayout() {
        // 向きと並べ方（LtWindow）は、窓の外枠の短い辺を同じ境目で比べる。境目の前後で同じ側に入る（I-26・I-32）
        for (density in listOf(1.8f, 2f, 2.625f, 2.75f, 3f)) {
            val edge = (600 * density).toInt()
            for (shortPx in edge - 3..edge + 3) {
                val longPx = shortPx * 2
                val layout = LtWindow.of((shortPx / density).dp, (longPx / density).dp).isLarge
                assertEquals("$shortPx px, $density", layout, ScreenRotation.isLarge(shortPx, longPx, density))
                assertEquals(layout, ScreenRotation.isLarge(longPx, shortPx, density))
            }
        }
    }

    @Test
    fun justBelow600IsPhoneForBoth() {
        // 1199×2400・320dpi：窓は 599.5dp。前は丸めた sw が 600 で向きを固定せず、並べ方はスマホだった（I-32）
        assertEquals(false, ScreenRotation.isLarge(1199, 2400, 2f))
        assertEquals(false, LtWindow.of(599.5.dp, 1200.dp).isLarge)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, ScreenRotation.requested(ScreenRotation.isLarge(1199, 2400, 2f), rule = null, autoRotate = true))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, ScreenRotation.requested(ScreenRotation.isLarge(1200, 2400, 2f), rule = null, autoRotate = true))
    }

    @Test
    fun viewerOnLargeScreensFollowsAutoRotate() {
        // 短い辺 600 以上でも、ビューアは端末の自動回転に従う（切ってあれば開いたときの向きのまま）
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR, ScreenRotation.requested(true, RotationRule.FollowSetting, autoRotate = true))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED, ScreenRotation.requested(true, RotationRule.FollowSetting, autoRotate = false))
    }

    @Test
    fun largeScreensAreNotLocked() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, ScreenRotation.requested(true, rule = null, autoRotate = false))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, ScreenRotation.requested(true, rule = null, autoRotate = false))
    }
}
