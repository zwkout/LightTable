package io.github.lighttable.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** 一覧の組の印の読み上げ（C-20。編集の書き出しの組でも「RAW と JPG」と読まれていた） */
class PairBadgeTest {
    @Test
    fun 代表が編集の書き出しなら編集の組() {
        assertEquals(PairBadge.Edited, PairBadge.of("L1004120_edit.JPG"))
        assertEquals(PairBadge.Edited, PairBadge.of("L1004120_edit2.jpg"))
    }

    @Test
    fun そうでなければ_RAW_と代表の形式の組() {
        assertEquals(PairBadge.Raw("JPG"), PairBadge.of("L1004120.JPG"))
        assertEquals(PairBadge.Raw("JPG"), PairBadge.of("dscf0001.jpeg"))
        assertEquals(PairBadge.Raw("HEIC"), PairBadge.of("A.HEIC"))
    }
}
