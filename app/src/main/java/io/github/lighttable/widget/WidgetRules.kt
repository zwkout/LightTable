package io.github.lighttable.widget

import java.time.Instant
import java.time.ZoneId

/** 見回りのときの画面の状態。interactive は画面がついているか（PowerManager）、locked はロック中か（KeyguardManager） */
data class ScreenState(val interactive: Boolean, val locked: Boolean) {
    /** 使っている最中（画面がついていて、ロックが解けている） */
    val inUse: Boolean get() = interactive && !locked
}

/** 判断の結果。seenUnlocked は、選び直さなかったときに覚えておく値（選び直したら false に戻す） */
data class ShuffleDecision(val reshuffle: Boolean, val seenUnlocked: Boolean)

/**
 * 写真を選び直すかの判断（SPEC 4.5）。見回り（WorkManager の定期の仕事、起こさないアラーム、画面が消えた知らせ）が、
 * ウィジェットごとに呼ぶ。時刻と状態を引数に取るだけの関数にして、単体テストで確かめる。
 */
object ShuffleTiming {
    /** 1 時間ごとの、早めに来た見回りを許す幅（WorkManager の定期の仕事は、少し前後する） */
    const val HOURLY_TOLERANCE_MS = 5 * 60_000L

    private const val HOUR_MS = 60 * 60_000L

    /** ロック解除：ロックが解けたのを見逃していても、前からこれだけたっていれば、ロック中に選び直す（保険） */
    const val UNLOCK_FALLBACK_MS = HOUR_MS

    /** 見回りの間隔（分）。WorkManager の下限は 15 分 */
    const val TICK_UNLOCK_MINUTES = 15L
    const val TICK_DEFAULT_MINUTES = 60L

    /**
     * 選び直すか。lastAt：前に選び直した時刻（まだなら null）。now：いまの時刻。
     * seenUnlocked：前に選び直してから、ロックが解けた状態（使っている最中）を見たか。
     * - ロック解除：Android は、動いていないアプリにロック解除を知らせない。そこで「ロックしているあいだに 1 回だけ選び直しておき、
     *   次に解いたときには新しい写真が出ている」形で近づける。
     *   ・使っている最中（画面がついていて、ロック中でない）→ 選び直さない。seenUnlocked を立てる
     *   ・画面が消えている、またはロック中 → seenUnlocked が立っていれば選び直す。立っていなくても、前から 1 時間たっていれば選び直す
     * - 1 時間ごと：前から 1 時間（数分早くてもよい）
     * - 毎日：前に選び直した日（端末の時刻の日付）と今日が違う
     * まだ選んでいない、または時計が戻った（now が lastAt より前）ときは、選び直して数え直す（ロック解除は、使っている最中を除く）
     */
    fun decide(shuffle: WidgetShuffle, lastAt: Long?, now: Long, screen: ScreenState, seenUnlocked: Boolean, zone: ZoneId): ShuffleDecision {
        if (shuffle == WidgetShuffle.Unlock && screen.inUse) return ShuffleDecision(reshuffle = false, seenUnlocked = true)
        val fresh = lastAt == null || now < lastAt
        val reshuffle = fresh || when (shuffle) {
            WidgetShuffle.Unlock -> seenUnlocked || now - lastAt!! >= UNLOCK_FALLBACK_MS
            WidgetShuffle.Hourly -> now - lastAt!! >= HOUR_MS - HOURLY_TOLERANCE_MS
            WidgetShuffle.Daily -> date(lastAt!!, zone) != date(now, zone)
        }
        return ShuffleDecision(reshuffle, seenUnlocked = if (reshuffle) false else seenUnlocked)
    }

    /** 見回りの間隔：ロック解除のウィジェットが 1 つでもあれば 15 分、なければ 60 分 */
    fun tickMinutes(shuffles: Collection<WidgetShuffle>): Long =
        if (WidgetShuffle.Unlock in shuffles) TICK_UNLOCK_MINUTES else TICK_DEFAULT_MINUTES

    private fun date(at: Long, zone: ZoneId) = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
}
