package io.github.lighttable.importer

import io.github.lighttable.data.db.ImportItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportRecoveryTest {

    private val created = 1_000_000_000_000L
    private val after = created / 1000 + 10

    private fun item(name: String, size: Long, lat: Double? = null) = ImportItemEntity(
        id = name.hashCode().toLong(), jobId = 1, sourceUri = "u", sourcePath = "p/$name", fileName = name, destFileName = name,
        mimeType = null, sizeBytes = size, takenAt = null, latitude = lat, longitude = lat,
    )

    @Test
    fun 同じ名前とサイズで仕事のあとに作ったファイルは_済みとして記録する() {
        val p = ImportRecovery.plan(listOf(item("L1.JPG", 100)), listOf(DestFile(5, "l1.jpg", 100, false, after)), created, emptySet())
        assertEquals(listOf(5L), p.finished.map { it.second.mediaStoreId })
        assertTrue(p.discard.isEmpty())
    }

    @Test
    fun 仕事より前からあるファイル_サイズの違うファイル_記録済みのファイルは使わない() {
        val items = listOf(item("L1.JPG", 100))
        assertTrue(ImportRecovery.plan(items, listOf(DestFile(5, "L1.JPG", 100, false, created / 1000 - 3600)), created, emptySet()).finished.isEmpty())
        assertTrue(ImportRecovery.plan(items, listOf(DestFile(5, "L1.JPG", 99, false, after)), created, emptySet()).finished.isEmpty())
        assertTrue(ImportRecovery.plan(items, listOf(DestFile(5, "L1.JPG", 100, false, after)), created, setOf(5L)).finished.isEmpty())
    }

    @Test
    fun 位置を書いたコピーはサイズが違っても拾う() {
        val p = ImportRecovery.plan(listOf(item("L1.JPG", 100, lat = 35.0)), listOf(DestFile(5, "L1.JPG", 96, false, after)), created, emptySet())
        assertEquals(1, p.finished.size)
    }

    @Test
    fun 書きかけは待っている行の名前のものだけ消す() {
        val p = ImportRecovery.plan(
            listOf(item("L1.JPG", 100)),
            listOf(DestFile(5, "L1.JPG", 10, true, after), DestFile(6, "L2.JPG", 10, true, after)),
            created, emptySet(),
        )
        assertEquals(listOf(5L), p.discard)
        assertTrue(p.finished.isEmpty())
    }

    @Test
    fun 同じファイルを_2_つの行に割り当てない() {
        val p = ImportRecovery.plan(listOf(item("L1.JPG", 100), item("l1.jpg", 100)), listOf(DestFile(5, "L1.JPG", 100, false, after)), created, emptySet())
        assertEquals(1, p.finished.size)
    }
}
