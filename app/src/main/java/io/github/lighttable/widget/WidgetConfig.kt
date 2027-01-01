package io.github.lighttable.widget

import android.content.Context
import android.util.SizeF
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 写真を選び直すタイミング（SPEC 4.5） */
@Serializable
enum class WidgetShuffle { Unlock, Hourly, Daily }

/**
 * ウィジェット 1 つの設定（SPEC 4.5）。
 * 写真は、選んだアルバム・タグ・カメラのどれかに入るものを合わせて出す。
 * 前にあった「余白」（margin）は、白い台で固定にしてなくした。古い保存値に残っていても読める（ignoreUnknownKeys）
 */
@Serializable
data class WidgetConfig(
    val albumIds: List<Long> = emptyList(),
    val tagIds: List<Long> = emptyList(),
    /** カメラのタブの鍵（機種の名前） */
    val cameraKeys: List<String> = emptyList(),
    /** 「不明なカメラ」（Exif のない写真） */
    val unknownCamera: Boolean = false,
    /** 正方形（枠いっぱいに切り取る）／アスペクト比（切り取らずに収める） */
    val square: Boolean = false,
    /** 白黒で出す（表示だけ。ファイルは変えない） */
    val monochrome: Boolean = false,
    val shuffle: WidgetShuffle = WidgetShuffle.Unlock,
) {
    val hasSource: Boolean get() = albumIds.isNotEmpty() || tagIds.isNotEmpty() || cameraKeys.isNotEmpty() || unknownCamera

    /** 選んだものの数（アルバム・タグ・カメラを合わせて） */
    val sourceCount: Int get() = albumIds.size + tagIds.size + cameraKeys.size + (if (unknownCamera) 1 else 0)

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(text: String?): WidgetConfig? = text?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

/** ウィジェットごとの設定の置き場（appWidgetId ごと）。端末の中だけの値なので SharedPreferences に置く */
class WidgetStore(context: Context) {
    private val prefs = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    fun get(id: Int): WidgetConfig? = WidgetConfig.decode(prefs.getString(configKey(id), null))

    fun put(id: Int, config: WidgetConfig) = prefs.edit { putString(configKey(id), config.encode()) }

    /**
     * 設定を書き、ファイルに書き終えてから戻る（設定の画面を閉じるとき）。ふつうの [put] は裏で書くので、閉じた直後に
     * アプリが終了させられると、変えた設定が残らず、前の設定のまま選び直されることがあった（D-17）
     */
    fun putNow(id: Int, config: WidgetConfig): Boolean = prefs.edit().putString(configKey(id), config.encode()).commit()

    /** 出した写真の id（新しいものが先）。次に引くとき、なるべく避ける（[WidgetUpdater.RECENT] 枚まで） */
    fun recent(id: Int): List<Long> =
        prefs.getString(recentKey(id), null).orEmpty().split(',').mapNotNull { it.toLongOrNull() }

    fun setRecent(id: Int, photoIds: List<Long>) = prefs.edit { putString(recentKey(id), photoIds.joinToString(",")) }

    /**
     * 写真の入れ物 2 つ（ViewFlipper の 0・1）のうち、いま見えている方と、見えていない方に先に入れてある写真。
     * next が null なら、見えていない方はまだ用意できていない（タップで送る前に入れる）
     */
    fun slots(id: Int): Slots = Slots(
        shown = prefs.getInt(shownSlotKey(id), 0),
        next = prefs.getLong(nextKey(id), -1L).takeIf { it >= 0 },
    )

    fun setSlots(id: Int, slots: Slots) = prefs.edit {
        putInt(shownSlotKey(id), slots.shown)
        if (slots.next == null) remove(nextKey(id)) else putLong(nextKey(id), slots.next)
    }

    data class Slots(val shown: Int, val next: Long?) {
        val hidden: Int get() = 1 - shown
    }

    /** 前に写真を選び直した時刻（ミリ秒）。まだなら null */
    fun lastShuffledAt(id: Int): Long? = prefs.getLong(shuffledKey(id), -1L).takeIf { it >= 0 }

    fun setLastShuffledAt(id: Int, at: Long) = prefs.edit { putLong(shuffledKey(id), at) }

    /** 前に選び直してから、ロックが解けた状態（使っている最中）を見たか（ロック解除のシャッフル。まだ覚えていなければ true） */
    fun seenUnlocked(id: Int): Boolean = prefs.getBoolean(seenKey(id), true)

    fun setSeenUnlocked(id: Int, seen: Boolean) = prefs.edit { putBoolean(seenKey(id), seen) }

    /** ロゴ（写真がないときの表示。タップで設定）を出しているか。原因が直ったら選び直す（設定を閉じたとき、索引の更新のあと） */
    fun showsLogo(id: Int): Boolean = prefs.getBoolean(logoKey(id), false)

    fun setShowsLogo(id: Int, logo: Boolean) = prefs.edit { putBoolean(logoKey(id), logo) }

    /**
     * 前に選び直したときの、ホーム画面の枠の大きさ（dp。縦と横の枠ごと）。まだなら null。
     * 大きさの知らせ（再起動のあとはウィジェットごとに送り直される）が同じ大きさなら、選び直さないために使う（D-18）
     */
    fun frames(id: Int): List<SizeF>? = prefs.getString(framesKey(id), null)?.let { text ->
        runCatching {
            text.split(';').map { part -> part.split('x').let { (w, h) -> SizeF(w.toFloat(), h.toFloat()) } }
        }.getOrNull()
    }

    fun setFrames(id: Int, frames: List<SizeF>) =
        prefs.edit { putString(framesKey(id), frames.joinToString(";") { "${it.width}x${it.height}" }) }

    /** いま置いてある見回りの間隔（分）。0 はまだ置いていない */
    var tickMinutes: Long
        get() = prefs.getLong(TICK_KEY, 0L)
        set(value) = prefs.edit { putLong(TICK_KEY, value) }

    fun remove(id: Int) = prefs.edit {
        remove(configKey(id)).remove(recentKey(id)).remove(shuffledKey(id)).remove(seenKey(id)).remove(shownSlotKey(id)).remove(nextKey(id))
            .remove(logoKey(id)).remove(framesKey(id))
            .remove("shown:$id") // 前の版の「出した 10 枚」（この後始末をいつまで残すかは未定。台帳 D-13）
    }

    /**
     * 置いていないウィジェットのキーをすべて消す（D-7。消す知らせのあとで設定画面が書いたもの、前の版の消し残し）。
     * キーは「名前:id」の形
     */
    fun removeExcept(placed: Set<Int>) {
        val stale = prefs.all.keys.filter { key -> ID_KEY.matchEntire(key)?.groupValues?.get(1)?.toIntOrNull()?.let { it !in placed } == true }
        if (stale.isNotEmpty()) prefs.edit { stale.forEach { remove(it) } }
    }

    private fun configKey(id: Int) = "config:$id"
    private fun recentKey(id: Int) = "recent:$id"
    private fun shownSlotKey(id: Int) = "shownSlot:$id"
    private fun nextKey(id: Int) = "next:$id"
    private fun shuffledKey(id: Int) = "shuffled:$id"
    private fun seenKey(id: Int) = "seenUnlocked:$id"
    private fun logoKey(id: Int) = "logo:$id"
    private fun framesKey(id: Int) = "frames:$id"

    private companion object {
        const val TICK_KEY = "tickMinutes"
        val ID_KEY = Regex("""[A-Za-z]+:(-?\d+)""")
    }
}
