package io.github.lighttable.ui.album

import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.exif.FileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** 選択中に表紙が替わったとき、選択を新しい表紙に付け替える（棚卸し G-1。2026-12-07 に利用者が決めた） */
class SelectionRemapTest {

    private fun photo(id: Long, shotKey: String? = null, pairKey: String? = null, missingSince: Long? = null) = PhotoEntity(
        id = id, mediaStoreId = id, albumId = 1, mediaKind = MediaKind.Image, fileKind = FileKind.JPEG,
        fileName = "P$id.JPG", mimeType = null, sizeBytes = 1, dateModified = 1, generation = 1, takenAt = null,
        shotKey = shotKey, pairKey = pairKey, missingSince = missingSince,
    )

    @Test
    fun 同じショットの新しい表紙に付け替える() {
        // 選んだ表紙 1 のショットに新しい版 9 が増えて表紙になった。1 は一覧から外れる
        val shown = listOf(photo(9, shotKey = "s"), photo(2, shotKey = "t"))
        val rows = mapOf(1L to photo(1, shotKey = "s"))
        assertEquals(setOf(9L, 2L), remapSelection(setOf(1L, 2L), shown, rows))
    }

    @Test
    fun 同じ組の新しい代表に付け替える() {
        // アルバムの一覧で、編集の書き出しが組の代表になった
        val shown = listOf(photo(9, pairKey = "p"))
        val rows = mapOf(1L to photo(1, pairKey = "p"))
        assertEquals(setOf(9L), remapSelection(setOf(1L), shown, rows))
    }

    @Test
    fun ショットが一覧から消えたら外す() {
        // タグを外した、よそで消された（行がない・消えた印がある）
        val shown = listOf(photo(2, shotKey = "t"))
        assertEquals(emptySet<Long>(), remapSelection(setOf(1L), shown, mapOf(1L to photo(1, shotKey = "s"))))
        assertEquals(emptySet<Long>(), remapSelection(setOf(1L), shown, emptyMap()))
        assertEquals(emptySet<Long>(), remapSelection(setOf(1L), listOf(photo(9, shotKey = "s")), mapOf(1L to photo(1, shotKey = "s", missingSince = 5))))
    }

    @Test
    fun 一覧に同じ鍵の写真が2枚あれば_どちらとも決めずに外す() {
        val shown = listOf(photo(8, shotKey = "s"), photo(9, shotKey = "s"))
        assertEquals(emptySet<Long>(), remapSelection(setOf(1L), shown, mapOf(1L to photo(1, shotKey = "s"))))
    }

    @Test
    fun 変わらなければ同じもの_選択モードでなければそのまま() {
        val s = setOf(2L)
        assertSame(s, remapSelection(s, listOf(photo(2)), emptyMap()))
        assertNull(remapSelection(null, listOf(photo(2)), emptyMap()))
    }
}
