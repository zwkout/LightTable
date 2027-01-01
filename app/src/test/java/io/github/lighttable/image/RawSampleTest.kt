package io.github.lighttable.image

import io.github.lighttable.widget.WidgetRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** RAW の読み方（D-4。サムネイルとウィジェットは、メーカーノートの中のプレビューも探し、RAW を読むなら間引いて読む） */
class RawSampleTest {
    @Test
    fun 長い辺が下限を下回らないところまで半分ずつ間引く() {
        assertEquals("下限 0 は元の大きさ", 1, rawSampleSize(6000, 0))
        assertEquals(4, rawSampleSize(6000, 1024))
        assertEquals(2, rawSampleSize(6000, 3000))
        assertEquals("下限より小さい RAW は間引かない", 1, rawSampleSize(800, 1024))
    }

    @Test
    fun ウィジェットの絵は間引いて読む() {
        // 2×2 のウィジェット（数百 px）に、24MP（長い辺 6000）の RAW を元の大きさで読まない
        val longSide = 520
        val min = WidgetRenderer.rawMinDecodeLong(longSide)
        assertTrue("絵の大きさより小さくは読まない", min >= longSide)
        assertTrue("間引いて読む", rawSampleSize(6000, min) > 1)
        assertTrue("メーカーノートの中のプレビューも探す（Leica M の DNG は 1472×976 がある）", WidgetRenderer.RAW_MAKER_NOTE_PREVIEW)
    }
}
