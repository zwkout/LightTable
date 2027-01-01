package io.github.lighttable.importer

import io.github.lighttable.data.repo.RawJpgMode
import io.github.lighttable.importer.ImportJudge.FileInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class ImportPlannerTest {

    private fun f(name: String, size: Long = 100) = FileInfo(name, size, 5_000)

    private fun shots(vararg files: FileInfo, dest: List<FileInfo> = emptyList()) =
        ImportJudge.judge(files.toList(), { it }, emptyList(), dest)

    private fun plan(
        vararg files: FileInfo,
        mode: RawJpgMode = RawJpgMode.Both,
        policy: ConflictPolicy = ConflictPolicy.KeepBoth,
        dest: List<FileInfo> = emptyList(),
    ) = ImportPlanner.plan(shots(*files, dest = dest), mode, policy, dest.map { it.fileName }) { it.fileName }

    private fun names(p: ImportPlanner.Plan<FileInfo>) = p.copies.map { it.destName }

    @Test
    fun 両方なら_RAW_と_JPG_をそのままの名前で() {
        assertEquals(listOf("L1.DNG", "L1.JPG"), names(plan(f("L1.DNG", 300), f("L1.JPG"))).sorted())
    }

    @Test
    fun JPG_のみ_RAW_だけの写真は_RAW_を取り込む() {
        assertEquals(listOf("L1.JPG", "L2.DNG"), names(plan(f("L1.DNG", 300), f("L1.JPG"), f("L2.DNG", 300), mode = RawJpgMode.JpgOnly)).sorted())
    }

    @Test
    fun RAW_のみ_JPG_だけの写真は_JPG_を取り込む() {
        assertEquals(listOf("L1.DNG", "L2.JPG"), names(plan(f("L1.DNG", 300), f("L1.JPG"), f("L2.JPG"), mode = RawJpgMode.RawOnly)).sorted())
    }

    @Test
    fun CR3_は_RAW_のみでも_JPG_を取り込み_CR3_は_SD_に残る() {
        val p = plan(f("IMG_1.CR3", 300), f("IMG_1.JPG"), mode = RawJpgMode.RawOnly)
        assertEquals(listOf("IMG_1.JPG"), names(p))
        assertEquals(listOf("IMG_1.CR3"), p.leftOnCard.map { it.fileName })
    }

    @Test
    fun 同じ名前でスキップなら組ごと飛ばす() {
        val p = plan(f("L1.DNG", 300), f("L1.JPG"), f("L2.JPG"), policy = ConflictPolicy.Skip, dest = listOf(f("L1.JPG", 999)))
        assertEquals(listOf("L2.JPG"), names(p))
    }

    /** F-7：同じ名前の確認は、いまの取り込み方で入れるファイルが重なる写真だけを数える（計画のスキップと同じ条件） */
    @Test
    fun 同じ名前の数は_取り込み方で入れるファイルの重なりだけ() {
        val s = shots(f("L1.DNG", 300), f("L1.JPG"), dest = listOf(f("L1.DNG", 999)))
        val name = { it: FileInfo -> it.fileName }
        assertEquals("JPG のみなら DNG の重なりは数えない", 0, ImportPlanner.conflicts(s, RawJpgMode.JpgOnly, name))
        assertEquals(1, ImportPlanner.conflicts(s, RawJpgMode.Both, name))
        assertEquals(1, ImportPlanner.conflicts(s, RawJpgMode.RawOnly, name))
    }

    @Test
    fun 同じ名前で両方残すなら組に同じ番号を付ける() {
        val p = plan(f("L1.DNG", 300), f("L1.JPG"), dest = listOf(f("L1.JPG", 999), f("L1_2.DNG", 1)))
        assertEquals(listOf("L1_3.DNG", "L1_3.JPG"), names(p).sorted())
    }

    @Test
    fun SD_の中で同じ名前が重なっても番号を付けて両方取り込む() {
        val p = plan(FileInfo("L1.JPG", 100, 1), FileInfo("L1.JPG", 200, 2))
        assertEquals(listOf("L1.JPG", "L1_2.JPG"), names(p))
    }

    /** A-1：別のフォルダに同じ名前の RAW+JPG が 2 組。2 枚として取り込み、2 組目の全員に同じ番号を付ける */
    @Test
    fun 別のフォルダの同じ名前の組は_2_枚として取り込み_2_組目に番号を付ける() {
        val p = plan(
            FileInfo("DSC_0001.NEF", 300, 1, folder = "DCIM/100NCZ_F"), FileInfo("DSC_0001.JPG", 100, 1, folder = "DCIM/100NCZ_F"),
            FileInfo("DSC_0001.NEF", 310, 2, folder = "DCIM/101NCZ_F"), FileInfo("DSC_0001.JPG", 110, 2, folder = "DCIM/101NCZ_F"),
        )
        val byFolder = p.copies.groupBy({ it.file.folder }, { it.destName })
        assertEquals(listOf("DSC_0001.JPG", "DSC_0001.NEF"), byFolder.getValue("DCIM/100NCZ_F").sorted())
        assertEquals(listOf("DSC_0001_2.JPG", "DSC_0001_2.NEF"), byFolder.getValue("DCIM/101NCZ_F").sorted())
    }

    // 取込済は、いまの取り込み方で入れるファイルがそろっているかで決める（SPEC 4.2、2026-11-18 に利用者が決めた）

    private fun status(mode: RawJpgMode, vararg sd: FileInfo, history: List<FileInfo>) =
        ImportPlanner.withMode(ImportJudge.judge(sd.toList(), { it }, history, emptyList()).single(), mode) { it.fileName }.status

    @Test
    fun RAW_のみで_RAW_を取り込んだ写真は取込済() {
        val sd = arrayOf(f("L1.DNG", 300), f("L1.JPG"))
        assertEquals(ImportJudge.ShotStatus.Imported, status(RawJpgMode.RawOnly, *sd, history = listOf(f("L1.DNG", 300))))
    }

    @Test
    fun RAW_のみで取り込んだ写真も_両方にすれば_JPG_が新規() {
        val sd = arrayOf(f("L1.DNG", 300), f("L1.JPG"))
        assertEquals(ImportJudge.ShotStatus.New, status(RawJpgMode.Both, *sd, history = listOf(f("L1.DNG", 300))))
    }

    @Test
    fun JPG_のみで_JPG_を取り込んだ写真は取込済_RAW_のみなら新規() {
        val sd = arrayOf(f("L1.DNG", 300), f("L1.JPG"))
        assertEquals(ImportJudge.ShotStatus.Imported, status(RawJpgMode.JpgOnly, *sd, history = listOf(f("L1.JPG"))))
        assertEquals(ImportJudge.ShotStatus.New, status(RawJpgMode.RawOnly, *sd, history = listOf(f("L1.JPG"))))
    }

    @Test
    fun RAW_のみで_JPG_だけの写真は_JPG_で取込済() {
        assertEquals(ImportJudge.ShotStatus.Imported, status(RawJpgMode.RawOnly, f("L2.JPG"), history = listOf(f("L2.JPG"))))
    }

    @Test
    fun RAW_のみで_CR3_と_JPG_の組は_JPG_で取込済() {
        // CR3 は取り込めないので、RAW のみでも JPG を入れる（計画と同じ）
        assertEquals(ImportJudge.ShotStatus.Imported, status(RawJpgMode.RawOnly, f("IMG_1.CR3", 300), f("IMG_1.JPG"), history = listOf(f("IMG_1.JPG"))))
    }

    @Test
    fun 取り込み方で取込済になった写真は計画に入らない() {
        val shot = ImportPlanner.withMode(ImportJudge.judge(listOf(f("L1.DNG", 300), f("L1.JPG")), { it }, listOf(f("L1.DNG", 300)), emptyList()).single(), RawJpgMode.RawOnly) { it.fileName }
        assertEquals(emptyList<FileInfo>(), ImportPlanner.filesFor(shot, RawJpgMode.RawOnly) { it.fileName })
    }

    @Test
    fun 拡張子のない名前() {
        assertEquals(listOf("A_2"), ImportPlanner.numbered(listOf("A"), setOf("a")))
    }

    @Test
    fun 中身の表し方() {
        assertEquals("DNG+JPG", ImportPlanner.formatLabel(plan(f("L1.DNG", 300), f("L1.JPG")).copies))
    }
}
