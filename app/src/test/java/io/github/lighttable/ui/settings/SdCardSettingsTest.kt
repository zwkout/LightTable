package io.github.lighttable.ui.settings

import io.github.lighttable.data.db.VolumeCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 設定の「SD カードの通知」に並べるカードと、その名前 */
class SdCardSettingsTest {

    @Test
    fun 名前は最後に取り込んだ機種_ほかの機種は数だけ() {
        // observeVolumeCameras は新しく取り込んだ順に返す
        val cameras = listOf(
            VolumeCamera("A", "CAMERA Z", 300),
            VolumeCamera("B", "CAMERA X", 250),
            VolumeCamera("A", "CAMERA Y", 200),
            VolumeCamera("A", "CAMERA X", 100),
        )
        val cards = sdCardSettings(setOf("A", "B"), emptySet(), cameras, emptyMap()) { null }.associateBy { it.uuid }
        assertEquals("CAMERA Z" to 2, cards.getValue("A").run { camera to moreCameras })
        assertEquals("CAMERA X" to 0, cards.getValue("B").run { camera to moreCameras })
    }

    @Test
    fun 取り込んでいなければ端末が付けた名前_それもなければUUID() {
        val cards = sdCardSettings(setOf("A", "B"), emptySet(), emptyList(), emptyMap()) { if (it == "A") "SD カード" else null }
        assertEquals(listOf("B", "SD カード"), cards.map { it.label })
        assertNull(cards.first().camera)
    }

    @Test
    fun 付けた名前で並べ_自動の名前も残す() {
        val cameras = listOf(VolumeCamera("A", "CAMERA X", 100), VolumeCamera("B", "CAMERA Y", 100))
        val cards = sdCardSettings(setOf("A", "B"), emptySet(), cameras, mapOf("A" to "旅行用")) { null }
        assertEquals(listOf(null, "旅行用"), cards.map { it.customName })
        assertEquals("CAMERA X", cards.last().camera)
    }

    @Test
    fun 通知だけ残ったカードも並べ_名前の順() {
        val cameras = listOf(VolumeCamera("A", "b camera", 100), VolumeCamera("B", "A CAMERA", 100))
        val cards = sdCardSettings(setOf("A"), setOf("B"), cameras, emptyMap()) { null }
        assertEquals(listOf("A CAMERA", "b camera"), cards.map { it.camera })
        assertEquals(listOf(true, false), cards.map { it.notify })
    }
}
