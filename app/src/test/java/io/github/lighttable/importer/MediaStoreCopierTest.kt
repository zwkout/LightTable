package io.github.lighttable.importer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** コピーした大きさの照合（MediaStoreCopier.copy） */
class MediaStoreCopierTest {

    @Test
    fun 大きさが合えば成功_違えば失敗() {
        assertTrue(MediaStoreCopier.sizeMatches(1_234, 1_234))
        assertFalse(MediaStoreCopier.sizeMatches(1_000, 1_234))
    }

    /** A-5：SAF が大きさを返さないファイルは、一覧で大きさ 0 になる（SdScanner）。照合を飛ばして取り込めるようにする */
    @Test
    fun 元の大きさが分からないときは照合しない() {
        assertTrue(MediaStoreCopier.sizeMatches(1_234, 0))
    }
}
