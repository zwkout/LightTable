package io.github.lighttable.ui.importer

import io.github.lighttable.data.db.ImportItemEntity
import io.github.lighttable.data.db.ImportItemStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 取り込み中のベタ焼き（SPEC 4.2）：マスの作り方と並べ方 */
class ImportContactSheetTest {
    private var nextId = 1L

    private fun item(name: String, status: ImportItemStatus = ImportItemStatus.Pending) = ImportItemEntity(
        id = nextId++, jobId = 1, sourceUri = "content://sd/$name", sourcePath = "100TEST/$name", fileName = name, destFileName = name,
        mimeType = null, sizeBytes = 1, takenAt = null, status = status,
    )

    @Test
    fun RAW_と_JPG_の組は_1_マスで_絵は_JPG_両方が済んだら色を入れる() {
        val frames = importFrames(
            listOf(
                item("L1.DNG", ImportItemStatus.Done), item("L1.JPG", ImportItemStatus.Done),
                item("L2.DNG", ImportItemStatus.Done), item("L2.JPG"),
                item("L3.DNG"),
            ),
        )
        assertEquals(listOf("L1.JPG", "L2.JPG", "L3.DNG"), frames.map { it.face.fileName })
        assertEquals(listOf(true, false, false), frames.map { it.done })
    }

    @Test
    fun スキップした写真は並べない() {
        assertEquals(1, importFrames(listOf(item("L1.JPG", ImportItemStatus.Skipped), item("L2.JPG"))).size)
    }

    private fun grid(count: Int, height: Float = 560f) = sheetGrid(count, width = 372f, height = height, gap = 3f, minCell = 34f)

    @Test
    fun 少なければ_6_列のまま() {
        assertEquals(SheetGrid(6, 1), grid(3))
        assertEquals(SheetGrid(6, 6), grid(36))
    }

    @Test
    fun 入りきらなければ_全部が入るまで細かくする() {
        val g = grid(80)
        assertTrue(g.columns > 6)
        assertTrue(g.columns * g.rows >= 80)
    }

    @Test
    fun それでも入りきらなければ_いちばん細かい列で_入るだけの行を出す() {
        assertEquals(SheetGrid(10, 15), grid(1000))
        assertEquals(SheetGrid(10, 1), grid(1000, height = 10f))
    }

    @Test
    fun コピー中の行が中ほどに来るように流し_端では止まる() {
        val g = SheetGrid(10, 14)
        assertEquals(0, sheetFirstRow(0, 1000, g))
        assertEquals(0, sheetFirstRow(75, 1000, g))
        assertEquals(43, sheetFirstRow(500, 1000, g))
        assertEquals(86, sheetFirstRow(999, 1000, g))
        // 全部が見えているときは流さない
        assertEquals(0, sheetFirstRow(35, 36, SheetGrid(6, 6)))
    }
}
