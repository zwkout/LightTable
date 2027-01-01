package io.github.lighttable.ui.navigation

import androidx.navigationevent.NavigationEvent
import io.github.lighttable.ui.theme.LtMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp

/** 戻るときの今の画面の動き（SPEC 4.8。カードになって指に付き、離すと右の外へ飛ぶ。値は新しい X の録画を測ったもの） */
class BackPreviewTest {

    private val width = 1080f

    /** 420dpi（1dp = 2.625px）の端末 */
    private val m = BackMetrics(width, shrink = 28f * 2.625f, edgeGap = 8f * 2.625f)

    /** 縮みきったときの寄り */
    private val lean = width * 0.05f - m.edgeGap

    private fun event(x: Float, y: Float = 1200f, edge: Int = NavigationEvent.EDGE_RIGHT) = NavigationEvent(edge, 0f, x, y)

    /** 右の端の (1080, 1200) から [dx]・[dy] 動かしたときのカード */
    private fun drag(dx: Float, dy: Float = 0f) = dragFrame(event(width), event(width + dx, 1200f + dy), m)

    /** カードの右の端 */
    private fun BackFrame.right() = width / 2f + width * scale / 2f + x

    /** カードの左の端 */
    private fun BackFrame.left() = width / 2f - width * scale / 2f + x

    // --- 引いているあいだ ---

    @Test
    fun 引き始めは全画面のまま() {
        val f = drag(0f)
        assertEquals(1f, f.scale, 0f)
        assertEquals(0f, f.x, 0f)
        assertEquals(0f, f.corner, 0f)
        assertEquals(0f, f.scrim, 0f)
    }

    @Test
    fun 縮みは引いた距離で決まり_引き始めにほぼ終わる() {
        for (dx in listOf(20f, 70f, 140f, 500f)) {
            assertEquals(1f - 0.1f * (1f - exp(-dx / m.shrink)), drag(-dx).scale, 1e-4f)
        }
        assertTrue(drag(-3f * m.shrink).scale < 0.906f)
        assertEquals(LtMotion.BACK_MIN_SCALE, drag(-1000f).scale, 1e-3f)
    }

    @Test
    fun 指の動いた分の半分だけ付いて動き_引く向きへ寄る() {
        val f = drag(-600f, 200f)
        assertEquals(-300f - lean, f.x, 0.1f)
        assertEquals(100f, f.y, 1e-3f)
        assertEquals(-100f, drag(-600f, -200f).y, 1e-3f)
        // 寄りだけなら、寄る側の端に余白が残る
        assertEquals(m.edgeGap, f.left() + 300f, 0.1f)
    }

    @Test
    fun 左の端から引くと左右が逆になる() {
        val r = drag(-400f, 80f)
        val l = dragFrame(event(0f, edge = NavigationEvent.EDGE_LEFT), event(400f, 1280f, NavigationEvent.EDGE_LEFT), m)
        assertEquals(-r.x, l.x, 1e-3f)
        assertEquals(r.y, l.y, 0f)
        assertEquals(r.scale, l.scale, 0f)
    }

    @Test
    fun 縮む中心は_指を置いた高さのまま() {
        assertEquals(1200f, drag(-300f, 500f).pivotY)
        assertNull(BackFrame.Full.pivotY)
    }

    @Test
    fun 角丸と暗さは縮みの出だしで出きる() {
        assertTrue(drag(-5f).corner in 0.1f..0.9f)
        assertEquals(1f, drag(-20f).corner, 0f)
        assertEquals(1f, drag(-20f).scrim, 0f)
    }

    @Test
    fun 引き始めの端より外へ戻しても_縮まない() {
        assertEquals(1f, drag(30f).scale, 0f)
        assertEquals(0f, drag(30f).scrim, 0f)
    }

    @Test
    fun 指のない戻るでは動かない() {
        assertEquals(BackFrame.Full, dragFrame(event(0f, edge = NavigationEvent.EDGE_NONE), event(300f, edge = NavigationEvent.EDGE_NONE), m))
    }

    // --- 離したあと ---

