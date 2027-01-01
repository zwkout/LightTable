package io.github.lighttable.ui.edit

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 保存の結果を出したあとの、保存中の印（棚卸し C の「直した版で新しく見えたもの」：保存のあとの一瞬の色） */
class SaveResultTest {
    @Test
    fun 保存できたらビューアへ切り替わるまで保存中のままにする() {
        // 保存中を解くと、ビューアへ切り替わるまでの 0.1〜0.2 秒、× と「保存」が濃い色に戻って見えていた
        assertTrue(SaveResult.Saved(1).keepsSaving)
    }

    @Test
    fun 保存に失敗したら保存中を解く() {
        // 編集の画面に残るので、もう一度保存できるようにする
        assertFalse(SaveResult.Failed.keepsSaving)
    }
}
