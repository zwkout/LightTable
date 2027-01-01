package io.github.lighttable.geo

import android.util.JsonReader
import android.util.JsonToken
import java.io.Reader
import java.time.OffsetDateTime

/**
 * Google マップのタイムラインの書き出し（Android の「タイムライン データをエクスポート」）を読む（docs/location-log.md）。
 * 全期間がまとめて入っていて大きい（数十 MB）ので、流しながら読み、[from]〜[to] の点だけを残す。
 * 形式は予告なく変わるので、知らない項目は読み飛ばし、読めない点は捨てる。
 */
object TimelineReader {

    sealed interface Result {
        data class Ok(val log: LocationLog) : Result

        /** iPhone の書き出し（ルートが配列）など、まだ読めない形 */
        data class Unsupported(val reason: String) : Result
    }

    /** @param from/to UTC のミリ秒。この範囲に掛かる点と滞在だけを残す */
    fun read(input: Reader, from: Long = Long.MIN_VALUE, to: Long = Long.MAX_VALUE): Result {
        val points = ArrayList<LocationPoint>()
        val visits = ArrayList<Visit>()
        fun keep(t: Long) = t in from..to
        JsonReader(input).use { r ->
            if (r.peek() != JsonToken.BEGIN_OBJECT) return Result.Unsupported("ルートが ${r.peek()}（iPhone の書き出しは未対応）")
            r.beginObject()
            var known = false
            while (r.hasNext()) {
                when (r.nextName()) {
                    "semanticSegments" -> {
                        known = true
                        r.array { readSegment(r, { if (keep(it.time)) points += it }, { if (it.end >= from && it.start <= to) visits += it }) }
                    }
                    "rawSignals" -> {
                        known = true
                        r.array { readRawSignal(r)?.let { if (keep(it.time)) points += it } }
                    }
                    else -> r.skipValue()
                }
            }
            r.endObject()
            if (!known) return Result.Unsupported("semanticSegments も rawSignals もない")
        }
        points.sortBy { it.time }
        visits.sortBy { it.start }
        return Result.Ok(LocationLog(points, visits))
    }

    private fun readSegment(r: JsonReader, point: (LocationPoint) -> Unit, visit: (Visit) -> Unit) {
        var start: Long? = null
        var end: Long? = null
        var place: LatLng? = null
        var activityStart: LatLng? = null
        var activityEnd: LatLng? = null
        r.obj { name ->
            when (name) {
                "startTime" -> start = time(r.nextString())
                "endTime" -> end = time(r.nextString())
                "timelinePath" -> r.array {
                    var p: LatLng? = null
                    var t: Long? = null
                    r.obj { n ->
                        when (n) {
                            "point" -> p = latLng(r.nextString())
                            "time" -> t = time(r.nextString())
                            else -> r.skipValue()
                        }
                    }
                    val pp = p
                    val tt = t
                    if (pp != null && tt != null) point(LocationPoint(tt, pp.lat, pp.lon, source = LocationPoint.Source.Path))
                }
                "visit" -> r.obj { n ->
                    if (n == "topCandidate") r.obj { m ->
                        if (m == "placeLocation") place = readLatLngObject(r) else r.skipValue()
                    } else r.skipValue()
                }
                "activity" -> r.obj { n ->
                    when (n) {
                        "start" -> activityStart = readLatLngObject(r)
                        "end" -> activityEnd = readLatLngObject(r)
                        else -> r.skipValue()
                    }
                }
                else -> r.skipValue()
            }
        }
        val s = start ?: return
        val e = end ?: return
        place?.let { visit(Visit(s, e, it.lat, it.lon)) }
        activityStart?.let { point(LocationPoint(s, it.lat, it.lon, source = LocationPoint.Source.Activity)) }
        activityEnd?.let { point(LocationPoint(e, it.lat, it.lon, source = LocationPoint.Source.Activity)) }
    }

    private fun readRawSignal(r: JsonReader): LocationPoint? {
        var result: LocationPoint? = null
        r.obj { name ->
            if (name != "position") return@obj r.skipValue()
            var p: LatLng? = null
            var t: Long? = null
            var accuracy: Int? = null
            r.obj { n ->
                when (n) {
                    "LatLng", "latLng" -> p = latLng(r.nextString())
                    "timestamp" -> t = time(r.nextString())
                    "accuracyMeters" -> accuracy = r.nextDouble().toInt()
                    else -> r.skipValue()
                }
            }
            val pp = p
            val tt = t
            if (pp != null && tt != null) result = LocationPoint(tt, pp.lat, pp.lon, accuracy, LocationPoint.Source.Raw)
        }
        return result
    }

    /** { "latLng": "35.1°, 139.2°" }。項目名の大文字・小文字の違いも受ける */
    private fun readLatLngObject(r: JsonReader): LatLng? {
        if (r.peek() == JsonToken.STRING) return latLng(r.nextString())
        var result: LatLng? = null
        r.obj { n -> if (n.equals("latLng", ignoreCase = true)) result = latLng(r.nextString()) else r.skipValue() }
        return result
    }

    internal data class LatLng(val lat: Double, val lon: Double)

    private val LAT_LNG = Regex("""(-?\d+(?:\.\d+)?)\s*°?\s*,\s*(-?\d+(?:\.\d+)?)""")

    /** "35.6812°, 139.7671°"（Android）や "geo:35.6812,139.7671"（iPhone）。範囲の外や読めないものは null */
    internal fun latLng(s: String): LatLng? {
        val m = LAT_LNG.find(s) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lon = m.groupValues[2].toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return LatLng(lat, lon)
    }

    /** ISO 8601（時差付き）→ UTC のミリ秒 */
    internal fun time(s: String): Long? = runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()

    private inline fun JsonReader.array(each: () -> Unit) {
        if (peek() != JsonToken.BEGIN_ARRAY) return skipValue()
        beginArray()
        while (hasNext()) each()
        endArray()
    }

    private inline fun JsonReader.obj(each: (String) -> Unit) {
        if (peek() != JsonToken.BEGIN_OBJECT) return skipValue()
        beginObject()
        while (hasNext()) each(nextName())
        endObject()
    }
}
