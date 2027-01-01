package io.github.lighttable.manage

/**
 * 写真一覧の操作（アルバムに移す、位置を付ける）の通知を、短い作業では出さない決め方（2026-12-08 に利用者が決めた。棚卸し G-20）。
 * 始めてから [QUIET_MS] を超えて続く作業だけ、進み具合を出し、終わったら完了の通知を出す。それより早く終われば、どちらも出さない。
 * 一度進み具合を出したら、そのあとは出し続け、完了も出す（出した進み具合が黙って消えないように）。
 * 時刻は SystemClock.elapsedRealtime など、戻らない時計のミリ秒。Android に依らない。別のスレッドから呼んでよい
 */
class QuietNotice(private val startedAt: Long) {
    private var shown = false

    /** 進み具合を出してよいか（now に出すなら true。true を返したら、そのあとはいつも true） */
    @Synchronized
    fun progress(now: Long): Boolean {
        if (!shown && now - startedAt > QUIET_MS) shown = true
        return shown
    }

    /** 終わったときに、完了の通知を出すか */
    @Synchronized
    fun finished(now: Long): Boolean = shown || now - startedAt > QUIET_MS

    companion object {
        /** これより早く終わる作業は、通知を出さない */
        const val QUIET_MS = 3_000L
    }
}
