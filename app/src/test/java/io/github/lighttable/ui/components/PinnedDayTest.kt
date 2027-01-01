package io.github.lighttable.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class PinnedDayTest {

    @Test
    fun 押し上げの始めは線の下の空きの分だけ動かさない() {
        // 留まっている・まだ上の端に着いていない
        assertEquals(0f, pushedDayHold(0f, 6f), 0f)
        assertEquals(0f, pushedDayHold(-40f, 6f), 0f)
        // 押された分をそのまま戻すので、見た目は動かない
        assertEquals(4f, pushedDayHold(4f, 6f), 0f)
        // そのあとは、次の日と同じだけ動く
        assertEquals(6f, pushedDayHold(30f, 6f), 0f)
    }

    @Test
    fun 文字と線は上の端で切れる前に消える() {
        assertEquals(1f, pushedDayAlpha(-40f, 24f), 0f)
        assertEquals(1f, pushedDayAlpha(0f, 24f), 0f)
        assertEquals(0.5f, pushedDayAlpha(12f, 24f), 0f)
        assertEquals(0f, pushedDayAlpha(24f, 24f), 0f)
        assertEquals(0f, pushedDayAlpha(60f, 24f), 0f)
    }

    /** 見出しは高さ 174・線の下の空き 16・上に隠す分 26（px） */
    private fun line(y: Int) = pinnedDayLine(y, height = 174, tuck = 26f, lineBottom = 16f)

    @Test
    fun ピンチの動きで切り取る線は_押し上げの始めは止まっている() {
        assertEquals(132f, line(-26), 0f)
        assertEquals(132f, line(-36), 0f)
        // 線の下の空きの分を過ぎたら、次の日といっしょに上がる
        assertEquals(128f, line(-46), 0f)
    }
}
