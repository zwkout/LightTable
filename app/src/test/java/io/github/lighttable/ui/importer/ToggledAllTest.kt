package io.github.lighttable.ui.importer

import org.junit.Assert.assertEquals
import org.junit.Test

/** フィルターの行の「すべて選択／選択解除」（SPEC 4.2） */
class ToggledAllTest {
    @Test
    fun 何も選んでいなければ新規をすべて選ぶ() {
        assertEquals(setOf("a", "b"), toggledAll(emptySet(), listOf("a", "b")))
    }

    @Test
    fun 一部だけ選んであれば残りも選ぶ() {
        assertEquals(setOf("a", "b"), toggledAll(setOf("a"), listOf("a", "b")))
    }

    @Test
    fun 全部選んであれば外し_ほかの機種で選んだ分は残す() {
        assertEquals(setOf("other"), toggledAll(setOf("a", "b", "other"), listOf("a", "b")))
    }

    @Test
    fun 新規がなければ何も変えない() {
        assertEquals(setOf("other"), toggledAll(setOf("other"), emptyList()))
    }
}
