package io.github.lighttable.ui.map

import io.github.lighttable.geo.PlaceBounds
import io.github.lighttable.geo.PlaceRange
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh

/** 地図に置く写真。id は索引の写真の id */
data class MapPhoto(val id: Long, val lat: Double, val lon: Double, val takenAt: Long?)

/** 同じ場所（MapClusters.SAME_PLACE_M 以内）に束ねた写真。cover はいちばん新しい写真（場所の位置）。写真は新しい順 */
data class PhotoPlace(val cover: MapPhoto, val photos: List<MapPhoto>)

/** 1 つのしるしにまとめた写真。cover はいちばん新しい写真（しるしのサムネイルと、しるしの位置） */
data class PhotoCluster(val cover: MapPhoto, val photos: List<MapPhoto>) {
    val count: Int get() = photos.size

    /** まとめた写真を囲む範囲（写真一覧・ビューアの並びに使う） */
    val bounds: PlaceBounds get() = PlaceBounds.around(photos.map { it.lat to it.lon })!!
}

/** 地図のカメラの位置（中心と拡大の段階） */
data class MapTarget(val lat: Double, val lon: Double, val zoom: Float)

/**
 * 地図の写真のまとめ方と、開いたときの範囲（SPEC 8.7）。Android に依存しない（単体テストできる）。
 *
 * 位置は Web メルカトルの「世界の座標」（dp）で比べる。Google マップは拡大の段階 0 で世界の幅が 256dp、1 段ごとに 2 倍。
 * 画面ではなく世界の座標で比べるので、地図を横に動かしただけでは、まとまりは変わらない（拡大・縮小で変わる）。
 * まとめる前に、ごく近い写真を「場所」に束ねる（places）。場所はどこまで拡大しても分かれない
 */
object MapClusters {

    /** 拡大の段階 0 の世界の幅（dp） */
    const val WORLD_DP = 256.0

    /** メルカトルで描ける緯度の限り */
    private const val MAX_LAT = 85.05112878

    /** 何もないときの範囲（世界全体が見える段階） */
    val WORLD = MapTarget(20.0, 0.0, 1f)

    private fun worldSize(zoom: Float): Double = WORLD_DP * 2.0.pow(zoom.toDouble())

    /** 経度 → 世界の x（dp） */
    fun worldX(lon: Double, zoom: Float): Double = (lon + 180.0) / 360.0 * worldSize(zoom)

    /** 緯度 → 世界の y（dp。北が 0） */
    fun worldY(lat: Double, zoom: Float): Double {
        val s = sin(lat.coerceIn(-MAX_LAT, MAX_LAT) * PI / 180.0)
        return (0.5 - ln((1 + s) / (1 - s)) / (4 * PI)) * worldSize(zoom)
    }

    /** 世界の x（dp）→ 経度（worldX の逆） */
    internal fun lonOf(x: Double, zoom: Float): Double = x / worldSize(zoom) * 360.0 - 180.0

    /** 世界の y（dp）→ 緯度（worldY の逆） */
    internal fun latOf(y: Double, zoom: Float): Double = atan(sinh(PI * (1 - 2 * y / worldSize(zoom)))) * 180.0 / PI

    /** 新しい順（撮影日時の分からない写真は最後。同じなら id の大きい順） */
    private val newestFirst = compareByDescending<MapPhoto, Long?>(nullsFirst(naturalOrder())) { it.takenAt }.thenByDescending { it.id }

    /** 同じ場所とみなす距離（m）。この中の写真は、どこまで拡大しても 1 つのしるしにする（スマホの GPS の誤差もこの程度） */
    const val SAME_PLACE_M = 30.0

    /** 地球の半径（m。平均） */
    private const val EARTH_RADIUS_M = 6_371_008.8

    /** places の升目の番号を正にずらす分（地球の直径を 30 m で割っても 2^20 に収まる） */
    private const val CELL_OFFSET = 1L shl 20

