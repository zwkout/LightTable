package io.github.lighttable.ui.map

import io.github.lighttable.geo.PlaceBounds
import io.github.lighttable.geo.PlaceRange
import io.github.lighttable.geo.contains
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.random.Random

class MapClustersTest {

    private val spacing = 56.0

    private fun cluster(photos: List<MapPhoto>, zoom: Float) = MapClusters.cluster(MapClusters.places(photos), zoom, spacing)

    /** 世界の座標で dx, dy（dp）だけ離した点。拡大の段階 z で */
    private fun near(base: MapPhoto, dxDp: Double, dyDp: Double, z: Float, id: Long, takenAt: Long?): MapPhoto {
        val x = MapClusters.worldX(base.lon, z) + dxDp
        val y = MapClusters.worldY(base.lat, z) + dyDp
        return MapPhoto(id, MapClusters.latOf(y, z), MapClusters.lonOf(x, z), takenAt)
    }

    /** 地面の上で東へ eastM、北へ northM（m）だけ離した点 */
    private fun meters(base: MapPhoto, eastM: Double, northM: Double, id: Long, takenAt: Long?): MapPhoto {
        val perDeg = 6_371_008.8 * Math.PI / 180
        return MapPhoto(id, base.lat + northM / perDeg, base.lon + eastM / (perDeg * cos(Math.toRadians(base.lat))), takenAt)
    }

    private val tokyo = MapPhoto(1, 35.6812, 139.7671, 1_000)

    /** Google マップでいちばん寄った段階 */
    private val maxZoom = 21f

    @Test
    fun 表紙から上下左右_56dp_以内の写真は_1_つにまとめ_表紙はいちばん新しい写真() {
        val z = 12f
        val a = near(tokyo, 40.0, 20.0, z, 2, 3_000)
        val b = near(tokyo, -10.0, 54.0, z, 3, 2_000)
        val far = near(tokyo, 300.0, 0.0, z, 4, 500)
        val clusters = cluster(listOf(tokyo, a, b, far), z)
        assertEquals(2, clusters.size)
        assertEquals(2L, clusters[0].cover.id)
        assertEquals(listOf(2L, 3L, 1L), clusters[0].photos.map { it.id })
        assertEquals(listOf(4L), clusters[1].photos.map { it.id })
        // 東京の写真から 50dp でも、表紙（a）からは 90dp 離れた写真は別のしるし
        val c = near(tokyo, -50.0, 0.0, z, 5, 100)
        assertEquals(listOf(listOf(2L, 1L), listOf(5L)), cluster(listOf(tokyo, a, c), z).map { cl -> cl.photos.map { it.id } })
    }

    @Test
    fun 表紙から_56dp_を越える写真は別のしるし() {
        val z = 10f
        assertEquals(2, cluster(listOf(tokyo, near(tokyo, 57.0, 0.0, z, 2, 500)), z).size)
        assertEquals(2, cluster(listOf(tokyo, near(tokyo, 0.0, -57.0, z, 2, 500)), z).size)
        assertEquals(1, cluster(listOf(tokyo, near(tokyo, 55.0, 55.0, z, 2, 500)), z).size)
    }

    @Test
    fun しるしの中心どうしは_56dp_未満にならない() {
        val rnd = Random(7)
        val photos = (1L..600L).map { MapPhoto(it, 35.0 + rnd.nextDouble() * 1.5, 139.0 + rnd.nextDouble() * 1.5, rnd.nextLong(0, 1_000_000)) }
        for (z in listOf(6f, 9f, 11f, 13f)) {
            val covers = cluster(photos, z).map { MapClusters.worldX(it.cover.lon, z) to MapClusters.worldY(it.cover.lat, z) }
            for (i in covers.indices) for (j in i + 1 until covers.size) {
                val d = maxOf(abs(covers[i].first - covers[j].first), abs(covers[i].second - covers[j].second))
                assertTrue("段階 $z で ${d}dp", d >= spacing)
            }
        }
    }

    @Test
    fun 引くとまとまり_寄るとばらける() {
        val z = 14f
        val a = near(tokyo, 80.0, 0.0, z, 2, 500)
        assertEquals(2, cluster(listOf(tokyo, a), z).size)
        assertEquals(1, cluster(listOf(tokyo, a), z - 1).size)
    }

