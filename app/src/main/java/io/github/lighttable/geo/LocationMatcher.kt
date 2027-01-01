package io.github.lighttable.geo

/**
 * 撮影時刻（UTC のミリ秒）から位置を決める（SPEC 8.2）。
 * 1. 滞在の間なら、その場所（重なる滞在があれば、短いほう＝細かい場所）。
 * 2. 前後の点がどちらも [maxGapMs] 以内なら、時刻で線形補間する。
 * 3. 片方だけが [maxGapMs] 以内なら、その点。
 * 4. どれでもなければ付けない。
 * 精度が [maxAccuracyM] より粗い点（携帯の基地局による位置など）は使わない。
 */
class LocationMatcher(
    log: LocationLog,
    private val maxGapMs: Long = 10 * 60_000L,
    maxAccuracyM: Int = 200,
) {
    enum class Method { Visit, Interpolated, Nearest }

    data class Match(val lat: Double, val lon: Double, val method: Method, /** いちばん近い点までの時間 */ val gapMs: Long)

    private val points = log.points.filter { (it.accuracyM ?: 0) <= maxAccuracyM }.sortedBy { it.time }
    private val times = LongArray(points.size) { points[it].time }
    private val visits = log.visits.sortedBy { it.start }

    fun locate(time: Long): Match? {
        visits.filter { time in it.start..it.end }.minByOrNull { it.end - it.start }?.let {
            return Match(it.lat, it.lon, Method.Visit, 0)
        }
        if (points.isEmpty()) return null
        val i = times.binarySearch(time).let { if (it >= 0) return points[it].let { p -> Match(p.lat, p.lon, Method.Nearest, 0) } else -it - 1 }
        val prev = points.getOrNull(i - 1)?.takeIf { time - it.time <= maxGapMs }
        val next = points.getOrNull(i)?.takeIf { it.time - time <= maxGapMs }
        return when {
            prev != null && next != null -> {
                val f = (time - prev.time).toDouble() / (next.time - prev.time)
                Match(prev.lat + (next.lat - prev.lat) * f, interpolateLon(prev.lon, next.lon, f), Method.Interpolated, minOf(time - prev.time, next.time - time))
            }
            prev != null -> Match(prev.lat, prev.lon, Method.Nearest, time - prev.time)
            next != null -> Match(next.lat, next.lon, Method.Nearest, next.time - time)
            else -> null
        }
    }

    private companion object {
        /**
         * 経度 a から b へ、割合 f のところ。差が 180 度を超えるときは、経度 180 度（日付変更線）の側を回る（E-11）。
         * 結果は -180〜180 に収める
         */
        fun interpolateLon(a: Double, b: Double, f: Double): Double {
            var d = b - a
            if (d > 180) d -= 360 else if (d < -180) d += 360
            val v = a + d * f
            return when {
                v > 180 -> v - 360
                v < -180 -> v + 360
                else -> v
            }
        }
    }
}
