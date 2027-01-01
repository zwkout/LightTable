package io.github.lighttable.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** RAW を大きく出す・書き出すときの読み方（C-3。画面と書き出しで 1 つの判定） */
class RawPictureTest {
    /** 編集の画面が読む大きさ（EditViewModel の PREVIEW_SIDE） */
    private val editScreen = 2048

    @Test
    fun プレビューが小さすぎる_RAW_は画面も書き出しも_RAW_そのものを読む() {
        // M262 の DNG の IFD にあるプレビューは 160×120
        assertFalse("画面", rawPreviewEnough(160, editScreen))
        assertFalse("書き出し", rawPreviewEnough(160))
        assertFalse(rawPreviewEnough(1023, editScreen))
        assertFalse(rawPreviewEnough(1023))
    }

    @Test
    fun プレビューが十分な_RAW_は画面も書き出しもプレビューを読む() {
        for (long in listOf(1024, 1472, 6000)) {
            assertTrue("画面 $long", rawPreviewEnough(long, editScreen))
            assertTrue("書き出し $long", rawPreviewEnough(long))
        }
    }

    @Test
    fun 小さく出すときはその大きさがあれば足りる() {
        // ウィジェットの絵（数百 px）は、その大きさのプレビューで足りる
        assertTrue(rawPreviewEnough(570, 520))
        assertFalse(rawPreviewEnough(160, 520))
    }

    @Test
    fun RAW_そのものを読んだ絵を回す角度() {
        // 縦位置（向き 6）：端末の読み込みが回していなければ回す
        assertEquals(90, rawTurn(90, previewLandscape = false, rawLandscape = true))
        // 端末の読み込みがすでに回していれば（プレビューと縦横が同じ）、二重に回さない
        assertEquals(0, rawTurn(90, previewLandscape = false, rawLandscape = false))
        // プレビューがなければ、Exif のとおりに回す
        assertEquals(270, rawTurn(270, previewLandscape = null, rawLandscape = true))
        // 180° はプレビューと比べられないので、Exif のとおり
        assertEquals(180, rawTurn(180, previewLandscape = true, rawLandscape = true))
        assertEquals(0, rawTurn(0, previewLandscape = true, rawLandscape = true))
    }
}
