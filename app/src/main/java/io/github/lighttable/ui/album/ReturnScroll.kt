package io.github.lighttable.ui.album

/**
 * ビューアから戻ったときの、一覧の戻り先（ビューアで最後に見ていた写真）。一覧の画面ごとに 1 つ持ち、1 回だけ使う。
 * 戻ったあとに一覧の中身が変わったり（移動・ゴミ箱・Exif の読み取り・タグの付け外し）、グリッドとギャラリーを切り替えたりしても、
 * 前に見ていた写真の位置へ飛んで戻らないように（棚卸し G-3）。グリッドとギャラリーのうち、戻ったときに出ているほうが使う
 * （ギャラリーも 2026-12-09 から。前はグリッドだけで、ギャラリーではビューアで進めた写真の位置へ戻らなかった）
 */
class ReturnScroll internal constructor(private var target: Long?) {

    /**
     * 戻り先がいま見えている範囲 [visible]（グリッドの位置）の外なら、その位置を返す。見えている・一覧にない・もう使ったときは null。
     * どの場合も、これで済ませる（次からは null）
     */
    fun take(sections: List<PhotoSection>, visible: IntRange): Int? = take(visible) { gridIndexOf(sections, it) }

    /** [take] の、一覧の位置の引き方を渡す形（ギャラリーは写真の段の位置） */
    fun take(visible: IntRange, indexOf: (Long) -> Int?): Int? {
        val id = target ?: return null
        target = null
        val index = indexOf(id) ?: return null
        return index.takeIf { it !in visible }
    }
}

/** グリッドの中での写真の位置（日付の見出しも 1 つと数える） */
internal fun gridIndexOf(sections: List<PhotoSection>, photoId: Long): Int? {
    var index = 0
    sections.forEach { s ->
        index++
        s.photos.forEach { p ->
            if (p.id == photoId) return index
            index++
        }
    }
    return null
}
