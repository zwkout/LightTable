package io.github.lighttable.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImportSpaceTest {

    private val mb = 1024L * 1024

    @Test
    fun 足りていれば_0() {
        assertEquals(0L, ImportSpace.shortfall(copyBytes = 500 * mb, availableBytes = 10_000 * mb))
    }

    @Test
    fun 足りなければ足りない量を返す_余裕の分も含める() {
        assertEquals(300 * mb, ImportSpace.shortfall(copyBytes = 1_000 * mb, availableBytes = 900 * mb, reserveBytes = 200 * mb))
        assertEquals("余裕に食い込むだけでも足りない", 50 * mb, ImportSpace.shortfall(copyBytes = 850 * mb, availableBytes = 1_000 * mb, reserveBytes = 200 * mb))
    }

    @Test
    fun 空きが分からないときと_コピーがないときは_0() {
        assertEquals(0L, ImportSpace.shortfall(copyBytes = 1_000 * mb, availableBytes = null))
        assertEquals(0L, ImportSpace.shortfall(copyBytes = 0, availableBytes = 0))
    }

    @Test
    fun 足りないときの表示は_コピーする量と_余裕を引いた空き() {
        val s = ImportSpace.shortage(copyBytes = 1_000 * mb, availableBytes = 900 * mb, reserveBytes = 200 * mb)
        assertEquals(ImportSpace.Shortage(needBytes = 1_000 * mb, freeBytes = 700 * mb), s)
        // 空きが余裕より少なければ、使える空きは 0
        assertEquals(ImportSpace.Shortage(needBytes = 10 * mb, freeBytes = 0), ImportSpace.shortage(copyBytes = 10 * mb, availableBytes = 150 * mb, reserveBytes = 200 * mb))
    }

    @Test
    fun 足りているときと_空きが分からないときは_表示しない() {
        assertNull(ImportSpace.shortage(copyBytes = 500 * mb, availableBytes = 10_000 * mb))
        assertNull(ImportSpace.shortage(copyBytes = 1_000 * mb, availableBytes = null))
        assertNull(ImportSpace.shortage(copyBytes = 0, availableBytes = 0))
    }

    @Test
    fun 計画のコピーの合計() {
        val plan = ImportPlanner.Plan(listOf(ImportPlanner.Copy("a", "a"), ImportPlanner.Copy("bb", "bb")), emptyList<String>())
        assertEquals(3L, ImportSpace.copyBytes(plan) { it.length.toLong() })
    }
}
