package io.github.lighttable.ui.viewer

import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.exif.FileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** ビューアの版の一覧（別のフォルダの現像の書き出しを束ねたショット。SPEC 3.4） */
class ShotVersionsTest {

    private var nextId = 1L

    private fun file(name: String, source: String? = null, shotKey: String? = null, isPairPrimary: Boolean = true, pinned: Long? = null) = PhotoEntity(
        id = nextId++, mediaStoreId = nextId, albumId = 1, mediaKind = MediaKind.Image, fileKind = FileKind.of(name),
        fileName = name, mimeType = null, sizeBytes = 1, dateModified = 1, generation = 1, takenAt = null,
        sourceName = source, shotKey = shotKey, isPairPrimary = isPairPrimary, coverPinnedAt = pinned,
    )

    private fun tags(v: ViewerVersions) = versionTags(v).let { t -> v.files.map { t.getValue(it.id) } }

    @Test
    fun 束ねていなければ組だけで_現像はない() {
        val v = shotVersions(listOf(listOf(file("L1.DNG"), file("L1.JPG"), file("L1_edit.JPG"))))
        assertEquals(listOf("L1_edit.JPG", "L1.JPG", "L1.DNG"), v.files.map { it.fileName })
        assertEquals(emptyMap<Long, Int>(), v.developed)
    }

    @Test
    fun 新しい組から並べ_現像の元の名前を持つ_RAW_でも編集でもないファイルを現像として古い順に数える() {
        val newer = file("L1-3.jpg", source = "L1.DNG")
        val older = file("L1-2.jpg", source = "L1.DNG")
        val edit = file("L1-2_edit.jpg")
        val original = listOf(file("L1.DNG"), file("L1.JPG"))
        val v = shotVersions(listOf(listOf(newer), listOf(older, edit), original))
        assertEquals(listOf("L1-3.jpg", "L1-2_edit.jpg", "L1-2.jpg", "L1.JPG", "L1.DNG"), v.files.map { it.fileName })
        assertEquals(mapOf(older.id to 1, newer.id to 2), v.developed)
    }

    @Test
    fun 束ねていなければ表紙を固定できない() {
        val v = shotVersions(listOf(listOf(file("L1.DNG", shotKey = "k"), file("L1.JPG"))))
        assertEquals(emptyMap<Long, Long>(), v.heads)
        assertNull(v.pinnedHead)
    }

    @Test
    fun ショットの組が_2_つ以上なら_版ごとに組の代表を持ち_固定した組の代表が分かる() {
        // 元の写真の組は JPG が代表（ショットの鍵を持つ）。固定は元の写真の組
        val developed = file("L1.jpg", source = "L1.DNG", shotKey = "k")
        val raw = file("L1.DNG", isPairPrimary = false)
        val jpg = file("L1.JPG", shotKey = "k", pinned = 9)
        val v = shotVersions(listOf(listOf(developed), listOf(raw, jpg)))
        // 並びは固定しても変えない（新しい組から）
        assertEquals(listOf("L1.jpg", "L1.JPG", "L1.DNG"), v.files.map { it.fileName })
        assertEquals(mapOf(developed.id to developed.id, raw.id to jpg.id, jpg.id to jpg.id), v.heads)
        assertEquals(jpg.id, v.pinnedHead)
    }

    @Test
    fun 現像の札はそのファイル自身の形式_元の名前がなければ現像にしない() {
        val v = shotVersions(
            listOf(
                listOf(file("A.jpg", source = "L1.DNG")),
                listOf(file("B.jpeg", source = "L1.jpeg")),
                listOf(file("C.jpg")),
                listOf(file("L1.DNG"), file("L1.JPG")),
            ),
        )
        assertEquals(
            listOf(
                VersionTag.Developed("JPG"),
                VersionTag.Developed("JPG"),
                VersionTag.Format("JPG"),
                VersionTag.Format("JPG"),
                VersionTag.Format("DNG"),
            ),
            tags(v),
        )
    }