    /**
     * 写真を「場所」に束ねる。新しい写真から順に、まだ束ねていない写真のうち、その写真から radiusM 以内のものを同じ場所にする。
     * 場所の位置は、その中のいちばん新しい写真の位置。場所の写真は新しい順、場所の並びも新しい順。
     * 拡大の段階によらないので、写真が変わったときだけ作ればよい。
     * 距離は地球を球とみなし、3 次元の座標の直線の距離で比べる（30 m ほどなら弧の長さとの差は無視できる。極や経度 180 度のそばでもゆがまない）
     */
    fun places(photos: List<MapPhoto>, radiusM: Double = SAME_PLACE_M): List<PhotoPlace> {
        if (photos.isEmpty()) return emptyList()
        val sorted = photos.sortedWith(newestFirst)
        val n = sorted.size
        val xs = DoubleArray(n)
        val ys = DoubleArray(n)
        val zs = DoubleArray(n)
        for (i in 0 until n) {
            val lat = Math.toRadians(sorted[i].lat)
            val lon = Math.toRadians(sorted[i].lon)
            xs[i] = EARTH_RADIUS_M * cos(lat) * cos(lon)
            ys[i] = EARTH_RADIUS_M * cos(lat) * sin(lon)
            zs[i] = EARTH_RADIUS_M * sin(lat)
        }
        // 近くの写真をすぐ探せるよう、radiusM の大きさの升目に分けておく（升目の中は新しい順）
        fun cellOf(v: Double) = floor(v / radiusM).toLong()
        fun key(cx: Long, cy: Long, cz: Long) = ((cx + CELL_OFFSET) shl 42) or ((cy + CELL_OFFSET) shl 21) or (cz + CELL_OFFSET)
        val grid = HashMap<Long, MutableList<Int>>()
        for (i in 0 until n) grid.getOrPut(key(cellOf(xs[i]), cellOf(ys[i]), cellOf(zs[i]))) { ArrayList() } += i
        val r2 = radiusM * radiusM
        val taken = BooleanArray(n)
        val out = ArrayList<PhotoPlace>()
        for (i in 0 until n) {
            if (taken[i]) continue
            val members = ArrayList<Int>()
            val cx = cellOf(xs[i])
            val cy = cellOf(ys[i])
            val cz = cellOf(zs[i])
            for (gx in cx - 1..cx + 1) for (gy in cy - 1..cy + 1) for (gz in cz - 1..cz + 1) {
                grid[key(gx, gy, gz)]?.forEach { j ->
                    if (!taken[j]) {
                        val dx = xs[j] - xs[i]
                        val dy = ys[j] - ys[i]
                        val dz = zs[j] - zs[i]
                        if (dx * dx + dy * dy + dz * dz <= r2) members += j
                    }
                }
            }
            members.sort()
            members.forEach { taken[it] = true }
            out += PhotoPlace(sorted[i], members.map { sorted[it] })
        }
        return out
    }

    /**
     * 場所（places の結果）を、画面の上で 1 つのしるしにまとめる。
     * 新しい場所から順に、まだまとめていない場所のうち、その場所を中心に上下左右 spacingDp 以内に入るものを、その場所のまとまりにする。
     * まとめ残った場所は、それより前のどのまとまりの中心からも、縦か横に spacingDp より離れている。なので、しるしの中心どうしは
     * spacingDp 以上離れる（spacingDp をしるしの大きさ＋空きにすれば、しるしどうしは重ならない）。
     * まとまりの写真は新しい順。まとまりの並びも、表紙の新しい順
     */
    fun cluster(places: List<PhotoPlace>, zoom: Float, spacingDp: Double): List<PhotoCluster> {
        if (places.isEmpty()) return emptyList()
        val s = spacingDp
        val xs = DoubleArray(places.size) { worldX(places[it].cover.lon, zoom) }
        val ys = DoubleArray(places.size) { worldY(places[it].cover.lat, zoom) }
        // 近くの場所をすぐ探せるよう、spacingDp の大きさの升目に分けておく（升目の中は新しい順）
        fun cellOf(v: Double) = floor(v / s).toLong()
        fun key(cx: Long, cy: Long) = (cx shl 32) xor (cy and 0xFFFFFFFFL)
        val grid = HashMap<Long, MutableList<Int>>()
        for (i in places.indices) grid.getOrPut(key(cellOf(xs[i]), cellOf(ys[i]))) { ArrayList() } += i
        val taken = BooleanArray(places.size)
        val out = ArrayList<PhotoCluster>()
        for (i in places.indices) {
            if (taken[i]) continue
            val members = ArrayList<Int>()
            for (cx in cellOf(xs[i] - s)..cellOf(xs[i] + s)) {
                for (cy in cellOf(ys[i] - s)..cellOf(ys[i] + s)) {
                    grid[key(cx, cy)]?.forEach { j ->
                        if (!taken[j] && abs(xs[j] - xs[i]) <= s && abs(ys[j] - ys[i]) <= s) members += j
                    }
                }
            }
            members.sort()
            members.forEach { taken[it] = true }
            val photos = if (members.size == 1) places[i].photos else members.flatMap { places[it].photos }.sortedWith(newestFirst)
            out += PhotoCluster(places[i].cover, photos)
        }
        return out
    }

