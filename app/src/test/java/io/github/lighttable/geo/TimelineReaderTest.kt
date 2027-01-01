package io.github.lighttable.geo

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.StringReader
import java.time.OffsetDateTime

/** タイムラインの書き出しの読み込み。見本は本物の形をまねて、座標と時刻を作り替えたもの */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class TimelineReaderTest {

    private val sample = """
        {
          "semanticSegments": [
            {
              "startTime": "2026-10-10T10:00:00.000+09:00",
              "endTime": "2026-10-10T11:00:00.000+09:00",
              "startTimeTimezoneUtcOffsetMinutes": 540,
              "visit": {
                "hierarchyLevel": 0,
                "probability": 0.9,
                "topCandidate": { "placeId": "x", "semanticType": "UNKNOWN", "probability": 0.8, "placeLocation": { "latLng": "35.0000000°, 135.0000000°" } }
              }
            },
            {
              "startTime": "2026-10-10T11:00:00.000+09:00",
              "endTime": "2026-10-10T11:30:00.000+09:00",
              "activity": {
                "start": { "latLng": "35.0000000°, 135.0000000°" },
                "end": { "latLng": "35.1000000°, 135.1000000°" },
                "distanceMeters": 1400.0,
                "topCandidate": { "type": "WALKING", "probability": 0.9 },
                "parking": { "location": { "latLng": "1°, 2°" }, "startTime": "2026-10-10T11:30:00.000+09:00" }
              }
            },
            {
              "startTime": "2026-10-10T11:00:00.000+09:00",
              "endTime": "2026-10-10T13:00:00.000+09:00",
              "timelinePath": [
                { "point": "35.0500000°, 135.0500000°", "time": "2026-10-10T11:10:00.000+09:00" },
                { "point": "壊れた点", "time": "2026-10-10T11:20:00.000+09:00" },
                { "point": "-33.8688000°, 151.2093000°", "time": "2026-10-11T08:00:00.000+10:00" }
              ]
            },
            { "startTime": "2026-10-12T10:00:00.000+09:00", "endTime": "2026-10-12T11:00:00.000+09:00", "timelineMemory": { "trip": {} } }
          ],
          "rawSignals": [
            { "position": { "LatLng": "35.2000000°, 135.2000000°", "accuracyMeters": 13, "altitudeMeters": 40.5, "source": "WIFI", "timestamp": "2026-10-10T12:00:00.000+09:00", "speedMetersPerSecond": 0.0 } },
            { "activityRecord": { "probableActivities": [{ "type": "STILL", "confidence": 1.0 }], "timestamp": "2026-10-10T12:00:00.000+09:00" } },
            { "wifiScan": { "deliveryTime": "2026-10-10T12:00:00.000+09:00", "devicesRecords": [{ "mac": 1, "rawRssi": -50 }] } }
          ],
          "userLocationProfile": { "frequentPlaces": [{ "placeId": "x", "placeLocation": "35°, 135°", "label": "HOME" }] }
        }
    """.trimIndent()

    private fun ms(s: String) = OffsetDateTime.parse(s).toInstant().toEpochMilli()

    private fun read(json: String, from: Long = Long.MIN_VALUE, to: Long = Long.MAX_VALUE) =
        (TimelineReader.read(StringReader(json), from, to) as TimelineReader.Result.Ok).log

    @Test
    fun 滞在と移動と道筋と生の記録を読む() {
        val log = read(sample)
        assertEquals(listOf(Visit(ms("2026-10-10T10:00:00+09:00"), ms("2026-10-10T11:00:00+09:00"), 35.0, 135.0)), log.visits)
        val bySource = log.points.groupingBy { it.source }.eachCount()
        assertEquals(2, bySource[LocationPoint.Source.Activity])
        assertEquals(2, bySource[LocationPoint.Source.Path])
        assertEquals(1, bySource[LocationPoint.Source.Raw])
        val raw = log.points.single { it.source == LocationPoint.Source.Raw }
        assertEquals(13, raw.accuracyM)
        assertEquals(35.2, raw.lat, 1e-9)
    }

    @Test
    fun 点は時刻の順に並ぶ() {
        val times = read(sample).points.map { it.time }
        assertEquals(times.sorted(), times)
    }

    @Test
    fun 時差の違う時刻もUTCにそろえる() {
        val south = read(sample).points.single { it.lat < 0 }
        assertEquals(ms("2026-10-10T22:00:00Z"), south.time)
        assertEquals(151.2093, south.lon, 1e-9)
    }

    @Test
    fun 範囲の外の点と滞在は残さない() {
        val log = read(sample, from = ms("2026-10-10T11:05:00+09:00"), to = ms("2026-10-10T12:30:00+09:00"))
        assertTrue(log.visits.isEmpty())
        assertEquals(setOf(ms("2026-10-10T11:10:00+09:00"), ms("2026-10-10T11:30:00+09:00"), ms("2026-10-10T12:00:00+09:00")), log.points.map { it.time }.toSet())
    }

    @Test
    fun 範囲に掛かる滞在は残す() {
        val log = read(sample, from = ms("2026-10-10T10:30:00+09:00"), to = ms("2026-10-10T10:40:00+09:00"))
        assertEquals(1, log.visits.size)
    }

    @Test
    fun 配列のルートは未対応() {
        assertTrue(TimelineReader.read(StringReader("""[{"startTime":"x"}]""")) is TimelineReader.Result.Unsupported)
        assertTrue(TimelineReader.read(StringReader("""{"locations":[]}""")) is TimelineReader.Result.Unsupported)
    }

    @Test
    fun 座標の書き方の違いを受ける() {
        assertEquals(TimelineReader.LatLng(35.6812, 139.7671), TimelineReader.latLng("35.6812°, 139.7671°"))
        assertEquals(TimelineReader.LatLng(35.6812, 139.7671), TimelineReader.latLng("geo:35.6812,139.7671"))
        assertEquals(TimelineReader.LatLng(-33.5, -70.25), TimelineReader.latLng("-33.5°, -70.25°"))
        assertNull(TimelineReader.latLng("95°, 10°"))
        assertNull(TimelineReader.latLng("なし"))
    }
}
