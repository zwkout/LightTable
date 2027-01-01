package io.github.lighttable.ui.album

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 一度に渡せる数を超えたら、共有・削除・移すを押せなくする（棚卸し G-5。2026-12-07 に利用者が決めた） */
class SelectionLimitTest {

    @Test
    fun 共有は300枚まで() {
        assertTrue(canShare(1))
        assertTrue(canShare(SHARE_MAX_PHOTOS))
        assertFalse(canShare(SHARE_MAX_PHOTOS + 1))
        assertFalse(canShare(0))
    }

    @Test
    fun 削除と移すは1000枚まで() {
        assertTrue(canSendAtOnce(BULK_MAX_PHOTOS, files = 2 * BULK_MAX_PHOTOS))
        assertFalse(canSendAtOnce(BULK_MAX_PHOTOS + 1, files = null))
        assertFalse(canSendAtOnce(0, files = 0))
    }

    @Test
    fun ファイルの数が2000を超えても押せない_数える前は枚数だけで決める() {
        // RAW+JPG と編集の書き出しの組を 700 枚選ぶと 2,100 ファイル
        assertFalse(canSendAtOnce(700, files = REQUEST_MAX_FILES + 1))
        assertTrue(canSendAtOnce(700, files = REQUEST_MAX_FILES))
        assertTrue(canSendAtOnce(700, files = null))
    }

    @Test
    fun 位置を付けるも削除と移すと同じく1000枚と2000ファイルまで() {
        // 端末の確認（createWriteRequest）は 1 回 2,000 件まで（G-19。2026-12-08 に利用者が決めた）
        assertTrue(canAddLocation(BULK_MAX_PHOTOS, files = REQUEST_MAX_FILES))
        assertFalse(canAddLocation(BULK_MAX_PHOTOS + 1, files = null))
        assertFalse(canAddLocation(700, files = REQUEST_MAX_FILES + 1))
        assertFalse(canAddLocation(0, files = 0))
    }
}
