package io.github.lighttable.data.media

import io.github.lighttable.data.db.EditRecipeEntity
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.exif.ExifReaderVersion
import io.github.lighttable.exif.FileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IndexDiffTest {

    private fun row(id: Long, name: String, size: Long = 100, gen: Long = 1, modified: Long = 10, taken: Long? = 5_000) = MediaRow(
        id = id, bucketId = 7, relativePath = "DCIM/M262/", fileName = name, mimeType = null,
        mediaKind = if (name.endsWith(".MP4")) MediaKind.Video else MediaKind.Image,
        sizeBytes = size, dateTaken = taken, dateModified = modified, generation = gen,
        width = 6000, height = 4000, orientation = 0, durationMs = null,
    )

    @Test
    fun 新しい行と変わった行と消えた行を分ける() {
        val a = IndexDiff.fromRow(1, row(1, "L1.JPG")).copy(id = 11)
        val b = IndexDiff.fromRow(1, row(2, "L2.JPG")).copy(id = 12)
        val c = IndexDiff.fromRow(1, row(3, "L3.JPG")).copy(id = 13)
        val d = IndexDiff.diff(1, listOf(a, b, c), listOf(row(1, "L1.JPG"), row(2, "L2.JPG", size = 200, gen = 2), row(4, "L4.JPG")))
        assertEquals(listOf(4L), d.inserts.map { it.mediaStoreId })
        assertEquals(listOf(12L), d.updates.map { it.id })
        assertEquals(listOf(13L), d.missing)
        assertEquals(1, d.unchanged)
    }

    @Test
    fun 中身が変わったら_Exif_を読み直す_名前だけなら読み直さない() {
        val old = IndexDiff.fromRow(1, row(1, "L1.JPG")).copy(id = 11, exifVersion = ExifReaderVersion, takenAt = 9_999)
        val changed = IndexDiff.refresh(old, 1, row(1, "L1.JPG", size = 200, modified = 20))
        assertEquals(0, changed.exifVersion)
        val renamed = IndexDiff.refresh(old, 1, row(1, "L1b.JPG", gen = 3))
        assertEquals(ExifReaderVersion, renamed.exifVersion)
        assertEquals("撮影日時は Exif で決めた値を残す", 9_999L, renamed.takenAt)
    }

    @Test
    fun 消えていた行が戻ったら印を外す() {
        val old = IndexDiff.fromRow(1, row(1, "L1.JPG")).copy(id = 11, missingSince = 123)
        val d = IndexDiff.diff(1, listOf(old), listOf(row(1, "L1.JPG")))
        assertNull(d.updates.single().missingSince)
    }

    @Test
    fun id_が同じでも名前とサイズが両方違えば別のファイル() {
        // 端末の索引の作り直しなどで、id が別のファイルに振り直された
        val old = IndexDiff.fromRow(1, row(1, "L1.JPG", size = 100)).copy(id = 11)
        val d = IndexDiff.diff(1, listOf(old), listOf(row(1, "L9.JPG", size = 900)))
        assertEquals("古い行は消えた行に回す", listOf(11L), d.missing)
        assertEquals("新しい行として足す", listOf("L9.JPG"), d.inserts.map { it.fileName })
        assertTrue(d.updates.isEmpty())
    }

    @Test
    fun 名前だけ_サイズだけ_大文字小文字だけの違いは同じファイルとして直す() {
        val old = IndexDiff.fromRow(1, row(1, "L1.JPG", size = 100)).copy(id = 11)
        for (fresh in listOf(row(1, "L1b.JPG", size = 100, gen = 2), row(1, "L1.JPG", size = 200, gen = 2), row(1, "l1.jpg", size = 300, gen = 2))) {
            val d = IndexDiff.diff(1, listOf(old), listOf(fresh))
            assertEquals(fresh.fileName, listOf(11L), d.updates.map { it.id })
            assertTrue(d.missing.isEmpty() && d.inserts.isEmpty())
        }
    }

    @Test
    fun 消えた行の_id_に別のファイルが現れたら_消えた行のまま新しい行を足す() {
        val old = IndexDiff.fromRow(1, row(1, "L1.JPG", size = 100)).copy(id = 11, missingSince = 123)
        val d = IndexDiff.diff(1, listOf(old), listOf(row(1, "L9.JPG", size = 900)))
        assertTrue(d.updates.isEmpty())
        assertTrue("もう消えた行として扱っている", d.missing.isEmpty())
        assertEquals(listOf("L9.JPG"), d.inserts.map { it.fileName })
    }

    @Test
    fun 編集の設定は付け替えの_id_に合わせ_分からなくなったものは捨てる() {
        fun recipe(edit: Long, source: Long) = EditRecipeEntity(edit, source, 0, 0f, 0f, 0f, 1f, 1f, null, 0)
        val out = IndexDiff.remapRecipes(
            listOf(recipe(2, 1), recipe(4, 3), recipe(6, 5), recipe(8, 7)),
            moved = mapOf(1L to 3L, 2L to 4L, 3L to 1L, 4L to 2L, 7L to 9L),
            released = setOf(5L),
        ).associateBy { it.editMediaStoreId }
        assertEquals("入れ替わった組", 3L, out[4]!!.sourceMediaStoreId)
        assertEquals(1L, out[2]!!.sourceMediaStoreId)
        assertFalse("元の写真の id が別のファイルに使われた", 6L in out)
        assertEquals("書き出しはそのまま、元の写真だけ移った", 9L, out[8]!!.sourceMediaStoreId)
        assertEquals(setOf(2L, 4L, 8L), out.keys)
    }

    @Test
    fun 動画は_Exif_を読まない() {
        val v = IndexDiff.fromRow(1, row(5, "C0001.MP4"))
        assertEquals(FileKind.VIDEO, v.fileKind)
        assertEquals(ExifReaderVersion, v.exifVersion)
    }

    @Test
    fun 撮影日時がなければ静止画も動画も空にする() {
        // 静止画の撮影日時は Exif で決める。分からない写真を更新日時で埋めると、撮った写真のあいだに割り込む（G-16）。
        // 動画も同じく更新日時で埋めない（G-17。2026-12-08 に利用者が決めた）
        assertNull(IndexDiff.fromRow(1, row(1, "L1.JPG", taken = null)).takenAt)
        assertEquals(5_000L, IndexDiff.fromRow(1, row(1, "L1.JPG")).takenAt)
        assertNull(IndexDiff.fromRow(1, row(2, "C0001.MP4", taken = null)).takenAt)
        assertEquals(5_000L, IndexDiff.fromRow(1, row(2, "C0001.MP4")).takenAt)
    }

    @Test
    fun 前に更新日時で埋めた動画の撮影日時は次の索引で空に戻す() {
        // 動画の撮影日時は MediaStore の値だけで決まるので、ファイルが変わっていなくても MediaStore の値と違えば直す（G-17）
        val filled = IndexDiff.fromRow(1, row(2, "C0001.MP4", taken = null)).copy(id = 12, takenAt = 10_000)
        val r = IndexDiff.diff(1, listOf(filled), listOf(row(2, "C0001.MP4", taken = null)))
        assertNull(r.updates.single().takenAt)
        // MediaStore の値と同じなら直さない
        val dated = IndexDiff.fromRow(1, row(2, "C0001.MP4")).copy(id = 12)
        assertEquals(1, IndexDiff.diff(1, listOf(dated), listOf(row(2, "C0001.MP4"))).unchanged)
        // 名前が変わったときも空にする
        assertNull(IndexDiff.refresh(filled, 1, row(2, "C0002.MP4", taken = null, gen = 3)).takenAt)
    }

    @Test
    fun Exif_を読んだ静止画の撮影日時は_MediaStore_の値で埋めない() {
        // Exif に撮影日時がなかった写真（空）。名前や世代が変わっても空のまま（G-16）
        val read = IndexDiff.fromRow(1, row(1, "L1.JPG")).copy(id = 11, exifVersion = ExifReaderVersion, takenAt = null, takenClock = null)
        assertNull(IndexDiff.refresh(read, 1, row(1, "L1b.JPG", gen = 3)).takenAt)
        // まだ読んでいない行は、MediaStore の値を使う
        val unread = read.copy(exifVersion = 0)
        assertEquals(5_000L, IndexDiff.refresh(unread, 1, row(1, "L1b.JPG", gen = 3)).takenAt)
        // 読んだ時計の時刻は、中身が同じなら残す
        val clocked = read.copy(takenAt = 9_000, takenClock = 41_400_000)
        assertEquals(41_400_000L, IndexDiff.refresh(clocked, 1, row(1, "L1b.JPG", gen = 3)).takenClock)
    }

    @Test
    fun 付け替え先は名前とサイズと撮影日時で選ぶ() {
        val fresh = IndexDiff.fromRow(2, row(9, "L1.JPG"))
        val gone = IndexDiff.fromRow(1, row(1, "L1.JPG")).copy(id = 11, missingSince = 1)
        val otherTime = gone.copy(id = 12, takenAt = 1)
        val notMissing = gone.copy(id = 13, missingSince = null)
        assertEquals(11L, IndexDiff.relinkTarget(fresh, listOf(otherTime, notMissing, gone))?.id)
        assertNull(IndexDiff.relinkTarget(fresh, listOf(otherTime)))
    }

    @Test
    fun 撮影日時は秒にそろえて_差が_1_秒以内なら同じ() {
        assertTrue(IndexDiff.sameTakenAt(10_000, 10_960))
        assertTrue(IndexDiff.sameTakenAt(10_000, 11_999))
        assertTrue(IndexDiff.sameTakenAt(11_999, 10_000))
        assertFalse(IndexDiff.sameTakenAt(10_000, 12_000))
        assertFalse(IndexDiff.sameTakenAt(10_000, 70_000))
    }

    @Test
    fun 時差の分の差は_14_時間以内で_15_分の倍数なら同じ() {
        val h = 3_600_000L
        val t = 1_700_000_000_000L
        for (d in listOf(9 * h, -9 * h, 5 * h + 30 * 60_000, 5 * h + 45 * 60_000, 15 * 60_000L, 14 * h, 9 * h + 1_000, 9 * h - 1_000, 9 * h + 500)) {
            assertTrue("$d", IndexDiff.sameTakenAt(t, t + d))
        }
        for (d in listOf(9 * h + 2_000, 9 * h - 2_000, 10 * 60_000L, 14 * h + 15 * 60_000, 24 * h, 400 * 24 * h)) {
            assertFalse("$d", IndexDiff.sameTakenAt(t, t + d))
        }
    }

    @Test
    fun 付け替えは_MediaStore_の撮影日時が空なら撮影日時を比べない() {
        val d = IndexDiff.diff(2, emptyList(), listOf(row(9, "L1.JPG", taken = null), row(10, "L2.JPG")))
        assertEquals("撮影日時が空の行", setOf(9L), d.undated)
        val fresh = d.inserts.first { it.mediaStoreId == 9L }
        val gone = IndexDiff.fromRow(1, row(1, "L1.JPG")).copy(id = 11, missingSince = 1, takenAt = 1_600_000_000_000)
        assertNull("静止画は撮影日時が空なので比べない", fresh.takenAt)
        // 撮影日時を更新日時で埋めた行（動画）は、freshDated で比べるかを決める
        assertNull(IndexDiff.relinkTarget(fresh.copy(takenAt = 10_000), listOf(gone), freshDated = true))
        assertEquals(11L, IndexDiff.relinkTarget(fresh, listOf(gone), freshDated = false)?.id)
        assertNull("名前とサイズは今までどおり比べる", IndexDiff.relinkTarget(fresh, listOf(gone.copy(sizeBytes = 101)), freshDated = false))
    }

    @Test
    fun 付け替え先がいくつも合えば_撮影日時の差の小さいものを選ぶ() {
        val fresh = IndexDiff.fromRow(2, row(9, "L1.JPG", taken = 1_700_000_000_000))
        val gone = IndexDiff.fromRow(1, row(1, "L1.JPG")).copy(id = 11, missingSince = 1, takenAt = 1_700_000_000_000 + 9 * 3_600_000L)
        val exact = gone.copy(id = 12, takenAt = 1_700_000_000_400)
        assertEquals(12L, IndexDiff.relinkTarget(fresh, listOf(gone, exact))?.id)
    }

    /** 前の付け替えに失敗して残った古い消えた行と、今消えた行が両方合うとき（エミュレータで見つけた。05-device-check.md） */
    @Test
    fun 付け替え先がいくつも合えば_最後に消えた行を選ぶ() {
        val fresh = IndexDiff.fromRow(1, row(9, "F1004203.JPG", taken = null))
        val stale = IndexDiff.fromRow(1, row(1, "F1004203.JPG")).copy(id = 11, missingSince = 1_000, takenAt = 1_700_000_000_000)
        val latest = stale.copy(id = 12, missingSince = 2_000, takenAt = 1_700_000_000_000 - 9 * 3_600_000L)
        assertEquals(12L, IndexDiff.relinkTarget(fresh, listOf(stale, latest), freshDated = false)?.id)
        val dated = IndexDiff.fromRow(1, row(9, "F1004203.JPG", taken = 1_700_000_000_000))
        assertEquals("撮影日時の差より、消えた順を先に見る", 12L, IndexDiff.relinkTarget(dated, listOf(stale, latest))?.id)
    }

    @Test
    fun サイズだけ同じで_名前も更新日時も違えば別のファイル() {
        val old = IndexDiff.fromRow(1, row(1, "A.DNG", size = 500, modified = 100)).copy(id = 11)
        val d = IndexDiff.diff(1, listOf(old), listOf(row(1, "B.DNG", size = 500, modified = 200)))
        assertEquals(listOf(11L), d.missing)
        assertEquals(listOf("B.DNG"), d.inserts.map { it.fileName })
        assertTrue("改名（サイズと更新日時が同じ）は同じファイル", IndexDiff.sameFile(old, "C.DNG", 500, 100))
        assertTrue("同じ名前の編集（サイズと更新日時が変わる）は同じファイル", IndexDiff.sameFile(old, "a.dng", 700, 300))
        assertFalse(IndexDiff.sameFile(old, "C.DNG", 500, 101))
    }

    @Test
    fun 組を決め直す() {
        val jpg = IndexDiff.fromRow(1, row(1, "L1.JPG")).copy(id = 11)
        val dng = IndexDiff.fromRow(1, row(2, "L1.DNG")).copy(id = 12)
        val single = IndexDiff.fromRow(1, row(3, "L2.JPG")).copy(id = 13)
        val changed = IndexDiff.repair(1, listOf(jpg, dng, single)).associateBy { it.id }
        assertEquals("1/l1", changed[11]!!.pairKey)
        assertTrue(changed[11]!!.isPairPrimary)
        assertFalse(changed[12]!!.isPairPrimary)
        assertFalse("単独の写真は変わらない", 13L in changed)
    }
}
