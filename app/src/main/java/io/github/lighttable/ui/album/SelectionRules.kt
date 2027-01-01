package io.github.lighttable.ui.album

import io.github.lighttable.data.db.PhotoEntity

/**
 * 選択中に一覧から外れた写真を、同じショット（なければ同じ組）の新しい表紙に付け替える（棚卸し G-1。2026-12-07 に利用者が決めた）。
 * 索引の更新で表紙が替わると（同じショットに新しい版が増えたなど）、前の表紙は一覧から外れる。チェックは同じタイルに残し、
 * 操作は新しい表紙の組に効かせる。rows は一覧から外れた写真の今の行（id → 行。なければ消えた）。
 * 行がない・消えた印がある写真、一覧に同じショット・組の写真がない（タグを外した、よそで消された）写真は、今までどおり外す。
 * 一覧に同じ鍵の写真が 2 枚以上あるときも、どちらとも決めずに外す。変わらなければ同じものを返す。null（選択モードでない）は null のまま
 */
internal fun remapSelection(selection: Set<Long>?, shown: List<PhotoEntity>, rows: Map<Long, PhotoEntity>): Set<Long>? {
    if (selection.isNullOrEmpty()) return selection
    val ids = shown.mapTo(HashSet()) { it.id }
    if (selection.all { it in ids }) return selection
    fun unique(key: (PhotoEntity) -> String?): Map<String, Long> =
        shown.filter { key(it) != null }.groupBy { key(it)!! }.filterValues { it.size == 1 }.mapValues { it.value.single().id }
    val byShot = unique { it.shotKey }
    val byPair = unique { it.pairKey }
    val out = LinkedHashSet<Long>()
    for (id in selection) {
        if (id in ids) {
            out += id
            continue
        }
        val row = rows[id]?.takeIf { it.missingSince == null } ?: continue
        (row.shotKey?.let(byShot::get) ?: row.pairKey?.let(byPair::get))?.let { out += it }
    }
    return out
}

/**
 * 共有で一度に渡せる写真の数（棚卸し G-5。2026-12-07 に利用者が決めた。Nothing の標準ギャラリーにならう）。
 * 約 3,000 枚で共有の受け渡しが大きすぎて落ち、2,000 枚でも共有先が出なかった
 */
internal const val SHARE_MAX_PHOTOS = 300

/** 削除・アルバムに移すで一度に選べる写真の数（RAW+JPG の組でも [REQUEST_MAX_FILES] に収まる。G-5） */
internal const val BULK_MAX_PHOTOS = 1_000

/** 端末の確認（createTrashRequest・createWriteRequest）1 回に渡せるファイルの数。超えると落ちる（Android の上限。G-5） */
internal const val REQUEST_MAX_FILES = 2_000

/** 共有を押せるか：選んだ写真が 1 枚以上、[SHARE_MAX_PHOTOS] 枚まで。超えたら灰色にし、押すと上限を知らせる */
internal fun canShare(photos: Int): Boolean = photos in 1..SHARE_MAX_PHOTOS

/**
 * 削除・アルバムに移すを押せるか：選んだ写真が 1 枚以上 [BULK_MAX_PHOTOS] 枚まで、組のファイルが [REQUEST_MAX_FILES] まで。
 * files はまだ数えていなければ null（枚数だけで決め、押したときにもう一度確かめる）
 */
internal fun canSendAtOnce(photos: Int, files: Int?): Boolean =
    photos in 1..BULK_MAX_PHOTOS && (files == null || files <= REQUEST_MAX_FILES)

/**
 * 位置を付けるを押せるか：削除・アルバムに移すと同じ（[canSendAtOnce]）。ほかのアプリの写真は書く前に端末の確認（createWriteRequest）を
 * 通り、1 回 [REQUEST_MAX_FILES] 件までのため。超えたら灰色にし、押すと上限を知らせる（2026-12-08、2026-12-29 に利用者が決めた。G-19）
 */
internal fun canAddLocation(photos: Int, files: Int?): Boolean = canSendAtOnce(photos, files)

/** 選び替えてから組のファイルを数え始めるまで（なぞって選ぶあいだに数え直さない） */
internal const val FILE_COUNT_DELAY_MS = 300L
