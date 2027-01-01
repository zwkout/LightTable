package io.github.lighttable.geo

/** 位置ログの 1 点（SPEC 8.1）。時刻は UTC のミリ秒 */
data class LocationPoint(
    val time: Long,
    val lat: Double,
    val lon: Double,
    /** 精度（m）。分からなければ null */
    val accuracyM: Int? = null,
    val source: Source,
) {
    enum class Source {
        /** タイムラインの移動の道筋（timelinePath） */
        Path,

        /** タイムラインの移動の始点・終点（activity） */
        Activity,

        /** タイムラインの生の記録（rawSignals） */
        Raw,
    }
}

/** 滞在（タイムラインの visit）。この間の写真は、この場所にいたものとする */
data class Visit(val start: Long, val end: Long, val lat: Double, val lon: Double)

/** 読み込んだ位置ログ。points は時刻の順 */
data class LocationLog(val points: List<LocationPoint>, val visits: List<Visit>) {
    val isEmpty: Boolean get() = points.isEmpty() && visits.isEmpty()
}
