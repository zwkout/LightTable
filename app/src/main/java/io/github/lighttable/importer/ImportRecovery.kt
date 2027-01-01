package io.github.lighttable.importer

import io.github.lighttable.data.db.ImportItemEntity

/**
 * 取り込みの仕事をやり直すときの照らし合わせ（Android に依存しない）。
 * 前の実行がコピーの途中や、コピーを終えて記録する前に落ちたとき、次のように扱う。
 * - 公開まで終えたファイル：取り込み先にあれば、コピーし直さずに「済み」として記録する（同じ写真が 2 枚にならないように）
 * - 書きかけ（IS_PENDING=1）で残ったファイル：消す（MediaStore が 7 日ほどで消すが、それまで同じ名前が使えない）
 * どちらも、このアプリが作ったファイルで、待っている行（Pending）の取り込み先の名前と同じものだけを対象にする。
 */
object ImportRecovery {

    data class Plan(
        /** 公開まで終えていた行と、そのファイル */
        val finished: List<Pair<ImportItemEntity, DestFile>>,
        /** 消す書きかけのファイル（MediaStore の id） */
        val discard: List<Long>,
    )

    /**
     * @param pending 待っている行（Pending）
     * @param own 取り込み先のフォルダにある、このアプリが作ったファイル
     * @param jobCreatedAt この回（最初の取り込み、または再試行）を始めた時刻（ミリ秒）。これより前からあるファイルは、この回のコピーではない
     * @param claimed すでにほかの行や取り込みの記録が指しているファイル（MediaStore の id）
     */
    fun plan(pending: List<ImportItemEntity>, own: List<DestFile>, jobCreatedAt: Long, claimed: Set<Long>): Plan {
        val names = pending.mapTo(HashSet()) { it.destFileName.lowercase() }
        val discard = own.filter { it.pending && it.name.lowercase() in names }.map { it.mediaStoreId }
        val since = jobCreatedAt / 1000 - CLOCK_SLACK_SEC
        val used = HashSet(claimed)
        val finished = pending.mapNotNull { item ->
            val file = own.firstOrNull { f ->
                !f.pending && f.mediaStoreId !in used && f.addedAt >= since &&
                    f.name.equals(item.destFileName, ignoreCase = true) &&
                    // 位置を書いたコピーはサイズが変わる（SPEC 8.3）
                    (f.sizeBytes == item.sizeBytes || item.latitude != null)
            } ?: return@mapNotNull null
            used += file.mediaStoreId
            item to file
        }
        return Plan(finished, discard)
    }

    /** DATE_ADDED は秒で、端末の時計で付く。仕事の時刻と少しずれても拾えるように */
    private const val CLOCK_SLACK_SEC = 60L
}
