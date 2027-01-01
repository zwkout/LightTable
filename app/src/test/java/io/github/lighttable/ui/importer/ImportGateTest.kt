package io.github.lighttable.ui.importer

import android.app.Application
import android.net.Uri
import io.github.lighttable.importer.ImportCatalog
import io.github.lighttable.importer.ImportDest
import io.github.lighttable.importer.SourceState
import io.github.lighttable.importer.sd.ImportSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 「インポート」を押せるか（計画と空き容量のほかの条件。棚卸し F-1・F-2・F-6・F-8・F-20） */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class ImportGateTest {

    private val source = ImportSource("1411-C46D", "SD", Uri.parse("content://sd/tree"))

    private val ready = SourceState.Ready(source, emptyList(), emptyMap(), 0)

    private fun catalog(dest: Long?, from: ImportSource = source, revision: Long = 0) = ImportCatalog(
        source = from, shots = emptyList(), takenAt = emptyMap(), durations = emptyMap(),
        cameraKey = null, existingNames = emptyMap(), metaDone = true, dest = ImportDest.One(dest), revision = revision,
    )

    @Test
    fun 位置ログを読んでいるあいだは押せない() {
        assertFalse(canStart(ready, catalog(1), dest = ImportDest.One(1), geo = GeoState.Loading))
    }

    @Test
    fun 位置ログがない_読み終えたなら押せる() {
        assertTrue(canStart(ready, catalog(1), dest = ImportDest.One(1), geo = GeoState.Off))
    }

    @Test
    fun 前の取り込み先で作った一覧のあいだは押せない() {
        assertFalse(canStart(ready, catalog(1), dest = ImportDest.One(2), geo = GeoState.Off))
    }

    @Test
    fun 一覧がない_取り込み先がないときは押せない() {
        assertFalse(canStart(ready, null, dest = ImportDest.One(1), geo = GeoState.Off))
        assertFalse(canStart(ready, catalog(null), dest = ImportDest.One(null), geo = GeoState.Off))
    }

    @Test
    fun カードが読めなくなったら押せない() {
        assertFalse(canStart(SourceState.None, catalog(1), dest = ImportDest.One(1), geo = GeoState.Off))
        assertFalse(canStart(SourceState.Failed(source), catalog(1), dest = ImportDest.One(1), geo = GeoState.Off))
    }

    @Test
    fun 別のカードを挿した直後の_前のカードの一覧では押せない() {
        val other = ImportSource("AAAA-BBBB", "SD", Uri.parse("content://sd/other"))
        assertFalse(canStart(ready, catalog(1, from = other), dest = ImportDest.One(1), geo = GeoState.Off))
    }

    @Test
    fun 機種ごとに分けるときは_選んだ写真の機種の取り込み先が全部決まっていれば押せる() {
        val dest = ImportDest.PerCamera(mapOf("M" to 1L))
        val cat = catalog(null).copy(dest = dest)
        assertTrue(canStart(ready, cat, dest, GeoState.Off, cameras = setOf("M")))
        assertFalse(canStart(ready, cat, dest, GeoState.Off, cameras = setOf("M", "Z")))
        assertFalse("機種の分からない写真", canStart(ready, cat, dest, GeoState.Off, cameras = setOf("M", null)))
        // 取り込み先を変えた直後（一覧を作り直す前）
        assertFalse(canStart(ready, cat, ImportDest.PerCamera(mapOf("M" to 2L)), GeoState.Off, cameras = setOf("M")))
    }

    @Test
    fun 選んだ写真の撮影情報を読むまでは押せない() {
        assertFalse(canStart(ready, catalog(1), dest = ImportDest.One(1), geo = GeoState.Off, unread = true))
    }

    @Test
    fun 全部の機種と_1_つの機種を切り替えても_その機種の取り込み先が同じなら押せるまま() {
        // 切り替えるたびに「インポート」が一瞬押せなくなり、色が変わって見えた（2027-01-01 に利用者の指摘で直した）
        val all = ImportDest.PerCamera(mapOf("M" to 1L, "Z" to 2L))
        assertTrue(canStart(ready, catalog(null).copy(dest = all), ImportDest.One(1), GeoState.Off, cameras = setOf("M")))
        assertTrue(canStart(ready, catalog(1), all, GeoState.Off, cameras = setOf("M")))
        assertFalse("別のアルバムで判定した一覧", canStart(ready, catalog(1), all, GeoState.Off, cameras = setOf("M", "Z")))
    }

    @Test
    fun 始めているあいだは押せない() {
        assertFalse(canStart(ready, catalog(1), dest = ImportDest.One(1), geo = GeoState.Off, starting = true))
    }

    @Test
    fun カードの中身が変わって読み直したあと_作り直すまでは押せない() {
        val reread = SourceState.Ready(source, emptyList(), emptyMap(), 0, revision = 2)
        assertFalse(canStart(reread, catalog(1, revision = 1), dest = ImportDest.One(1), geo = GeoState.Off))
        assertTrue(canStart(reread, catalog(1, revision = 2), dest = ImportDest.One(1), geo = GeoState.Off))
    }
}