    @Test
    fun 離すと今の位置から始まり_大きさと高さと角丸はそのまま_右の外で終わる() {
        for (dx in listOf(-900f, -600f, -100f)) {
            val from = drag(dx, 120f)
            assertEquals(from, flyFrame(from, 0f, width))
            val end = flyFrame(from, 1f, width)
            assertEquals(width, end.x, 1e-2f)
            assertTrue(end.left() >= width)
            assertEquals(from.scale, end.scale, 0f)
            assertEquals(from.y, end.y, 0f)
            assertEquals(from.corner, end.corner, 0f)
            assertEquals(from.pivotY, end.pivotY)
            assertEquals(0f, end.scrim, 1e-4f)
        }
    }

    @Test
    fun 飛ぶ動きは_出だしが速く_あとで緩み_暗さも同じ割合で消える() {
        val from = drag(-300f)
        val half = flyFrame(from, 0.5f, width)
        assertEquals(from.x + (width - from.x) * 0.75f, half.x, 0.1f)
        assertEquals(from.scrim * 0.25f, half.scrim, 1e-3f)
    }

    @Test
    fun 戻るボタンは_全画面から縮みながら飛ぶ() {
        assertEquals(1f, flyFrame(BackFrame.Full, 0f, width).scale, 0f)
        assertTrue(flyFrame(BackFrame.Full, 0.3f, width).let { it.scale < 1f && it.x > 0f })
        assertEquals(LtMotion.BACK_MIN_SCALE, flyFrame(BackFrame.Full, 1f, width).scale, 1e-4f)
    }

    @Test
    fun 取り消すと_今の位置から全画面へ戻る() {
        val from = drag(-300f, 200f)
        assertEquals(from.x, settleFrame(from, 0f).x, 1e-3f)
        val end = settleFrame(from, 1f)
        assertEquals(1f, end.scale, 1e-4f)
        assertEquals(0f, end.x, 1e-3f)
        assertEquals(0f, end.y, 1e-3f)
        assertEquals(0f, end.corner, 1e-4f)
        assertEquals(0f, end.scrim, 1e-4f)
    }

    @Test
    fun 範囲の外の割合は端にそろえる() {
        assertEquals(flyFrame(BackFrame.Full, 1f, width), flyFrame(BackFrame.Full, 1.3f, width))
        assertEquals(flyFrame(BackFrame.Full, 0f, width), flyFrame(BackFrame.Full, -0.3f, width))
    }

    // --- どの画面が退くか ---

    /** ライブラリの上に [ids] を順に開いたところ。どれも組み立てられている */
    private fun opened(vararg ids: String) = BackGesture().also { g ->
        g.metrics = m
        (listOf("library") + ids).fold(null as String?) { below, id ->
            g.onTop(id, below)
            g.enter(id)
            id
        }
    }

    @Test
    fun 開く動きの途中で戻っても_開いた画面だけが飛ぶ() {
        // どの画面も落ち着いていない（setIdle が来ていない）。前は、ライブラリが飛んで真っ白になるか、動きが出なかった（2026-12-28）
        val g = opened("list")
        g.onTop("library", null)
        assertEquals(BackPhase.Fly, g.card("list")?.phase)
        assertEquals(BackFrame.Full, g.card("list")?.from)
        assertNull(g.card("library"))
        assertTrue(g.captures("library"))
    }

    @Test
    fun 開く動きの途中で引いても_開いた画面だけが指に付く() {
        val g = opened("list")
        g.onMove(event(width))
        // 開く動きの途中では、後ろの画面からも「退く」と届く
        g.onLeaving("library")
        g.onLeaving("list")
        assertNull(g.card("library"))
        assertEquals(BackPhase.Drag, g.card("list")?.phase)
        g.onMove(event(width - 400f))
        g.onTop("library", null)
        g.onRelease()
        assertEquals(BackPhase.Fly, g.card("list")?.phase)
        assertEquals(-200f - lean, g.card("list")!!.from.x, 1f)
        assertNull(g.card("library"))
    }

    @Test
    fun 引いているあいだは飛ばず_戻さずに離すと全画面へ戻る() {
        val g = opened("list")
        g.onMove(event(width))
        g.onLeaving("list")
        g.onMove(event(width - 400f))
        assertEquals(BackPhase.Drag, g.card("list")?.phase)
        g.onRelease()
        assertEquals(BackPhase.Settle, g.card("list")?.phase)
        // 戻りきる前に引き直すと、また指に付く
        g.onMove(event(width, 900f))
        assertEquals(BackPhase.Drag, g.card("list")?.phase)
        assertEquals(1, listOf("library", "list").count { g.card(it) != null })
    }