    /** 地図に置くしるしの範囲：画面のまわりに、画面の大きさのこの倍ずつ（地図を動かしているあいだ、しるしを画面に入る前から置いておく） */
    const val SHOWN_MARGIN = 1.0

    /** 地図を動かしているあいだ、置くしるしを選び直す：中心が縦か横に、画面の大きさのこの割合だけ動いたら */
    const val RESELECT_STEP = 0.25

    /** 地図を動かしているあいだ、置くしるしを選び直す：拡大の段階がこれだけ変わったら（ピンチの途中） */
    const val RESELECT_ZOOM = 0.5f

    /**
     * 前に置くしるしを選んだときのカメラ（from）から今のカメラ（to）まで、選び直すほど動いたか。
     * 位置は今の拡大の段階の世界の座標で比べる。経度は 1 周の近いほうで
     */
    fun movedFar(from: MapTarget, to: MapTarget, widthDp: Double, heightDp: Double): Boolean {
        if (abs(to.zoom - from.zoom) >= RESELECT_ZOOM) return true
        val size = worldSize(to.zoom)
        val dx = abs(worldX(to.lon, to.zoom) - worldX(from.lon, to.zoom)).let { min(it, size - it) }
        val dy = abs(worldY(to.lat, to.zoom) - worldY(from.lat, to.zoom))
        return dx >= widthDp * RESELECT_STEP || dy >= heightDp * RESELECT_STEP
    }

    /**
     * 画面とそのまわり（画面の大きさの margin 倍ずつと、padDp）にあるまとまりだけ。表紙の新しい順のまま。
     * 経度は世界を 1 周すると同じ所に戻るので、1 周ずらした位置も見る
     */
    fun visible(
        clusters: List<PhotoCluster>,
        camera: MapTarget,
        widthDp: Double,
        heightDp: Double,
        margin: Double = SHOWN_MARGIN,
        padDp: Double = 0.0,
    ): List<PhotoCluster> {
        val zoom = camera.zoom
        val size = worldSize(zoom)
        val cx = worldX(camera.lon, zoom)
        val cy = worldY(camera.lat, zoom)
        val hw = widthDp * (0.5 + margin) + padDp
        val hh = heightDp * (0.5 + margin) + padDp
        return clusters.filter { c ->
            val x = worldX(c.cover.lon, zoom)
            val y = worldY(c.cover.lat, zoom)
            abs(y - cy) <= hh && (abs(x - cx) <= hw || abs(x - size - cx) <= hw || abs(x + size - cx) <= hw)
        }
    }

    /**
     * 範囲がぜんぶ入るカメラの位置。まわりに paddingDp を空ける。
     * 1 か所だけ（範囲が点）のときや、とても狭いときは maxZoom まで寄る。世界より広くは引かない
     */
    fun fit(bounds: PlaceBounds, widthDp: Double, heightDp: Double, paddingDp: Double, maxZoom: Float = 15f): MapTarget {
        val x1 = worldX(bounds.west, 0f)
        val x2 = worldX(bounds.east, 0f)
        val y1 = worldY(bounds.north, 0f)
        val y2 = worldY(bounds.south, 0f)
        val w = (widthDp - 2 * paddingDp).coerceAtLeast(1.0)
        val h = (heightDp - 2 * paddingDp).coerceAtLeast(1.0)
        val spanX = x2 - x1
        val spanY = y2 - y1
        val scale = min(if (spanX > 0) w / spanX else Double.POSITIVE_INFINITY, if (spanY > 0) h / spanY else Double.POSITIVE_INFINITY)
        val zoom = if (scale.isInfinite()) maxZoom else log2(scale).toFloat().coerceIn(0f, maxZoom)
        return MapTarget(latOf((y1 + y2) / 2, 0f), lonOf((x1 + x2) / 2, 0f), zoom)
    }

    /** しるし c を押したときに開く場所。all は同じ組み分けのしるしぜんぶ。範囲の中にある、ほかのしるしの写真は除く（K-13） */
    fun rangeOf(c: PhotoCluster, all: List<PhotoCluster>): PlaceRange {
        val b = c.bounds
        val own = c.photos.mapTo(HashSet()) { it.id }
        val except = all.asSequence().flatMap { it.photos }
            .filter { it.lat in b.south..b.north && it.lon in b.west..b.east && it.id !in own }
            .mapTo(HashSet()) { it.id }
        return PlaceRange(b, except)
    }
}
