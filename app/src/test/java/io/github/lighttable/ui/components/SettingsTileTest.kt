package io.github.lighttable.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsTileTest {
    private fun tiles(count: Int) = (0 until count).map { SettingsTile.at(it, count) }

    @Test
    fun `まとまりの行の数で、外側の角を丸める行が決まる`() {
        assertEquals(listOf(SettingsTile.Single), tiles(1))
        assertEquals(listOf(SettingsTile.First, SettingsTile.Last), tiles(2))
        assertEquals(listOf(SettingsTile.First, SettingsTile.Middle, SettingsTile.Last), tiles(3))
    }
}
