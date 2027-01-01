package io.github.lighttable.widget

import android.app.Application
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ViewFlipper
import io.github.lighttable.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * ウィジェットの 2 つのレイアウト（アスペクト比・正方形）は、台・送りの動き・空のロゴが同じ（D-11）。
 * 違うのは写真の入れ物の中と、正方形では台を枠の短いほうに合わせることだけ
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class WidgetLayoutTest {
    private val app = RuntimeEnvironment.getApplication()
    private val margin = app.resources.getDimensionPixelSize(R.dimen.widget_margin)

    private fun inflate(layout: Int): View = LayoutInflater.from(app).inflate(layout, FrameLayout(app), false)

    @Test
    fun 台と送りの動きと空のロゴは同じ() {
        for (layout in listOf(R.layout.widget_slideshow, R.layout.widget_slideshow_square)) {
            val whole = inflate(layout)
            assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, whole.layoutParams.width)
            val root = whole.findViewById<View>(android.R.id.background)
            assertEquals(listOf(margin, margin, margin, margin), listOf(root.paddingLeft, root.paddingTop, root.paddingRight, root.paddingBottom))
            assertTrue(root.clipToOutline)
            assertNotNull(root.background)

            val clip = root.findViewById<View>(R.id.widget_clip)
            assertTrue(clip.clipToOutline)
            assertEquals(app.getString(R.string.widget_name), clip.contentDescription)

            val flipper = root.findViewById<ViewFlipper>(R.id.widget_flipper)
            assertNotNull("入る動き", flipper.inAnimation)
            assertNotNull("出る動き", flipper.outAnimation)
            assertEquals(false, flipper.isAutoStart)
            assertEquals(2, flipper.childCount)
            assertNotNull(root.findViewById(R.id.widget_slot_0))
            assertNotNull(root.findViewById(R.id.widget_photo_1))

            val empty = root.findViewById<ImageView>(R.id.widget_empty)
            assertEquals(View.GONE, empty.visibility)
            assertEquals(app.getString(R.string.widget_empty), empty.contentDescription)
            assertNotNull(empty.drawable)
            assertNotNull(empty.imageTintList)
            assertEquals(ImageView.ScaleType.CENTER, empty.scaleType)
        }
    }

    @Test
    fun 写真の入れ物の中だけが違う() {
        val aspect = inflate(R.layout.widget_slideshow).findViewById<ImageView>(R.id.widget_photo_0)
        val square = inflate(R.layout.widget_slideshow_square).findViewById<ImageView>(R.id.widget_photo_0)
        assertEquals(ImageView.ScaleType.FIT_CENTER, aspect.scaleType)
        assertEquals(ImageView.ScaleType.CENTER_CROP, square.scaleType)
    }

    @Test
    fun 正方形の台は_枠の短いほうに合わせて中央に置く() {
        // 縦長（エミュレータ）・横長・ちょうど正方形の枠
        for ((w, h) in listOf(456 to 592, 808 to 360, 400 to 400)) {
            val whole = inflate(R.layout.widget_slideshow_square)
            whole.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            whole.layout(0, 0, w, h)
            val tile = whole.findViewById<View>(android.R.id.background)
            val side = minOf(w, h)
            assertEquals("枠 ${w}x$h の台の幅", side, tile.width)
            assertEquals("枠 ${w}x$h の台の高さ", side, tile.height)
            assertEquals((w - side) / 2, tile.left)
            assertEquals((h - side) / 2, tile.top)
            // 写真の入れ物は、台の余白の内側いっぱい
            assertEquals(side - margin * 2, whole.findViewById<View>(R.id.widget_clip).width)
            assertEquals(side - margin * 2, whole.findViewById<View>(R.id.widget_photo_0).height)
        }
    }
}
