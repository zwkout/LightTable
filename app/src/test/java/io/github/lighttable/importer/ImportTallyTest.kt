package io.github.lighttable.importer

import io.github.lighttable.data.db.ImportItemEntity
import io.github.lighttable.data.db.ImportItemStatus
import org.junit.Assert.assertEquals
import org.junit.Test

/** 進捗・完了の画面に出す数（RAW+JPG は 1 枚と数える） */
class ImportTallyTest {

    private fun item(name: String, status: ImportItemStatus, dir: String = "DCIM/100TEST") = ImportItemEntity(
        jobId = 1, sourceUri = "content://sd/$name", sourcePath = "$dir/$name", fileName = name, destFileName = name,
        mimeType = null, sizeBytes = 1, takenAt = null, status = status,
    )

    @Test
    fun 取り込んだ写真を_組を_1_枚として数える() {
        val t = ImportTally.of(
            listOf(
                item("A.DNG", ImportItemStatus.Done), item("A.JPG", ImportItemStatus.Done),
                // 組の途中で中止した：JPG だけ済んで、RAW が残った
                item("B.JPG", ImportItemStatus.Done), item("B.DNG", ImportItemStatus.Pending),
                item("C.JPG", ImportItemStatus.Pending),
                item("D.JPG", ImportItemStatus.Failed),
                item("E.JPG", ImportItemStatus.Skipped),
            ),
        )
        assertEquals("済んだファイルがある写真", 2, t.imported)
        assertEquals(1, t.failedFiles)
        assertEquals("スキップしたものは入れない", 4, t.total)
        assertEquals("組の片方だけ済んだ写真は数えない", 1, t.complete)
    }

    @Test
    fun 選んだフォルダの直下の組も_1_枚と数える() {
        // 取り込み元に写真のフォルダそのもの（DCIM/100NCZ_6 など）を選ぶと、場所にフォルダの部分がない。
        // フォルダの部分にファイル名が入り、NEF+JPG の 10 組が完了の通知で「20 枚」と出ていた（J-18）
        val t = ImportTally.of(
            listOf(item("DSC_1.NEF", ImportItemStatus.Done, ""), item("DSC_1.JPG", ImportItemStatus.Done, "")).map { it.copy(sourcePath = it.fileName) },
        )
        assertEquals(1, t.imported)
    }

    @Test
    fun 同じ名前でも別のフォルダの写真は別に数える() {
        val t = ImportTally.of(listOf(item("A.JPG", ImportItemStatus.Done, "DCIM/100A"), item("A.JPG", ImportItemStatus.Done, "DCIM/101A")))
        assertEquals(2, t.imported)
    }

    /** F-16：「n 枚に位置を付けました」も、組を 1 枚として、取り込んだ枚数と同じ数え方で数える */
    @Test
    fun 位置を付けた写真を_組を_1_枚として数える() {
        val t = ImportTally.of(
            listOf(
                item("A.DNG", ImportItemStatus.Done).copy(geoWritten = true), item("A.JPG", ImportItemStatus.Done).copy(geoWritten = true),
                // 組の片方だけ書けた
                item("B.DNG", ImportItemStatus.Done), item("B.JPG", ImportItemStatus.Done).copy(geoWritten = true),
                item("C.JPG", ImportItemStatus.Done),
            ),
        )
        assertEquals(2, t.located)
    }
}
