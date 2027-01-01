package io.github.lighttable.ui.viewer

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class FitFrameTest {

    // 400×600 の画面で、上 20・下 40 を空けて収めた縦長の写真（中心は画面の中央から 10 上）
    private val tall = FitFrame(w = 400f, h = 600f, cw = 270f, ch = 540f, base = Offset(0f, -10f))

    @Test
    fun 等倍では空けた範囲の中央に留める() {
        assertEquals(0f to 0f, tall.rangeY(1f))
        assertEquals(Offset.Zero, tall.clamp(Offset(30f, -50f), 1f))
    }

    @Test
    fun 拡大すると写真の端が画面の端に来るまで動かせる() {
        // 2 倍で高さ 1080。上下に 240 ずつはみ出し、中心のずれ 10 を戻した分だけ下へ余計に動く
        assertEquals(-230f to 250f, tall.rangeY(2f))
        assertEquals(-70f to 70f, tall.rangeX(2f))
    }

    @Test
    fun 画面に届くまでは等倍の位置から画面の中央へ移る() {
        // 570 / 540 倍で、高さが 540 と 600 の真ん中の 570
        val (top, bottom) = tall.rangeY(570f / 540f)
        assertEquals(5f, top, 0.01f)
        assertEquals(5f, bottom, 0.01f)
    }

    @Test
    fun 空けがなければ中央から上下左右に同じだけ動かせる() {
        val frame = FitFrame(w = 400f, h = 600f, cw = 400f, ch = 300f, base = Offset.Zero)
        assertEquals(-200f to 200f, frame.rangeX(2f))
        assertEquals(0f to 0f, frame.rangeY(2f))
        assertEquals(-150f to 150f, frame.rangeY(3f))
    }
}
