package io.github.lighttable.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.os.Bundle
import android.util.SizeF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.max

/**
 * ウィジェットの絵の大きさ（D-3）。ホーム画面は縦と横の枠の大きさを渡してくる（向きを変えても絵は作り直されない）ので、
 * どちらの枠に出しても縮めるだけで済む大きさで作る。枠が 1 つなら、今までどおり枠ちょうど
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class WidgetSizeTest {
    // エミュレータ lt_api36 で渡された値を px にしたもの（2026-11-30）
    private val portrait = WidgetFrame(400, 536)
    private val landscape = WidgetFrame(752, 304)

    @Test
    fun 枠が_1_つなら枠ちょうど() {
        assertEquals(WidgetFrame(400, 536), WidgetRenderer.plan(1500f, 1000f, listOf(portrait), square = true).out)
        assertEquals(WidgetFrame(400, 267), WidgetRenderer.plan(1500f, 1000f, listOf(portrait), square = false).out)
    }

    @Test
    fun アスペクト比は大きいほうの枠に収まる大きさ() {
        val out = WidgetRenderer.plan(1500f, 1000f, listOf(portrait, landscape), square = false).out
        assertEquals(WidgetFrame(456, 304), out)
    }

    @Test
    fun 正方形はどちらの枠でも中央を切り取るだけで済む() {
        for ((w, h) in listOf(1500f to 1000f, 1000f to 1500f, 1000f to 1000f)) {
            val out = WidgetRenderer.plan(w, h, listOf(portrait, landscape), square = true).out
            for (f in listOf(portrait, landscape)) {
                // ホーム画面の centerCrop が掛ける倍率。1 以下なら引き伸ばさない
                val s = max(f.w / out.w.toFloat(), f.h / out.h.toFloat())
                assertTrue("写真 ${w}x$h 枠 $f 絵 $out", s <= 1.01f)
            }
            assertTrue("必要なところより大きく作らない", out.w <= max(portrait.w, landscape.w) * 2 && out.h <= max(portrait.h, landscape.h) * 2)
        }
    }

    @Test
    fun ホーム画面の渡した縦と横の大きさを読む() {
        val sizes = Bundle().apply {
            putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(172.19f, 224f), SizeF(306.29f, 135.62f)))
        }
        assertEquals(listOf(SizeF(172.19f, 224f), SizeF(306.29f, 135.62f)), WidgetUpdater.framesDp(sizes))
        // 大きさの一覧がないとき：縦は（最小の幅・最大の高さ）、横は（最大の幅・最小の高さ）
        val minMax = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 172)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 224)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 306)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 135)
        }
        assertEquals(listOf(SizeF(172f, 224f), SizeF(306f, 135f)), WidgetUpdater.framesDp(minMax))
        assertEquals("何もなければ 2×2 の目安", listOf(SizeF(180f, 180f)), WidgetUpdater.framesDp(Bundle()))
    }

    @Test
    fun 正方形の台は枠の短いほうに合わせる() {
        assertEquals(SizeF(172f, 172f), WidgetUpdater.squareOf(SizeF(172f, 224f)))
        assertEquals(SizeF(135f, 135f), WidgetUpdater.squareOf(SizeF(306f, 135f)))
    }

}
