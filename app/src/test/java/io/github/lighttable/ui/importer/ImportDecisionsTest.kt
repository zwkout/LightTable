package io.github.lighttable.ui.importer

import android.app.Application
import android.net.Uri
import io.github.lighttable.data.db.AlbumSummary
import io.github.lighttable.data.repo.RawJpgMode
import io.github.lighttable.importer.ConflictPolicy
import io.github.lighttable.importer.ImportCatalog
import io.github.lighttable.importer.ImportDest
import io.github.lighttable.importer.ImportJudge.FileStatus
import io.github.lighttable.importer.ImportJudge.Shot
import io.github.lighttable.importer.ImportJudge.ShotStatus
import io.github.lighttable.importer.ImportPlanner
import io.github.lighttable.importer.sd.ImportSource
import io.github.lighttable.importer.sd.SdFile
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** ViewModel の外へ出した判定（棚卸し F-17 の残り：機種ごとの取り込み先、選んだ写真の数え方、始めたときの SD に残るもの） */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class ImportDecisionsTest {

    private fun file(name: String) = SdFile(Uri.parse("content://sd/$name"), name, "100TEST/$name", null, 100, 1)

    private fun shot(status: ShotStatus, vararg names: String): Shot<SdFile> {
        val files = names.map(::file)
        val fs = files.associateWith { f ->
            when {
                f.name.endsWith(".CR3") -> FileStatus.Unsupported
                status == ShotStatus.Imported -> FileStatus.Imported
                else -> FileStatus.New
            }
        }
        return Shot(files, files.first { !it.name.endsWith(".CR3") }, status, fs)
    }

    private fun catalog(vararg shots: Shot<SdFile>) = ImportCatalog(
        source = ImportSource("1411-C46D", "SD", Uri.parse("content://sd/tree")), shots = shots.toList(),
        takenAt = emptyMap(), durations = emptyMap(), cameraKey = null, existingNames = emptyMap(), metaDone = true,
    )

    // 機種ごとの取り込み先（SPEC 4.2）

    private val remembered = mapOf("M" to 7L)

    @Test
    fun 機種が分かったら_前回の取り込み先を入れる() = runTest {
        assertEquals(DestChange(7), autoDestination("M", cameras = 1, destChosen = false, current = null) { remembered[it] })
    }

    @Test
    fun 手で選んだあとと_機種が分からないときは_触らない() = runTest {
        assertNull(autoDestination("M", cameras = 1, destChosen = true, current = 3) { remembered[it] })
        assertNull(autoDestination(null, cameras = 0, destChosen = false, current = 3) { remembered[it] })
    }

    @Test
    fun 機種が_1_つで覚えていなければ_そのまま() = runTest {
        assertNull(autoDestination("Z", cameras = 1, destChosen = false, current = 3) { remembered[it] })
    }

    @Test
    fun 機種を切り替えて覚えていなければ_欄を空にする() = runTest {
        assertEquals(DestChange(null), autoDestination("Z", cameras = 2, destChosen = false, current = 7) { remembered[it] })
    }

    @Test
    fun 同じ取り込み先なら入れ直さない() = runTest {
        assertNull(autoDestination("M", cameras = 1, destChosen = false, current = 7) { remembered[it] })
    }

    @Test
    fun 全部の機種を並べているときは_欄を空にする_手で選んだあとは触らない() = runTest {
        assertEquals(DestChange(null), autoDestination(null, cameras = 2, destChosen = false, current = 7) { remembered[it] })
        assertNull(autoDestination(null, cameras = 2, destChosen = false, current = null) { remembered[it] })
        assertNull(autoDestination(null, cameras = 2, destChosen = true, current = 7) { remembered[it] })
    }

    // 取り込み先のシートに出すアルバム（F-3。2026-12-03 に利用者が決めた）

    @Test
    fun 取り込み先のシートには_DCIM_と_Pictures_の中のアルバムだけを出す() {
        fun album(id: Long, path: String) = AlbumSummary(id, path, null, 0, 0, null)
        val albums = listOf(album(1, "DCIM/M262/"), album(2, "Download/LtC6/"), album(3, "Pictures/Film/"))
        assertEquals(listOf(1L, 3L), importDestinations(albums).map { it.id })
    }

    // カードを替えたとき（2026-12-03 に利用者が決めた）

    private val chosen = ImportChoices(
        selected = setOf(Uri.parse("content://sd/A.JPG")), destAlbumId = 7, destChosen = true, tagIds = setOf(3), camera = "M", source = "1411-C46D",
    )
    private val initial = ImportChoices()

    @Test
    fun 同じカードの挿し直しなら_選んだものを残す() {
        assertEquals(chosen, choicesForSource(chosen, "1411-C46D", initial))
    }

    @Test
    fun 別のカードなら_初めに戻す() {
        assertEquals(initial.copy(source = "AAAA-BBBB"), choicesForSource(chosen, "AAAA-BBBB", initial))
    }

    @Test
    fun まだどのカードのものでもなければ_そのカードのものにする() {
        val c = chosen.copy(source = null)
        assertEquals(c.copy(source = "1411-C46D"), choicesForSource(c, "1411-C46D", initial))
    }

    // 機種が 2 つ以上あるカード：初めは全部の写真を並べ、チップで絞る（2026-12-31 に利用者が決めた）

    @Test
    fun 機種を選んでいなければ絞らず_選んだ機種がカードにあれば絞る() {
        assertNull(resolvedCamera(null, listOf("A", "B")))
        assertEquals("B", resolvedCamera("B", listOf("A", "B")))
        assertNull("まだ見つかっていない・写真を消した", resolvedCamera("C", listOf("A", "B")))
    }

    @Test
    fun 絞っていなければ全部の写真を並べ_絞ればその機種と_機種の分からない写真だけ() {
        val a = shot(ShotStatus.New, "A.JPG")
        val b = shot(ShotStatus.New, "B.JPG")
        val v = shot(ShotStatus.New, "V.MOV")
        val cat = catalog(a, b, v).copy(cameras = listOf("M", "Z"), cameraKey = "M", shotCameras = mapOf(a.primary to "M", b.primary to "Z"))
        val all = cat.forCamera(null)
        assertEquals(listOf(a, b, v), all.shots)
        assertTrue(all.allCameras)
        assertNull(all.chosenCamera)
        val z = cat.forCamera("Z")
        assertEquals(listOf(b, v), z.shots)
        assertEquals("Z", z.chosenCamera)
        assertEquals("まだ読んでいない写真は、読んでから出す", listOf(b), cat.copy(unread = setOf(v.primary)).forCamera("Z").shots)
    }

    @Test
    fun 機種が_1_つなら_絞っているとも全部を並べているともみなさない() {
        val cat = catalog(shot(ShotStatus.New, "A.JPG")).copy(cameras = listOf("M"), cameraKey = "M").forCamera(null)
        assertNull(cat.chosenCamera)
        assertFalse(cat.allCameras)
        assertEquals("M", cat.cameraKey)
    }

    @Test
    fun 選んだ写真に_撮影情報を読んでいないものがあるか() {
        val a = shot(ShotStatus.New, "A.JPG")
        val b = shot(ShotStatus.New, "B.JPG")
        val cat = catalog(a, b).copy(unread = setOf(b.primary))
        assertFalse(hasUnread(cat, setOf(a.primary.uri)))
        assertTrue(hasUnread(cat, setOf(a.primary.uri, b.primary.uri)))
    }

    @Test
    fun 取り込み先を選ぶと_絞っていればその機種の分_全部か読み込み中なら_1_つにまとめる() {
        val two = catalog().copy(cameras = listOf("M", "Z"))
        val one = catalog().copy(cameras = listOf("M"), cameraKey = "M")
        val m = withDestination(ImportChoices(camera = "M"), two.copy(cameraKey = "M"), 5)
        assertEquals(mapOf<String?, Long>("M" to 5L), m.cameraDests)
        assertFalse(m.oneAlbum)
        assertTrue(withDestination(ImportChoices(), two, 5).oneAlbum)
        assertTrue("あとからほかの機種が見つかるかもしれない", withDestination(ImportChoices(), one.copy(metaDone = false), 5).oneAlbum)
        assertFalse(withDestination(ImportChoices(), one, 5).oneAlbum)
    }

    // 全部の機種を並べているときの取り込み先（2026-12-31 に利用者が決めた）

    @Test
    fun 全部の機種なら機種ごと_1_つにまとめるなら選んだアルバム() {
        val all = ImportChoices(destAlbumId = 9, cameraDests = mapOf("Z" to 5L))
        val both = setOf("M", "Z")
        val remembered = mapOf<String?, Long>("M" to 1L, "Z" to 2L)
        assertEquals("この画面で選んだものが、前回の取り込み先より先", ImportDest.PerCamera(mapOf("M" to 1L, "Z" to 5L)), importDest(all, remembered, both))
        assertEquals(ImportDest.One(9), importDest(all.copy(oneAlbum = true), remembered, both))
        assertEquals(
            "「1 つのフォルダ」にしただけで、フォルダを選んでいなければ機種ごとのまま",
            ImportDest.PerCamera(mapOf("M" to 1L, "Z" to 5L)), importDest(all.copy(oneAlbum = true, destAlbumId = null), remembered, both),
        )
        assertEquals("機種を選んでいるとき", ImportDest.One(9), importDest(all.copy(camera = "M"), remembered, both))
        assertEquals("機種が 1 つのカード", ImportDest.One(9), importDest(all, remembered, setOf("M")))
    }

    /** 切り替えた直後のコマから、その機種の取り込み先になっている（2027-01-01 に、1〜2 コマだけ「取り込み先」に戻る不具合があった） */
    @Test
    fun 機種を切り替えたら_すぐにその機種の取り込み先になる() {
        val remembered = mapOf<String?, Long>("M" to 1L, "Z" to 2L)
        val all = ImportChoices(cameraDests = mapOf("Z" to 5L))
        assertEquals(1L, withCamera(all, "M", remembered).destAlbumId)
        assertEquals("この画面で選んだものが先", 5L, withCamera(all, "Z", remembered).destAlbumId)
        assertNull("覚えていない機種は、前の機種の取り込み先を残さない", withCamera(all.copy(destAlbumId = 1L), "X", remembered).destAlbumId)
    }

    private val m = shot(ShotStatus.New, "A.JPG")
    private val z = Shot(listOf(m.primary.copy(uri = Uri.parse("content://sd/2/A.JPG"), path = "200/A.JPG")), m.primary.copy(uri = Uri.parse("content://sd/2/A.JPG"), path = "200/A.JPG"), ShotStatus.New, emptyMap())
        .let { it.copy(fileStatus = mapOf(it.primary to FileStatus.New)) }
    private val v = shot(ShotStatus.New, "V.JPG")
    private val three = catalog(z, m, v).copy(cameras = listOf("M", "Z"), shotCameras = mapOf(m.primary to "M", z.primary to "Z"))

    @Test
    fun 同じ名前は_入れるアルバムの中だけで比べる() {
        fun names(dest: ImportDest) = importPlan(three.copy(dest = dest), listOf(z, m), RawJpgMode.Both, ConflictPolicy.KeepBoth).copies.map { it.destName to it.albumId }
        assertEquals("別のアルバムなら、どちらも元の名前", listOf("A.JPG" to 2L, "A.JPG" to 1L), names(ImportDest.PerCamera(mapOf("M" to 1L, "Z" to 2L))))
        assertEquals("機種が違っても同じアルバムなら、番号を付ける", listOf("A.JPG" to 1L, "A_2.JPG" to 1L), names(ImportDest.PerCamera(mapOf("M" to 1L, "Z" to 1L))))
    }

    @Test
    fun 取り込み先の行は_選んだ写真の機種だけ_選んでいなければ全部_不明は最後() {
        val albums = listOf(AlbumSummary(1, "DCIM/M262/", null, 0, 0, null))
        val dest = ImportDest.PerCamera(mapOf("M" to 1L))
        val none = cameraFolders(three, emptySet(), dest, albums)
        assertEquals(listOf("M", "Z", null), none.map { it.camera })
        assertEquals(listOf(1L, null, null), none.map { it.album?.id })
        val some = cameraFolders(three, setOf(m.primary.uri, v.primary.uri), dest, albums)
        assertEquals(listOf("M" to 1, null to 1), some.map { it.camera to it.count })
    }

    // 選んだ写真の数え方

    @Test
    fun 選んだ写真は_表示している一覧の新規だけを数える() {
        val a = shot(ShotStatus.New, "A.JPG")
        val b = shot(ShotStatus.Imported, "B.JPG")
        val other = shot(ShotStatus.New, "C.JPG")
        // 取り込み方を変えて取込済になった写真と、ほかの機種で選んだ写真（いまの一覧にない）は数えない
        val selected = setOf(a, b, other).map { it.primary.uri }.toSet()
        assertEquals(listOf(a), selectedShots(catalog(a, b), selected))
    }
}
