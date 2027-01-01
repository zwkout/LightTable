package io.github.lighttable.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import org.junit.Assert.assertEquals
import org.junit.Test

/** スクロールで避けるヘッダーの畳み方（SPEC 4.8。I-29） */
class CollapsingHeaderTest {
    private fun scroll(state: CollapsingHeaderState, dy: Float): Float =
        state.connection.onPreScroll(Offset(0f, dy), NestedScrollSource.UserInput).y

    @Test
    fun 下へ流すとヘッダーが先に避け_使った分だけ受ける() {
        val s = CollapsingHeaderState().apply { height = 100f }
        assertEquals(-30f, scroll(s, -30f), 0.001f)
        assertEquals(-30f, s.offset, 0.001f)
        // 避けきったら、残りは中身に渡す
        assertEquals(-70f, scroll(s, -200f), 0.001f)
        assertEquals(-100f, s.offset, 0.001f)
        assertEquals(0f, scroll(s, -10f), 0.001f)
    }

    @Test
    fun 上へ流すとどこにいてもまずヘッダーが戻る() {
        val s = CollapsingHeaderState(-100f).apply { height = 100f }
        assertEquals(40f, scroll(s, 40f), 0.001f)
        assertEquals(-60f, s.offset, 0.001f)
        assertEquals(60f, scroll(s, 500f), 0.001f)
        assertEquals(0f, s.offset, 0.001f)
        assertEquals(0f, scroll(s, 10f), 0.001f)
    }

    @Test
    fun 高さを測る前は何も受けない() {
        val s = CollapsingHeaderState()
        assertEquals(0f, scroll(s, -50f), 0.001f)
        assertEquals(0f, s.offset, 0.001f)
    }

    @Test
    fun 中身がスクロールできないときは畳まない() {
        // 写真の少ないアルバム、設定の下層など（SPEC 4.8。I-17）
        val s = CollapsingHeaderState().apply { height = 100f; canCollapse = { false } }
        assertEquals(0f, scroll(s, -30f), 0.001f)
        assertEquals(0f, s.offset, 0.001f)
    }

    @Test
    fun 中身が短くなっても畳んだヘッダーは戻せる() {
        val s = CollapsingHeaderState(-100f).apply { height = 100f; canCollapse = { false } }
        assertEquals(40f, scroll(s, 40f), 0.001f)
        assertEquals(-60f, s.offset, 0.001f)
    }

    @Test
    fun ヘッダーが低くなったら避けた位置も収める() {
        val s = CollapsingHeaderState(-100f).apply { height = 100f }
        s.height = 60f
        assertEquals(-60f, s.offset, 0.001f)
    }

    /** K-2：ビューアの全画面ではステータスバーの高さが 0 になり、戻るとヘッダーが高くなる */
    @Test
    fun 畳み切ったヘッダーは_高さが変わっても畳み切ったまま() {
        val s = CollapsingHeaderState().apply { height = 100f }
        scroll(s, -200f)
        s.height = 60f
        assertEquals(-60f, s.offset, 0.001f)
        s.height = 100f
        assertEquals(-100f, s.offset, 0.001f)
    }

    @Test
    fun 開いているヘッダーと途中のヘッダーは_高くなっても動かない() {
        val open = CollapsingHeaderState().apply { height = 60f; height = 100f }
        assertEquals(0f, open.offset, 0.001f)
        val half = CollapsingHeaderState().apply { height = 60f }
        scroll(half, -30f)
        half.height = 100f
        assertEquals(-30f, half.offset, 0.001f)
    }

    /** K-2：ビューアから戻ると、覚えておいた状態から作り直す。はじめはステータスバーのない低い高さで測ることも、その逆もある */
    @Test
    fun 畳み切ったまま覚えたヘッダーは_測った高さによらず畳み切って戻る() {
        fun restored(saved: Float): CollapsingHeaderState = CollapsingHeaderState().apply { height = saved }.also { scroll(it, -500f) }
            .let { CollapsingHeaderState.restore(it.save()) }
        val fromHigh = restored(100f).apply { height = 60f; height = 100f }
        assertEquals(-100f, fromHigh.offset, 0.001f)
        val fromLow = restored(60f).apply { height = 100f }
        assertEquals(-100f, fromLow.offset, 0.001f)
    }

    @Test
    fun 途中まで畳んで覚えたヘッダーは_その位置に戻る() {
        val s = CollapsingHeaderState().apply { height = 100f }
        scroll(s, -30f)
        assertEquals(-30f, CollapsingHeaderState.restore(s.save()).apply { height = 100f }.offset, 0.001f)
        assertEquals(0f, CollapsingHeaderState.restore(CollapsingHeaderState().save()).apply { height = 100f }.offset, 0.001f)
    }

    /** 横のギャラリー（全画面）ではヘッダーの中身がなくなる。縦に戻したら出し直す（LaunchedEffect の expand） */
    @Test
    fun 高さが_0_になったら_開いた状態に戻る() {
        val s = CollapsingHeaderState().apply { height = 100f }
        scroll(s, -200f)
        s.height = 0f
        assertEquals(0f, s.offset, 0.001f)
        s.height = 100f
        assertEquals(0f, s.offset, 0.001f)
    }
}
