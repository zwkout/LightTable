package io.github.lighttable.geo

/**
 * 地図のしるしにまとめた写真の範囲（南西と北東の角。度）。写真一覧とビューアの「場所」の並びに使う（SPEC 8.7）。
 * しるしは画面の上で近い写真をまとめたものなので、経度 180 度をまたがない（west ≤ east）。
 * 行き先（ルート）には [PlaceRange] に入れて、"s,w,n,e" の文字列で渡す。Double の文字列は読み戻すと同じ値になるので、境目の写真も外れない
 */
data class PlaceBounds(val south: Double, val west: Double, val north: Double, val east: Double) {

    val centerLat: Double get() = (south + north) / 2
    val centerLon: Double get() = (west + east) / 2

    /** 行き先に入れる文字列 */
    fun encode(): String = "$south,$west,$north,$east"

    companion object {
        /** どの写真も入らない範囲（行き先の文字列が読めなかったとき） */
        val NOWHERE = PlaceBounds(0.0, 0.0, -1.0, -1.0)

        /** encode の文字列から。読めない・南北が逆などは null */
        fun decode(id: String): PlaceBounds? {
            val v = id.split(',').map { it.trim().toDoubleOrNull() ?: return null }
            if (v.size != 4) return null
            val b = PlaceBounds(v[0], v[1], v[2], v[3])
            return b.takeIf { it.south <= it.north && it.west <= it.east }
        }

        /** 点の集まりを囲む範囲。空なら null */
        fun around(points: Iterable<Pair<Double, Double>>): PlaceBounds? {
            var s = Double.POSITIVE_INFINITY
            var w = Double.POSITIVE_INFINITY
            var n = Double.NEGATIVE_INFINITY
            var e = Double.NEGATIVE_INFINITY
            var any = false
            for ((lat, lon) in points) {
                any = true
                s = minOf(s, lat)
                n = maxOf(n, lat)
                w = minOf(w, lon)
                e = maxOf(e, lon)
            }
            return if (any) PlaceBounds(s, w, n, e) else null
        }
    }
}

/**
 * 地図のしるしから開く場所：しるしの写真の範囲と、範囲の中にあるがほかのしるしに入っている写真の id（[except]）。
 * しるしの写真だけを並べて、しるしの枚数とそろえる（K-13）。しるしの写真の id をぜんぶ持つと行き先の文字列が長くなるので、
 * たいてい空の「除く写真」だけを持つ
 */
data class PlaceRange(val bounds: PlaceBounds, val except: Set<Long> = emptySet()) {

    /** 行き先に入れる文字列（"s,w,n,e"。除く写真があれば ";id,id" を続ける） */
    fun encode(): String = bounds.encode() + if (except.isEmpty()) "" else except.sorted().joinToString(",", prefix = ";")

    companion object {
        val NOWHERE = PlaceRange(PlaceBounds.NOWHERE)

        fun decode(id: String): PlaceRange? {
            val bounds = PlaceBounds.decode(id.substringBefore(';')) ?: return null
            val except = id.substringAfter(';', "").split(',').filter { it.isNotEmpty() }.map { it.toLongOrNull() ?: return null }
            return PlaceRange(bounds, except.toSet())
        }
    }
}
