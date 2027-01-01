package io.github.lighttable.ui.components

import io.github.lighttable.data.db.TagEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** タグのシートの行（H-18） */
class TagSheetRowsTest {

    private val trip = TagEntity(id = 1, name = "旅", createdAt = 0, position = 0)
    private val sea = TagEntity(id = 2, name = "海", createdAt = 0, position = 1)
    private val cat = TagEntity(id = 3, name = "猫", createdAt = 0, position = 2)
    private val tags = listOf(trip, sea, cat)

    @Test
    fun 開いたときは_近い日のタグと付いているタグを並べる() {
        assertEquals(listOf(trip, cat), tagSheetRows(tags, near = setOf(1), selected = setOf(3), kept = emptySet()))
    }

    @Test
    fun 撮影日時のない写真から外したタグも_開いているあいだは行が残る() {
        // 撮影日時がないので近い日のタグはない。付いている「海」を外しても行が残り、もう一度押して付け直せる
        val open = tagSheetRows(tags, near = emptySet(), selected = setOf(2), kept = emptySet())
        assertEquals(listOf(sea), open)
        val removed = tagSheetRows(tags, near = emptySet(), selected = emptySet(), kept = open.map { it.id }.toSet())
        assertEquals(listOf(sea), removed)
    }

    @Test
    fun 残した行も_並びはタグの順のまま動かない() {
        // 開いたときは「旅」「海」「猫」。「海」を外しても間に残り、並びは変わらない
        val removed = tagSheetRows(tags, near = setOf(1), selected = setOf(3), kept = setOf(1, 2, 3))
        assertEquals(listOf(trip, sea, cat), removed)
    }
}
