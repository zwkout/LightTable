package io.github.lighttable.ui.map

import io.github.lighttable.ui.theme.LtMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkerTransitionsTest {

    private val z = 12f
    private val spacing = 56.0

    /** 段階 z の世界の座標で dx（dp）だけ東へ離した写真 */
    private fun east(dxDp: Double, id: Long, takenAt: Long): MapPhoto {
        val x = MapClusters.worldX(BASE_LON, z) + dxDp
        return MapPhoto(id, BASE_LAT, MapClusters.lonOf(x, z), takenAt)
    }

    // 左の 2 枚（新しいほうが表紙）と、右の 2 枚。段階 z では 2 つ、1 つ引くと 1 つにまとまる
    private val l1 = east(0.0, 1, 4_000)
    private val l2 = east(10.0, 2, 1_000)
    private val r1 = east(80.0, 3, 3_000)
    private val r2 = east(90.0, 4, 2_000)
    private val photos = listOf(l1, l2, r1, r2)

    private fun shownAt(zoom: Float) = MapClusters.cluster(MapClusters.places(photos), zoom, spacing)

    /** 動きが終わった姿（すべて止まって見えている） */
    private fun settledNow(clusters: List<PhotoCluster>) =
        MarkerTransitions.build(emptyList(), clusters, clusters).map { it.now(1f) }

    private fun MarkerSprite.at(p: MapPhoto) = toX == MarkerTransitions.x(p) && toY == MarkerTransitions.y(p)

    @Test
    fun 拡大で分かれると_表紙が同じしるしは動かずに枚数が変わり_もう一方はまとまっていた位置から出てくる() {
        val before = shownAt(z - 1)
        assertEquals(1, before.size)
        val after = shownAt(z)
        assertEquals(2, after.size)
        val sprites = MarkerTransitions.build(settledNow(before), after, after)
        assertEquals(2, sprites.size)
        val kept = sprites.single { it.key == l1.id }
        assertFalse(kept.moves)
        assertEquals(2, kept.cluster.count)
        val born = sprites.single { it.key == r1.id }
        assertEquals(MarkerTransitions.x(l1), born.fromX, 1e-9)
        assertTrue(born.at(r1))
        assertEquals(0f, born.alphaAt(0f))
        assertEquals(1f, born.alphaAt(MarkerTransitions.APPEAR_END))
        assertTrue(born.clickable && kept.clickable)
        // 表紙の新しいしるしが上
        assertTrue(kept.zIndex > born.zIndex)
    }

    @Test
    fun 縮小でまとまると_表紙が同じしるしに_もう一方が動きながら消える() {
        val before = shownAt(z)
        val after = shownAt(z - 1)
        val sprites = MarkerTransitions.build(settledNow(before), after, after)
        val kept = sprites.single { it.key == l1.id }
        assertFalse(kept.moves)
        assertEquals(4, kept.cluster.count)
        val gone = sprites.single { it.key == r1.id }
        assertFalse(gone.clickable)
        assertEquals(MarkerTransitions.x(r1), gone.fromX, 1e-9)
        assertTrue(gone.at(l1))
        assertEquals(1f, gone.alphaAt(0f))
        assertEquals(0f, gone.alphaAt(1f))
        assertTrue(gone.alphaAt(0.5f) in 0.1f..0.9f)
        assertTrue(gone.zIndex < kept.zIndex)
    }

    @Test
    fun 組が変わらなければ動かない() {
        val now = shownAt(z)
        val sprites = MarkerTransitions.build(settledNow(now), now, now)
        assertEquals(2, sprites.size)
        assertTrue(sprites.none { it.moves })
    }

    @Test
    fun どのしるしにも含まれていなかった写真は_その場に置き_300ms_の全体で薄く出す() {
        val now = shownAt(z)
        // 前は左のしるしだけが見えていた（右は画面の外）
        val old = settledNow(now).filter { it.cluster.cover.id == l1.id }
        val sprites = MarkerTransitions.build(old, now, now)
        val born = sprites.single { it.key == r1.id }
        assertEquals(born.toX, born.fromX, 0.0)
        assertEquals(born.toY, born.fromY, 0.0)
        assertFalse(born.moves)
        // 薄く出すのは画面の側（FADE_IN_MS の全体）。動きの前半で濃くなりきる出方（APPEAR_END）は使わない
        assertTrue(born.fadeIn)
        assertEquals(1f, born.alphaAt(0f))
        assertEquals(300, MarkerTransitions.FADE_IN_MS)
        assertEquals(LtMotion.ENTER, MarkerTransitions.FADE_IN_MS)
        // 前から見えていたしるしは薄く出し直さない
        assertFalse(sprites.single { it.key == l1.id }.fadeIn)
    }

    @Test
    fun 初めて開いたときは_どのしるしも薄く出す() {
        val now = shownAt(z)
        val sprites = MarkerTransitions.build(emptyList(), now, now)
        assertTrue(sprites.all { it.fadeIn && !it.moves && it.clickable })
    }

    @Test
    fun 分かれて出るしるしは薄く出し直さない() {
        val sprites = MarkerTransitions.build(settledNow(shownAt(z - 1)), shownAt(z), shownAt(z))
        assertTrue(sprites.none { it.fadeIn })
    }

    @Test
    fun 選び直しでは_置くしるしだけが増減し_分かれる動きを起こさない() {
        val all = shownAt(z)
        val left = all.filter { it.cover.id == l1.id }
        val right = all.filter { it.cover.id == r1.id }
        val start = MarkerTransitions.build(emptyList(), left, all)
        // 右へ動いて、右のしるしが置く範囲に入り、左が外れた（どちらも画面の外）
        val r = MarkerTransitions.reselect(start, right, all, onScreen = emptySet())
        assertEquals(listOf(r1.id), r.sprites.map { it.key })
        val added = r.added.single()
        assertEquals(r1.id, added.key)
        assertFalse(added.moves)
        assertFalse(added.fadeIn)
        assertEquals(1f, added.alphaAt(0f))
        assertTrue(added.clickable)
        // 両方が入れば、今のしるしはそのまま（同じもの）で、足すだけ
        val both = MarkerTransitions.reselect(start, all, all, onScreen = emptySet())
        assertTrue(both.sprites.contains(start.single()))
        assertEquals(listOf(r1.id), both.added.map { it.key })
        // 重ね順は、まとめ直しで作ったときと同じ（表紙の新しいほうが上）
        assertTrue(both.sprites.single { it.key == l1.id }.zIndex > both.sprites.single { it.key == r1.id }.zIndex)
        // 変わらなければ、同じ組を返す
        val same = MarkerTransitions.reselect(start, left, all, onScreen = emptySet())
        assertTrue(same.sprites === start)
        assertTrue(same.added.isEmpty())
    }

    @Test
    fun 選び直しで画面の中に足すしるしは薄く出す() {
        val all = shownAt(z)
        val start = MarkerTransitions.build(emptyList(), all.filter { it.cover.id == l1.id }, all)
        val r = MarkerTransitions.reselect(start, all, all, onScreen = setOf(r1.id))
        assertTrue(r.added.single().fadeIn)
    }

    @Test
    fun 選び直しても_消えていく途中のしるしはその動きを続ける() {
        val split = shownAt(z)
        val merged = shownAt(z - 1)
        val sprites = MarkerTransitions.build(settledNow(split), merged, merged)
        val gone = sprites.single { it.key == r1.id }
        val r = MarkerTransitions.reselect(sprites, merged, merged, onScreen = emptySet())
        assertTrue(r.sprites === sprites)
        assertTrue(gone in r.sprites)
    }

    @Test
    fun 行き先のないしるしは_その場で消える() {
        val now = shownAt(z)
        val left = now.filter { it.cover.id == l1.id }
        val sprites = MarkerTransitions.build(settledNow(now), left, left)
        val gone = sprites.single { it.key == r1.id }
        assertEquals(gone.fromX, gone.toX, 0.0)
        assertEquals(0f, gone.toAlpha)
    }

    @Test
    fun 動きの途中で次が来たら_今見えている位置と濃さから始める() {
        val merged = shownAt(z - 1)
        val split = shownAt(z)
        // 分かれる動きの途中（右のしるしが半分ほど出てきたところ）で、また縮小した
        val first = MarkerTransitions.build(settledNow(merged), split, split)
        val t = 0.4f
        val mid = first.map { it.now(t) }
        val born = first.single { it.key == r1.id }
        val second = MarkerTransitions.build(mid, merged, merged)
        val back = second.single { it.key == r1.id }
        assertFalse(back.clickable)
        assertEquals(born.xAt(t), back.fromX, 1e-9)
        assertEquals(born.alphaAt(t), back.fromAlpha)
        assertTrue(back.at(l1))
        // 表紙が同じしるしは、そのまま
        assertFalse(second.single { it.key == l1.id }.moves)
    }

    @Test
    fun 消えきったしるしは_次の動きに入れない() {
        val merged = shownAt(z - 1)
        val split = shownAt(z)
        val first = MarkerTransitions.build(settledNow(split), merged, merged)
        val end = first.map { it.now(1f) }
        val second = MarkerTransitions.build(end, merged, merged)
        assertEquals(listOf(l1.id), second.map { it.key })
    }

    @Test
    fun 途中の位置は世界の座標の上で直線に補う() {
        val s = MarkerSprite(PhotoCluster(l1, listOf(l1)), 10.0, 20.0, 30.0, 60.0, 0f, 1f, 0.5f, true, 1f)
        assertEquals(20.0, s.xAt(0.5f), 1e-9)
        assertEquals(40.0, s.yAt(0.5f), 1e-9)
        assertEquals(30.0, s.xAt(1f), 0.0)
        assertEquals(0.5f, s.alphaAt(0.25f), 1e-6f)
    }

    private companion object {
        const val BASE_LAT = 35.6812
        const val BASE_LON = 139.7671
    }
}
