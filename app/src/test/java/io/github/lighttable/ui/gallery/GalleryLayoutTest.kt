package io.github.lighttable.ui.gallery

import io.github.lighttable.ui.gallery.GalleryLayout.Block
import org.junit.Assert.assertEquals
import org.junit.Test

class GalleryLayoutTest {

    private val L = 3f / 2f
    private val P = 2f / 3f
    private val S = 1f

    @Test
    fun デザインの並び_横_縦_縦縦_横_正方形() {
        assertEquals(
            listOf(Block.FullWidth(0), Block.PortraitLeft(1), Block.Pair(2, 3), Block.FullBleed(4), Block.SmallRight(5), Block.FullWidth(6)),
            GalleryLayout.layout(listOf(L, P, P, P, L, S, L)),
        )
    }

    @Test
    fun 横長だけなら_全幅_全面_小さめを繰り返す() {
        assertEquals(
            listOf(Block.FullWidth(0), Block.FullBleed(1), Block.SmallRight(2), Block.FullWidth(3), Block.FullBleed(4)),
            GalleryLayout.layout(List(5) { L }),
        )
    }

    @Test
    fun 縦長だけなら_左寄せ_2枚並び_小さめを繰り返す() {
        assertEquals(
            listOf(Block.PortraitLeft(0), Block.Pair(1, 2), Block.SmallRight(3), Block.PortraitLeft(4), Block.Pair(5, 6)),
            GalleryLayout.layout(List(7) { P }),
        )
    }

    @Test
    fun 縦長が_1_枚だけ残ったら並べない() {
        assertEquals(listOf(Block.FullWidth(0), Block.PortraitLeft(1)), GalleryLayout.layout(listOf(L, P)))
    }

    @Test
    fun 正方形は全面にしない() {
        assertEquals(listOf(Block.FullWidth(0), Block.SmallRight(1)), GalleryLayout.layout(listOf(S, S)))
    }

    @Test
    fun すべての写真が_1_回ずつ入る() {
        val aspects = listOf(L, P, S, P, L, L, P, P, S, L, P, L, L, S, P)
        val placed = GalleryLayout.layout(aspects).flatMap { it.items }
        assertEquals(aspects.indices.toList(), placed)
    }
}

/** ギャラリーの題名で、途中で折りたくないまとまり */
class GalleryTitleWordsTest {
    @Test
    fun 英数字の続きを1つのまとまりにする() {
        assertEquals(listOf("Archive", "2019–2024"), unbreakableWords("Archive 2019–2024"))
        assertEquals(listOf("AdobeLightroom"), unbreakableWords("AdobeLightroom"))
    }

    @Test
    fun かなと漢字は数えない() {
        assertEquals(emptyList<String>(), unbreakableWords("京都の散歩"))
        assertEquals(listOf("2026"), unbreakableWords("旅行 2026 夏"))
    }
}
