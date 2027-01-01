package io.github.lighttable.ui.viewer

import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.exif.FileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** ビューアで見せる版と、版の一覧の持ち方 */
class ViewerVersionStateTest {

    private var nextId = 1L

    private fun file(name: String, isPairPrimary: Boolean = true, missingSince: Long? = null) = PhotoEntity(
        id = nextId++, mediaStoreId = nextId, albumId = 1, mediaKind = MediaKind.Image, fileKind = FileKind.of(name),
        fileName = name, mimeType = null, sizeBytes = 1, dateModified = 1, generation = 1, takenAt = null,
        isPairPrimary = isPairPrimary, missingSince = missingSince,
    )

    @Test
    fun 版を選んでいなければ既定の版_既定がなければ一覧の写真() {
        val jpg = file("L1.JPG")
        val dng = file("L1.DNG")
        val export = file("L1_edit.JPG")
        assertSame(jpg, shownVersion(jpg, ViewerVersions(listOf(jpg, dng)), chosen = null))
        assertSame(export, shownVersion(jpg, ViewerVersions(listOf(export, jpg, dng), shownByDefault = export.id), chosen = null))
    }

    @Test
    fun 選んだ版を出す_版の一覧をまだ読んでいなければ一覧の写真() {
        val jpg = file("L1.JPG")
        val dng = file("L1.DNG")
        assertSame(dng, shownVersion(jpg, ViewerVersions(listOf(jpg, dng)), chosen = dng.id))
        assertSame(jpg, shownVersion(jpg, null, chosen = dng.id))
    }

    @Test
    fun 選んだ版が消えたら一覧の写真() {
        // DNG を選んで見ていたが、RAW だけをゴミ箱に移して読み直した一覧には DNG がない
        val jpg = file("L1.JPG")
        val dng = file("L1.DNG")
        assertSame(jpg, shownVersion(jpg, ViewerVersions(listOf(jpg)), chosen = dng.id))
    }

    @Test
    fun ゴミ箱に移すときに残るのは_組のうち移さないファイル() {
        val jpg = file("L1.JPG")
        val dng = file("L1.DNG")
        val edit = file("L1_edit.JPG")
        assertEquals(listOf(jpg.id, dng.id), remainingAfterTrash(files = listOf(edit), members = listOf(jpg, dng, edit)))
        assertEquals(emptyList<Long>(), remainingAfterTrash(files = listOf(jpg, dng, edit), members = listOf(jpg, dng, edit)))
        // 1 ファイルだけの写真は、組の一覧が空でも残らない
        assertEquals(emptyList<Long>(), remainingAfterTrash(files = listOf(jpg), members = emptyList()))
    }

    @Test
    fun 移したあとに出すのは_残ったファイルのうち組の代表で消えていないもの() {
        val dng = file("L1.DNG", isPairPrimary = false)
        val jpg = file("L1.JPG")
        val gone = file("L1_edit.JPG", missingSince = 5)
        assertEquals(jpg.id, focusAfterTrash(listOf(dng, gone, jpg)))
        assertEquals(null, focusAfterTrash(listOf(dng, gone)))
        assertEquals(null, focusAfterTrash(emptyList()))
    }

    /** H-4：表紙を替えたら、読み込み済みの版の一覧を新しい表紙の写真にも写す（読み直すまで表紙のファイルの絵に替わらない） */
    @Test
    fun 表紙を替えたら_見ていた写真の版の一覧を新しい表紙にも写す() {
        val developed = file("L1.jpg")
        val jpg = file("L1.JPG")
        val shot = ViewerVersions(listOf(developed, jpg))
        val carried = carryVersions(mapOf(jpg.id to shot), from = jpg.id, to = developed.id)
        assertSame(shot, carried[developed.id])
        assertSame(shot, carried[jpg.id])
    }

    @Test
    fun 前の写真の版の一覧がなければ_写さない() {
        val a = file("A.JPG")
        val before = mapOf(a.id to ViewerVersions(listOf(a)))
        assertSame(before, carryVersions(before, from = 99L, to = a.id))
        assertSame(before, carryVersions(before, from = null, to = a.id))
    }

    /** H-15：カメラ別・タグで、共有・編集・削除・ドラッグは見ている版の組に効く */
    @Test
    fun 表紙でない組の版を見ていれば_その組の代表に効く() {
        val export = file("L1.jpg").copy(shotKey = "k")
        val jpg = file("L1.JPG").copy(shotKey = "k", isShotPrimary = false)
        val nef = file("L1.NEF", isPairPrimary = false)
        val shot = shotVersions(listOf(listOf(export), listOf(jpg, nef)))
        // 元の NEF・JPG を見ているときは、元の組（代表は JPG）
        assertSame(jpg, actionTarget(export, nef, shot))
        assertSame(jpg, actionTarget(export, jpg, shot))
        // 表紙の組の版を見ているときは、一覧の写真（表紙）
        assertSame(export, actionTarget(export, export, shot))
    }

    @Test
    fun 組が1つだけ_版の一覧をまだ読んでいない_アルバムから開いたときは一覧の写真() {
        val jpg = file("L1.JPG")
        val dng = file("L1.DNG", isPairPrimary = false)
        // 組が 1 つだけ（束ねていない）：RAW を見ていても組の代表（一覧の写真）
        assertSame(jpg, actionTarget(jpg, dng, shotVersions(listOf(listOf(jpg, dng)))))
        assertSame(jpg, actionTarget(jpg, dng, null))
        // 外のアルバムで Pictures の書き出しを版に出しているとき（C-6）も、元の写真の組として効かせる（今までどおり）
        val export = file("L1_edit.JPG")
        assertSame(jpg, actionTarget(jpg, export, albumVersions(listOf(jpg, dng), listOf(export))))
    }

    @Test
    fun 表紙が替わらなければ_そのまま() {
        val a = file("A.JPG")
        val before = mapOf(a.id to ViewerVersions(listOf(a)))
        assertEquals(before, carryVersions(before, from = a.id, to = a.id))
    }
}