    @Test
    fun 同じ場所_30m_以内の写真は_いちばん寄っても_1_つのしるし() {
        val a = meters(tokyo, 29.5, 0.0, 2, 500)
        val b = meters(tokyo, 0.0, -29.5, 3, 400)
        val c = meters(tokyo, -20.0, 20.0, 4, 300)
        val places = MapClusters.places(listOf(tokyo, a, b, c))
        assertEquals(1, places.size)
        assertEquals(1L, places[0].cover.id)
        val clusters = MapClusters.cluster(places, maxZoom, spacing)
        assertEquals(1, clusters.size)
        assertEquals(listOf(1L, 2L, 3L, 4L), clusters[0].photos.map { it.id })
        // 押したときの範囲（一覧・ビューア）は、束ねた写真をぜんぶ囲む
        assertTrue(clusters[0].photos.all { clusters[0].bounds.contains(it.lat, it.lon) })
        // しるしの位置は、いちばん新しい写真の位置
        assertEquals(tokyo, clusters[0].cover)
    }

    @Test
    fun 同じ場所の位置は_いちばん新しい写真で_そこから_30m_以内を束ねる() {
        // 新しい写真（a）から 30 m 以内の写真は a の場所。東京の写真から近くても、a から遠い写真は別の場所
        val a = meters(tokyo, 25.0, 0.0, 2, 5_000)
        val b = meters(tokyo, -20.0, 0.0, 3, 100)
        val places = MapClusters.places(listOf(tokyo, a, b))
        assertEquals(listOf(listOf(2L, 1L), listOf(3L)), places.map { p -> p.photos.map { it.id } })
    }

    @Test
    fun 同じ場所から_31m_以上離れた写真は_寄ると分かれる() {
        val a = meters(tokyo, 31.0, 0.0, 2, 500)
        val b = meters(tokyo, 0.0, 40.0, 3, 400)
        assertEquals(3, MapClusters.places(listOf(tokyo, a, b)).size)
        assertEquals(3, cluster(listOf(tokyo, a, b), maxZoom).size)
        // 引けば 1 つにまとまる
        assertEquals(1, cluster(listOf(tokyo, a, b), 15f).size)
    }

    @Test
    fun 撮影日時の分からない写真は表紙にしない_同じ場所の写真はまとめる() {
        val undated = tokyo.copy(id = 9, takenAt = null)
        val clusters = cluster(listOf(undated, tokyo), 18f)
        assertEquals(1, clusters.size)
        assertEquals(1L, clusters[0].cover.id)
        assertEquals(2, clusters[0].count)
        assertTrue(clusters[0].bounds.contains(tokyo.lat, tokyo.lon))
    }

    @Test
    fun まとまりの範囲は写真をすべて囲む() {
        val z = 8f
        val a = near(tokyo, 10.0, -12.0, z, 2, 2_000)
        val c = cluster(listOf(tokyo, a), z).single()
        val b = c.bounds
        assertTrue(c.photos.all { b.contains(it.lat, it.lon) })
        assertEquals(PlaceBounds.around(listOf(tokyo.lat to tokyo.lon, a.lat to a.lon)), b)
    }

    @Test
    fun 画面のまわりのまとまりだけを残し_経度を一周した先も見る() {
        val z = 10f
        val here = cluster(listOf(tokyo), z)
        val camera = MapTarget(tokyo.lat, tokyo.lon, z)
        assertEquals(1, MapClusters.visible(here, camera, 412.0, 800.0).size)
        val away = MapTarget(tokyo.lat, tokyo.lon + 30, z)
        assertEquals(0, MapClusters.visible(here, away, 412.0, 800.0).size)
        // 経度 180 度のそば：179.99 の写真は、-179.99 の中心からも見える
        val east = cluster(listOf(MapPhoto(5, 0.0, 179.99, 1)), z)
        assertEquals(1, MapClusters.visible(east, MapTarget(0.0, -179.99, z), 412.0, 800.0).size)
    }

