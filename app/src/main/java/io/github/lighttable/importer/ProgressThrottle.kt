package io.github.lighttable.importer

/**
 * 取り込み中の通知を出し直すかを決める。1 枚ごとに出し直すと、小さい写真が速く進むときに通知の更新の上限を超えて落とされるので、
 * 前に出してから [intervalMs] たってからにする（速いときは数枚ごと、遅いときは 1 枚ごとになる）。
 * 最初と、全部済んだときはすぐ出す。済んだ数が変わっていなければ出さない（失敗した 1 枚など）
 */
class ProgressThrottle(private val intervalMs: Long = 1_000) {
    private var lastDone = -1
    private var lastAt = 0L

    fun shouldNotify(done: Int, total: Int, now: Long): Boolean {
        if (done == lastDone) return false
        val due = lastDone < 0 || done >= total || now - lastAt >= intervalMs
        if (due) {
            lastDone = done
            lastAt = now
        }
        return due
    }
}
