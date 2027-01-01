package io.github.lighttable.importer

import io.github.lighttable.data.repo.RawJpgMode
import io.github.lighttable.importer.ImportJudge.FileInfo
import io.github.lighttable.importer.ImportJudge.FileStatus
import io.github.lighttable.importer.ImportJudge.ShotStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportJudgeTest {

    private val t1 = 1_790_000_000_000L
    private val t2 = 1_790_000_060_000L

    private fun f(name: String, size: Long = 100, taken: Long? = t1) = FileInfo(name, size, taken)

    private fun judge(sd: List<FileInfo>, history: List<FileInfo> = emptyList(), dest: List<FileInfo> = emptyList()) =
        ImportJudge.judge(sd, { it }, history, dest)

    /** A-1：番号が一周した、同じメーカーの 2 台など */
    @Test
    fun 別のフォルダの同じ名前の_RAW_JPG_は_別の写真になる() {
        val shots = judge(
            listOf(
                FileInfo("DSC_0001.NEF", 300, t1, folder = "DCIM/100NCZ_F"), FileInfo("DSC_0001.JPG", 100, t1, folder = "DCIM/100NCZ_F"),
                FileInfo("DSC_0001.NEF", 310, t2, folder = "DCIM/101NCZ_F"), FileInfo("DSC_0001.JPG", 110, t2, folder = "DCIM/101NCZ_F"),
            ),
        )
        assertEquals(2, shots.size)
        shots.forEach { s ->
            assertEquals("組は同じフォルダの中だけ", 1, s.files.map { it.folder }.distinct().size)
            assertEquals(listOf("DSC_0001.JPG", "DSC_0001.NEF"), s.files.map { it.fileName }.sorted())
        }
    }

    /** A-7：記録と取り込み先を名前で引く。大文字小文字の違いと、同じ名前の記録がいくつもあるとき */
    @Test
    fun 名前で引いても_大文字小文字を無視し_同じ名前の記録をすべて見る() {
        val history = listOf(f("l1.jpg", size = 90), f("l1.JPG", size = 100), f("L2.JPG", size = 200))
        val dest = listOf(f("l3.jpg", size = 300), f("L3.JPG", size = 999))
        val shots = judge(listOf(f("L1.JPG"), f("L2.JPG"), f("L3.JPG", size = 300), f("L4.JPG")), history, dest)
        assertEquals(
            listOf(FileStatus.Imported, FileStatus.New, FileStatus.Imported, FileStatus.New),
            shots.map { it.fileStatus.getValue(it.primary) },
        )
    }

    @Test
    fun 記録も既存ファイルもなければ新規() {
        assertEquals(FileStatus.New, ImportJudge.fileStatus(f("L1.JPG"), emptyList(), emptyList()))
    }

    @Test
    fun 取り込みの記録と名前とサイズが一致すれば取込済() {
        assertEquals(FileStatus.Imported, ImportJudge.fileStatus(f("L1.JPG"), listOf(f("L1.JPG")), emptyList()))
    }

    @Test
    fun 取り込み先に同じファイルがあれば取込済() {
        assertEquals(FileStatus.Imported, ImportJudge.fileStatus(f("L1.JPG"), emptyList(), listOf(f("l1.jpg"))))
    }

    /** K-1：圧縮なしの RAW はどれも同じ大きさなので、番号が一周すると、名前と大きさの同じ別の写真ができる */
    @Test
    fun 取り込み先の同じ名前と大きさのファイルも_撮影日時が違えば別の写真() {
        assertEquals(FileStatus.Conflict, ImportJudge.fileStatus(f("L1.DNG", taken = t2), emptyList(), listOf(f("L1.DNG", taken = t1))))
        assertEquals("時差の分のずれは同じ写真", FileStatus.Imported, ImportJudge.fileStatus(f("L1.DNG", taken = t1 + 9 * 3_600_000L), emptyList(), listOf(f("L1.DNG", taken = t1))))
        assertEquals("どちらかが分からなければ名前と大きさで", FileStatus.Imported, ImportJudge.fileStatus(f("L1.DNG", taken = t2), emptyList(), listOf(f("L1.DNG", taken = null))))
        assertEquals(FileStatus.Imported, ImportJudge.fileStatus(f("L1.DNG", taken = null), emptyList(), listOf(f("L1.DNG", taken = t1))))
    }

    /** K-1：更新日時と比べるのは記録だけ（記録は、撮影情報を読む前に取り込むと更新日時を持つ）。取り込み先の日時は Exif から読んだもの */
    @Test
    fun 取り込み先とは_SD_の更新日時を比べない() {
        val sd = FileInfo("L1.DNG", 100, t2, modifiedAt = t1)
        assertEquals(FileStatus.Conflict, ImportJudge.fileStatus(sd, emptyList(), listOf(f("L1.DNG", taken = t1))))
        assertEquals(FileStatus.Imported, ImportJudge.fileStatus(sd, listOf(f("L1.DNG", taken = t1)), emptyList()))
    }

    @Test
    fun 撮影日時は両方にあるときだけ比べる() {
        assertEquals(FileStatus.Imported, ImportJudge.fileStatus(f("L1.DNG", taken = null), listOf(f("L1.DNG")), emptyList()))
        assertEquals(FileStatus.New, ImportJudge.fileStatus(f("L1.DNG", taken = t2), listOf(f("L1.DNG", taken = t1)), emptyList()))
    }

    /** A-2：時差のない Exif は端末の時刻帯で読むので、取り込んだあとに時刻帯が変わると、時差の分だけずれる（SPEC 3.3 と同じ許し） */
    @Test
    fun 撮影日時が時差の分だけずれても取込済() {
        val h = 3_600_000L
        assertEquals(FileStatus.Imported, ImportJudge.fileStatus(f("L1.DNG", taken = t1 + 9 * h), listOf(f("L1.DNG", taken = t1)), emptyList()))
        assertEquals(FileStatus.Imported, ImportJudge.fileStatus(f("L1.DNG", taken = t1 - 5 * h - 30 * 60_000), listOf(f("L1.DNG", taken = t1)), emptyList()))
        assertEquals("1 秒までの差", FileStatus.Imported, ImportJudge.fileStatus(f("L1.DNG", taken = t1 + 9 * h + 1_000), listOf(f("L1.DNG", taken = t1)), emptyList()))
    }

    @Test
    fun 時差では説明できないずれは取込済にしない() {
        val m = 60_000L
        assertEquals(FileStatus.New, ImportJudge.fileStatus(f("L1.DNG", taken = t1 + 7 * m), listOf(f("L1.DNG", taken = t1)), emptyList()))
        assertEquals("14 時間を超える", FileStatus.New, ImportJudge.fileStatus(f("L1.DNG", taken = t1 + 15 * 60 * m), listOf(f("L1.DNG", taken = t1)), emptyList()))
    }

    @Test
    fun 撮影情報を読む前に取り込んだ記録の更新日時も_時差の分のずれを許す() {
        // 記録には更新日時（t2）。SD のファイルの更新日時は、時刻帯が変わって 9 時間ずれた（FAT の時刻は時刻帯を持たない）
        val sd = FileInfo("L1.DNG", 100, t1, modifiedAt = t2 + 9 * 3_600_000L)
        assertEquals(FileStatus.Imported, ImportJudge.fileStatus(sd, listOf(f("L1.DNG", taken = t2)), emptyList()))
    }

    /** A-11：撮影日時のないファイル（Exif のない動画など）は、取り込んだときの SD のフォルダも比べる */
    @Test
    fun 撮影日時のない同じ名前と大きさのファイルは_別のフォルダなら新規() {
        val history = listOf(FileInfo("MOV_0001.MP4", 100, null, folder = "100CAM"))
        assertEquals(FileStatus.New, ImportJudge.fileStatus(FileInfo("MOV_0001.MP4", 100, null, folder = "101CAM"), history, emptyList()))
        assertEquals(FileStatus.Imported, ImportJudge.fileStatus(FileInfo("MOV_0001.MP4", 100, null, folder = "100CAM"), history, emptyList()))
    }

    @Test
    fun 撮影日時を比べられるときは_フォルダが違っても取込済() {
        // フォルダを選び直してルートが変わっても、撮影日時が合えば同じ写真
        val history = listOf(FileInfo("L1.JPG", 100, t1, folder = "100LEICA"))
        assertEquals(FileStatus.Imported, ImportJudge.fileStatus(FileInfo("L1.JPG", 100, t1, folder = ""), history, emptyList()))
    }

    @Test
    fun 撮影情報を読む前に取り込んだ記録は_更新日時とも比べる() {
        // 記録には撮影日時の代わりに更新日時（t2）が入っている。あとで撮影情報（t1）を読んでも取込済のまま
        val sd = FileInfo("L1.JPG", 100, t1, modifiedAt = t2)
        assertEquals(FileStatus.Imported, ImportJudge.fileStatus(sd, listOf(f("L1.JPG", taken = t2)), emptyList()))
    }

    @Test
    fun 取り込み先に同じ名前で中身の違うファイルがあれば衝突() {
        assertEquals(FileStatus.Conflict, ImportJudge.fileStatus(f("L1.JPG", size = 200), emptyList(), listOf(f("L1.JPG", size = 100))))
        // カメラの連番が一周して、同じ名前・同じサイズでも撮影日時が違う
        assertEquals(FileStatus.Conflict, ImportJudge.fileStatus(f("L1.JPG", taken = t2), emptyList(), listOf(f("L1.JPG", taken = t1))))
    }

    @Test
    fun MediaStore_に入らない形式は対象外() {
        assertEquals(FileStatus.Unsupported, ImportJudge.fileStatus(f("IMG_1.CR3"), emptyList(), emptyList()))
    }

    @Test
    fun RAW_と_JPG_は_1_枚として扱い_JPG_が代表() {
        val shots = judge(listOf(f("L1.DNG", 300), f("L1.JPG"), f("L2.JPG")))
        assertEquals(2, shots.size)
        val pair = shots.first { it.files.size == 2 }
        assertEquals("L1.JPG", pair.primary.fileName)
        assertEquals(ShotStatus.New, pair.status)
        assertEquals(2, pair.filesToCopy.size)
    }

    @Test
    fun 組の両方が取込済なら取込済_片方だけなら残りを取り込む() {
        val both = judge(listOf(f("L1.DNG", 300), f("L1.JPG")), history = listOf(f("L1.DNG", 300), f("L1.JPG")))
        assertEquals(ShotStatus.Imported, both.single().status)
        assertTrue(both.single().filesToCopy.isEmpty())

        val jpgOnly = judge(listOf(f("L1.DNG", 300), f("L1.JPG")), history = listOf(f("L1.JPG")))
        assertEquals(ShotStatus.New, jpgOnly.single().status)
        assertEquals(listOf("L1.DNG"), jpgOnly.single().filesToCopy.map { it.fileName })
    }

    @Test
    fun CR3_と_JPG_の組は_JPG_だけ取り込み_CR3_は_SD_に残る() {
        val shot = judge(listOf(f("IMG_1.CR3", 300), f("IMG_1.JPG"))).single()
        assertEquals(ShotStatus.New, shot.status)
        assertEquals(listOf("IMG_1.JPG"), shot.filesToCopy.map { it.fileName })
        assertEquals(listOf("IMG_1.CR3"), shot.leftOnCard.map { it.fileName })

        val imported = judge(listOf(f("IMG_1.CR3", 300), f("IMG_1.JPG")), history = listOf(f("IMG_1.JPG"))).single()
        assertEquals(ShotStatus.Imported, imported.status)
    }

    @Test
    fun CR3_だけの写真は取り込めない() {
        assertEquals(ShotStatus.Unsupported, judge(listOf(f("IMG_2.CR3"))).single().status)
    }

    @Test
    fun 衝突は組の印になる() {
        val shot = judge(listOf(f("L1.DNG", 300), f("L1.JPG")), dest = listOf(f("L1.JPG", size = 999))).single()
        val name = { it: FileInfo -> it.fileName }
        assertTrue(ImportPlanner.hasConflict(shot, RawJpgMode.Both, name))
        assertEquals(ShotStatus.New, shot.status)
        assertFalse(ImportPlanner.hasConflict(judge(listOf(f("L1.JPG"))).single(), RawJpgMode.Both, name))
    }
}