    @Test
    fun 同じカメラの写真を_2_つのフォルダにコピーしたものは_どちらも現像にしない() {
        // エミュレータの L1004210：LtCancel と LtSamples に同じ DNG+JPG がある
        val v = shotVersions(listOf(listOf(file("L1.DNG"), file("L1.JPG")), listOf(file("L1.DNG"), file("L1.JPG"))))
        assertEquals(emptyMap<Long, Int>(), v.developed)
        assertEquals(listOf(VersionTag.Format("JPG"), VersionTag.Format("DNG"), VersionTag.Format("JPG"), VersionTag.Format("DNG")), tags(v))
    }

    @Test
    fun 同じ札の現像が_2_つ以上あっても番号を付けない() {
        // 新しい組から：DNG から 2 回、JPG から 1 回。元の名前のないものは現像にしない
        val v = shotVersions(
            listOf(
                listOf(file("L1 (2).jpg", source = "L1.DNG")),
                listOf(file("X2.jpg")),
                listOf(file("L1 (1).jpg", source = "L1.JPG")),
                listOf(file("L1.jpg", source = "L1.DNG")),
                listOf(file("X1.jpg")),
                listOf(file("L1.DNG")),
            ),
        )
        assertEquals(
            listOf(
                VersionTag.Developed("JPG"),
                VersionTag.Format("JPG"),
                VersionTag.Developed("JPG"),
                VersionTag.Developed("JPG"),
                VersionTag.Format("JPG"),
                VersionTag.Format("DNG"),
            ),
            tags(v),
        )
    }

    @Test
    fun 元の写真がなく書き出しだけで束ねたショットでは_いちばん古い書き出しも現像にする() {
        // 実機の L1003240：DNG から現像した L1003240.jpg と、JPG から現像した L1003240 (1).jpg。元の写真は登録したアルバムにない
        val fromJpg = file("L1003240 (1).jpg", source = "L1003240.jpg")
        val fromDng = file("L1003240.jpg", source = "L1003240.DNG")
        val v = shotVersions(listOf(listOf(fromJpg), listOf(fromDng)))
        assertEquals(mapOf(fromDng.id to 1, fromJpg.id to 2), v.developed)
        assertEquals(listOf(VersionTag.Developed("JPG"), VersionTag.Developed("JPG")), tags(v))
    }

    @Test
    fun 編集の札もアイコンとそのファイルの形式で_番号を付けない() {
        val v = shotVersions(listOf(listOf(file("L1.JPG"), file("L1_edit.JPG"), file("L1_edit2.JPG"))))
        assertEquals(listOf(VersionTag.Edit("JPG"), VersionTag.Edit("JPG"), VersionTag.Format("JPG")), tags(v))
    }

    @Test
    fun 形式の名前() {
        assertEquals("JPG", formatName("a.jpe"))
        assertEquals("HEIC", formatName("a.heic"))
        assertEquals("DNG", formatName("L1005562.DNG"))
    }

    /** 2026-12-03：DCIM・Pictures の外のアルバムでは、Pictures にある編集の書き出しを版の先頭に並べ、既定で出す（C-6） */
    @Test
    fun 外のアルバムでは別のフォルダの編集の書き出しを先頭に並べて既定で出す() {
        val export = file("L1_edit.JPG")
        val v = albumVersions(listOf(file("L1.DNG"), file("L1.JPG")), listOf(export))
        assertEquals(listOf("L1_edit.JPG", "L1.JPG", "L1.DNG"), v.files.map { it.fileName })
        assertEquals(export.id, v.shownByDefault)
        assertEquals(listOf<VersionTag>(VersionTag.Edit("JPG"), VersionTag.Format("JPG"), VersionTag.Format("DNG")), tags(v))
    }

    @Test
    fun 外のアルバムの版では表紙を固定できない() {
        val v = albumVersions(listOf(file("L1.JPG", shotKey = "k")), listOf(file("L1_edit.JPG", shotKey = "k")))
        assertEquals(emptyMap<Long, Long>(), v.heads)
        assertNull(v.pinnedHead)
    }

    @Test
    fun 別のフォルダの書き出しがなければ組だけで_既定は一覧の写真() {
        val members = listOf(file("L1.DNG"), file("L1_edit.JPG"), file("L1.JPG"))
        val v = albumVersions(members, emptyList())
        assertEquals(shotVersions(listOf(members)), v)
        assertNull(v.shownByDefault)
    }
}