    @Test
    fun 取り消したあと進むと_カードにならない() {
        // 戻りきった印が来なくても、進むときに外す（J-16）。後ろの絵も外し、開いた画面を隠さない
        val g = opened("settings")
        g.onMove(event(width))
        g.onLeaving("settings")
        g.onRelease()
        g.onTop("licenses", "settings")
        assertNull(g.card("settings"))
        assertFalse(g.captures("library"))
        assertFalse(g.captures("settings"))
    }

    @Test
    fun 続けて2回戻ると_先の画面も飛んだまま() {
        val g = opened("settings", "licenses")
        g.onTop("settings", "library")
        g.onTop("library", null)
        assertEquals(BackPhase.Fly, g.card("licenses")?.phase)
        assertEquals(BackPhase.Fly, g.card("settings")?.phase)
        assertTrue(g.captures("library"))
    }

    @Test
    fun すぐ続けて2回戻り_間の画面がまだ組み立てられていなくても_行き先を見せる() {
        // 前は、間の画面がカードの後ろに残って止まり、行き先へ急に切り替わった
        val g = opened("settings", "licenses")
        g.leave("settings")
        g.onTop("settings", "library")
        g.onTop("library", null)
        assertEquals(BackPhase.Fly, g.card("licenses")?.phase)
        assertNull(g.card("settings"))
        assertTrue(g.captures("library"))
        assertFalse(g.captures("settings"))
    }

    @Test
    fun 飛んでいる画面は_絵に写し終えたら触れなくする() {
        val g = opened("list")
        g.onTop("library", null)
        assertFalse(g.card("list")!!.detached)
        g.onRecorded("list")
        assertTrue(g.card("list")!!.detached)
    }

    @Test
    fun まとめて閉じると_上にあった画面がどれも退く() {
        val g = opened("settings", "licenses")
        g.leave("settings")
        g.onTop("library", null)
        // 組み立てられていない画面は飛ばさない
        assertNull(g.card("settings"))
        assertEquals(BackPhase.Fly, g.card("licenses")?.phase)
    }

    @Test
    fun 戻ってすぐ同じ画面を開き直しても_先の画面は飛び続け_新しい画面を隠さない() {
        val g = opened("list")
        g.onTop("library", null)
        g.onTop("list2", "library")
        assertEquals(BackPhase.Fly, g.card("list")?.phase)
        assertNull(g.card("list2"))
        assertFalse(g.captures("library"))
        g.enter("list2")
        g.onTop("library", null)
        assertEquals(BackPhase.Fly, g.card("list2")?.phase)
    }

    @Test
    fun ビューアを閉じるときは_カードも後ろの絵も出さない() {
        // ビューアは BackPreviewScreen を使わないので、組み立てられた知らせが来ない
        val g = opened("list")
        g.onTop("viewer", "list")
        g.onMove(event(width))
        assertFalse(g.captures("list"))
        g.onTop("list", "library")
        g.onRelease()
        assertNull(g.card("viewer"))
        assertFalse(g.captures("list"))
    }

    @Test
    fun ビューアを開いてすぐ戻っても_一覧をカードにしない() {
        // 一覧がビューアへ進んだときの「退き始めた」が、戻ったあとに届く。前は一覧がカードになり、写真の場所が約 0.3 秒空いた
        val g = opened("list")
        g.onTop("viewer", "list")
        g.onMove(event(0f, edge = NavigationEvent.EDGE_NONE))
        g.onTop("list", "library")
        g.onLeaving("list")
        assertNull(g.card("list"))
        g.onRelease()
        assertNull(g.card("list"))
        assertFalse(g.captures("library"))
    }

    @Test
    fun 履歴から戻って_下の画面を初めて知るときも_戻る画面が分かる() {
        val g = BackGesture()
        g.onTop("list", "library")
        g.enter("list")
        g.onTop("library", null)
        assertEquals(BackPhase.Fly, g.card("list")?.phase)
    }

    @Test
    fun 画面の中で受ける戻るでは_カードにならない() {
        // 選択の解除など。指の動きは届くが、画面は退き始めない
        val g = opened("list")
        g.onMove(event(width))
        g.onMove(event(width - 300f))
        assertNull(g.card("list"))
        g.onRelease()
        assertNull(g.card("list"))
    }
}