    @Test
    fun 動いているあいだは_画面の_4_分の_1_動くか_拡大の段階が_0_5_変わったら選び直す() {
        val z = 10f
        val w = 412.0
        val h = 800.0
        val from = MapTarget(tokyo.lat, tokyo.lon, z)
        fun moved(dx: Double, dy: Double, dz: Float = 0f): Boolean {
            val x = MapClusters.worldX(tokyo.lon, z) + dx
            val y = MapClusters.worldY(tokyo.lat, z) + dy
            return MapClusters.movedFar(from, MapTarget(MapClusters.latOf(y, z), MapClusters.lonOf(x, z), z + dz), w, h)
        }
        assertFalse(moved(w / 4 - 1, h / 4 - 1))
        assertTrue(moved(w / 4 + 1, 0.0))
        assertTrue(moved(0.0, -(h / 4 + 1)))
        assertFalse(moved(0.0, 0.0, 0.4f))
        assertTrue(moved(0.0, 0.0, -0.5f))
    }

    @Test
    fun 選び直すまでに画面へ入るしるしは_もう置いてある() {
        // 選んだ位置から、選び直す手前まで（画面の 1/4 未満）動いても、画面に入るしるしは選んだ組の中にある
        val z = 12f
        val w = 412.0
        val h = 800.0
        val rnd = Random(3)
        val photos = (1L..400L).map { near(tokyo, rnd.nextDouble(-1500.0, 1500.0), rnd.nextDouble(-2500.0, 2500.0), z, it, it) }
        val clusters = cluster(photos, z)
        val view = MapTarget(tokyo.lat, tokyo.lon, z)
        val shown = MapClusters.visible(clusters, view, w, h).mapTo(HashSet()) { it.cover.id }
        for ((dx, dy) in listOf(w / 4 - 1 to 0.0, -(w / 4 - 1) to h / 4 - 1, 0.0 to -(h / 4 - 1))) {
            val x = MapClusters.worldX(tokyo.lon, z) + dx
            val y = MapClusters.worldY(tokyo.lat, z) + dy
            val live = MapTarget(MapClusters.latOf(y, z), MapClusters.lonOf(x, z), z)
            assertFalse(MapClusters.movedFar(view, live, w, h))
            val onScreen = MapClusters.visible(clusters, live, w, h, margin = 0.0, padDp = 26.0)
            assertTrue(onScreen.isNotEmpty())
            assertTrue(onScreen.all { it.cover.id in shown })
        }
    }

    @Test
    fun 写真がぜんぶ入る範囲に合わせ_一点なら寄りすぎない() {
        val b = PlaceBounds(34.0, 135.0, 36.0, 140.0)
        val t = MapClusters.fit(b, 412.0, 700.0, 48.0)
        // 合わせた段階で、範囲の幅か高さが余白を除いた画面にちょうど収まる
        val w = MapClusters.worldX(b.east, t.zoom) - MapClusters.worldX(b.west, t.zoom)
        val h = MapClusters.worldY(b.south, t.zoom) - MapClusters.worldY(b.north, t.zoom)
        assertTrue(w <= 412 - 96 + 0.01 && h <= 700 - 96 + 0.01)
        assertTrue(abs(w - (412 - 96)) < 0.5 || abs(h - (700 - 96)) < 0.5)
        assertEquals(137.5, t.lon, 1e-9)
        assertTrue(t.lat in 34.0..36.0)
        val point = MapClusters.fit(PlaceBounds(35.0, 139.0, 35.0, 139.0), 412.0, 700.0, 48.0)
        assertEquals(15f, point.zoom)
        assertEquals(35.0, point.lat, 1e-9)
        assertEquals(139.0, point.lon, 1e-9)
    }

    @Test
    fun しるしから開く写真は_しるしの写真だけ() {
        // 範囲の四角だけで開くと、隣のしるしの写真が混じる組み合わせ（K-13）
        val rnd = Random(3)
        var mixed = 0
        repeat(20) { n ->
            val photos = (1L..200L).map { MapPhoto(it + n * 1_000, 35.0 + rnd.nextDouble() * 0.3, 139.0 + rnd.nextDouble() * 0.3, rnd.nextLong(0, 1_000_000)) }
            val clusters = cluster(photos, 11f)
            clusters.forEach { c ->
                val range = PlaceRange.decode(MapClusters.rangeOf(c, clusters).encode())!!
                if (range.except.isNotEmpty()) mixed++
                val opened = photos.filter { range.bounds.contains(it.lat, it.lon) && it.id !in range.except }
                assertEquals(c.photos.map { it.id }.toSet(), opened.map { it.id }.toSet())
            }
        }
        assertTrue(mixed > 0)
    }
}
