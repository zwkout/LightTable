package io.github.lighttable.importer

import io.github.lighttable.data.db.ImportItemEntity
import io.github.lighttable.data.db.ImportItemStatus
import io.github.lighttable.exif.RawPairing

/**
 * 取り込むファイルを写真（RAW+JPG の組）ごとにまとめる。スキップしたものは入れない。
 * 組は名前とフォルダで分ける。選んだフォルダの直下のファイルは、場所にフォルダの部分がない（空のフォルダとして数える。J-18）
 */
internal fun importShots(items: List<ImportItemEntity>): List<List<ImportItemEntity>> =
    items.filter { it.status != ImportItemStatus.Skipped }
        .groupBy { RawPairing.baseName(it.fileName) to it.sourcePath.substringBeforeLast('/', "") }
        .values.toList()

/**
 * 進捗・完了の画面に出す数。写真は RAW+JPG の組を 1 枚と数える（同じフォルダで、拡張子を除いた名前が同じもの）。
 * @param imported 済んだファイルがある写真（「n 枚を取り込みました」）
 * @param failedFiles 失敗したファイル
 * @param total 選んだ写真（スキップしたものは入れない）
 * @param complete 組のファイルがすべて済んだ写真（途中で失敗したときの「n 枚のうち m 枚」の m。片方だけ失敗した組は数えない）
 * @param located 位置を書けたファイルがある写真（「n 枚に位置を付けました」。imported と同じ数え方。F-16）
 */
data class ImportTally(val imported: Int, val failedFiles: Int, val located: Int = 0, val total: Int = imported, val complete: Int = imported) {
    companion object {
        fun of(items: List<ImportItemEntity>): ImportTally {
            val shots = importShots(items)
            return ImportTally(
                imported = shots.count { s -> s.any { it.status == ImportItemStatus.Done } },
                failedFiles = items.count { it.status == ImportItemStatus.Failed },
                located = shots.count { s -> s.any { it.geoWritten } },
                total = shots.size,
                complete = shots.count { s -> s.all { it.status == ImportItemStatus.Done } },
            )
        }
    }
}
