package io.github.lighttable.exif

import java.time.Instant
import java.time.ZoneId

/**
 * 別のフォルダにある同じショットの写真（Lightroom などで現像して書き出した JPEG と元の写真）を束ねる判定（SPEC 3.4 の段階 2）。
 * Android に依存しない（単体テストできる）。
 * 現像の書き出しには、撮影日時（DateTimeOriginal）・機種（Make・Model）・ImageUniqueID が元と同じ値で残る（SPEC 11 章）。
 * 迷うときは束ねない（連写などの別の写真を 1 枚にしないため）。
 * 同じアルバムには、元の名前（originName）が同じものだけを一緒に入れる。同じ写真を 2 回書き出すと、Lightroom は同じフォルダに
 * `L1.jpg`・`L1 (1).jpg` と書き出す（元の名前はどちらも `L1`）。名前の違う同じ秒の写真は連写とみなして束ねない。
 */
object ShotLinking {

    /** 束ねる候補の 1 枚。組（RAW+JPG）は代表だけを渡す */
    data class Item(
        val id: Long,
        val albumId: Long,
        val cameraKey: String,
        /** カメラの時計の日時（Exif の撮影日時そのもの。時差なし）を UTC とみなしたミリ秒（PhotoEntity.takenClock） */
        val clock: Long,
        /** 撮影日時（UTC のミリ秒）。表紙の順（作られた日時がないとき）に使う */
        val takenAt: Long?,
        val imageUniqueId: String?,
        /** MediaStore の DATE_MODIFIED（秒） */
        val dateModified: Long,
        val isRaw: Boolean,
        /** ファイル名（組の代表の名前） */
        val fileName: String,
        /** 現像の元のファイル名（XMP の crs:RawFileName）。現像の書き出しでなければ null */
        val sourceName: String? = null,
        /** 作られた日時（Exif の DateTime。UTC のミリ秒）。なければ null */
        val madeAt: Long? = null,
        /** ショットの表紙に固定した時刻（ビューアの版の長押し）。固定していなければ null */
        val pinnedAt: Long? = null,
    ) {
        /** 元の名前（originName） */
        val origin: String get() = originName(fileName, sourceName)
    }

    data class Result(val shotKey: String?, val isPrimary: Boolean)

    private val single = Result(null, true)

    /** 写真の id → ショットの鍵と表紙か。束ねない写真は (null, true) */
    fun link(items: List<Item>): Map<Long, Result> {
        val out = HashMap<Long, Result>(items.size)
        items.forEach { out[it.id] = single }
        items.groupBy { it.cameraKey to clockSeconds(it) }.forEach { (key, group) ->
            if (group.size < 2) return@forEach
            val (cameraKey, seconds) = key
            val shots: List<Pair<String?, List<Item>>> = if (group.all { it.imageUniqueId != null }) {
                // 全員が ImageUniqueID を持つ：値ごとに分け、2 枚以上で、アルバムごとに元の名前がそろうものを束ねる
                group.groupBy { it.imageUniqueId }.toList().filter { (_, g) -> g.size >= 2 && sameOriginPerAlbum(g) }
            } else {
                // 持たないものがある：持っている値がすべて同じで、アルバムごとに元の名前がそろうときだけ、全体を束ねる
                val ids = group.mapNotNull { it.imageUniqueId }.toSet()
                if (ids.size <= 1 && sameOriginPerAlbum(group)) listOf(ids.firstOrNull() to group) else emptyList()
            }
            for ((uniqueId, members) in shots) {
                val shotKey = "$cameraKey@$seconds#${uniqueId.orEmpty()}"
                // 表紙：固定した候補があればそれ（2 つあれば後から固定したもの）、なければ作られた日時の新しいもの
                val primary = members.filter { it.pinnedAt != null }.maxByOrNull { it.pinnedAt!! } ?: members.maxWith(coverOrder)
                members.forEach { out[it.id] = Result(shotKey, it.id == primary.id) }
            }
        }
        return out
    }

    /**
     * カメラの時計の秒（時計に出ていた日時）。元の写真に時差がなく、書き出しにだけある場合でも同じ値になる。
     * 索引のときに Exif から読んだ時計の日時を使うので、端末の時刻帯が変わっても変わらない（E-3。前は、時差のない写真の撮影日時を
     * 今の端末の時刻帯で時計に戻していて、旅行などで時刻帯が変わると元と書き出しが 2 枚に分かれ、束ね直すたびに全行を書き換えていた）
     */
    fun clockSeconds(item: Item): Long = Math.floorDiv(item.clock, 1000L)

    /**
     * 撮影日時と時差から求めた時計の日時（ミリ秒。clock と同じ形）。時差がなければ zone で戻す。
     * 時計の日時を持つ前の DB（版 9 まで）を移すときだけ使う。Exif を読み直すと、Exif の値に置き換わる
     */
    fun clockOf(takenAt: Long, offsetMinutes: Int?, zone: ZoneId): Long {
        val offset = offsetMinutes ?: (zone.rules.getOffset(Instant.ofEpochMilli(takenAt)).totalSeconds / 60)
        return takenAt + offset * 60_000L
    }

    /**
     * 元の名前：現像の書き出しは元のファイル名（crs:RawFileName）、そうでなければ自分のファイル名の、拡張子とアプリの編集の接尾辞
     * （`_edit`・`_edit2` …）を除いた小文字。`L1005562 (1).jpg`（元は `L1005562.DNG`）→ `l1005562`
     */
    fun originName(fileName: String, sourceName: String?): String = RawPairing.originalBase(sourceName ?: fileName)

    /**
     * アルバムごとに、そのアルバムにある写真の元の名前がすべて同じか（別のアルバムどうしは問わない）。
     * 同じアルバムの同じ秒で名前が違えば連写とみなす。同じ元からの再書き出しは束ねてよい
     */
    private fun sameOriginPerAlbum(items: List<Item>): Boolean =
        items.groupBy { it.albumId }.values.all { g -> g.map { it.origin }.toSet().size == 1 }

    /**
     * 作られた日時（UTC のミリ秒）：Exif の DateTime → 撮影日時 → 更新日時（秒をミリ秒に）の順。
     * 現像の書き出しの DateTime は書き出した日時。位置を書いても DateTime は変わらないので、更新日時と違って表紙が動かない
     */
    fun madeTime(madeAt: Long?, takenAt: Long?, dateModified: Long): Long = madeAt ?: takenAt ?: (dateModified * 1000)

    /** 表紙の順（固定がないとき）：作られた日時の新しいもの（現像の書き出しは元より後にできる）、RAW でないもの、id の大きいもの */
    private val coverOrder = compareBy<Item> { madeTime(it.madeAt, it.takenAt, it.dateModified) }.thenBy { !it.isRaw }.thenBy { it.id }
}
