package io.github.lighttable.ui.gallery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ギャラリーの現れたものの覚え。一覧が変わって段の組み方が変わると、段のキー（b-先頭の写真）が変わる。
 * すでに出ていた写真だけの段は、新しいキーでも現れ直させない（棚卸し G-6。エミュレータで、前の写真を 1 枚消すと、
 * 見えていた写真が 144ms 以上消えてから 650〜800ms かけて薄く現れ直した）
 */
class GalleryRevealTest {

    @Test
    fun 出た写真だけの段は_新しいキーでも済んでいる() {
        val r = GalleryReveal(emptyList())
        r.markShown("b-1", listOf(1L, 2L))
        r.markShown("b-3", listOf(3L))
        // 1 枚目が消えて、2 と 3 が 1 つの段になった
        assertTrue(r.isDone("b-2", listOf(2L, 3L)))
    }

    @Test
    fun まだ出ていない写真を含む段は現れる() {
        val r = GalleryReveal(emptyList())
        r.markShown("b-1", listOf(1L, 2L))
        assertFalse(r.isDone("b-2", listOf(2L, 9L)))
        assertFalse(r.isDone("b-9", listOf(9L)))
    }

    @Test
    fun 写真のない項目はキーで決める() {
        val r = GalleryReveal(emptyList())
        assertFalse(r.isDone("divider-2026-11-21", emptyList()))
        r.markShown("divider-2026-11-21", emptyList())
        assertTrue(r.isDone("divider-2026-11-21", emptyList()))
    }

    @Test
    fun 覚えを戻した直後は見えているものを動かさない() {
        assertTrue(GalleryReveal(listOf("b-1")).isDone("b-5", listOf(5L)))
    }
}
