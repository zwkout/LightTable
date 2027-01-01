package io.github.lighttable.importer

import io.github.lighttable.data.repo.RawJpgMode
import io.github.lighttable.exif.FileKind
import io.github.lighttable.exif.RawPairing
import io.github.lighttable.importer.ImportJudge.FileStatus
import io.github.lighttable.importer.ImportJudge.Shot
import io.github.lighttable.importer.ImportJudge.ShotStatus

/** 同じ名前のファイルが取り込み先にあるときの扱い（SPEC 4.2） */
enum class ConflictPolicy { Skip, KeepBoth }

/**
 * 取り込みの計画（Android に依存しない）。選んだ写真から、コピーするファイルと、取り込み先での名前を決める。
 * - RAW+JPG の扱い：両方／JPG のみ（RAW だけの写真は RAW を取り込む）／RAW のみ（JPG だけの写真は JPG を取り込む）
 * - 同じ名前：スキップなら組ごと飛ばす。両方残すなら「名前_2」のように番号を付け、組の全員に同じ番号を付ける
 * - SD の中で同じ名前が重なったとき（連番が一周した、フォルダが分かれている）も、番号を付けて両方取り込む
 */
object ImportPlanner {

    /** albumId は入れるアルバム（計画を取り込み先ごとに立てたあとで入れる。importPlan） */
    data class Copy<T>(val file: T, val destName: String, val albumId: Long? = null)

    data class Plan<T>(
        val copies: List<Copy<T>>,
        /** v1 では取り込めず SD に残るファイル（CR3 など） */
        val leftOnCard: List<T>,
    )

    /**
     * その写真で、取り込み方が入れるファイル（取込済かどうかは問わない。対象外は除く）。
     * 両方：取り込めるファイルすべて。JPG のみ：JPG・HEIF があればそれ以外の RAW を除く。RAW のみ：取り込める RAW があれば RAW だけ。
     * 片方しかない写真は、そのファイルを入れる（RAW だけの写真を JPG のみで取り込むと RAW、CR3 と JPG の組を RAW のみで取り込むと JPG）
     */
    fun <T> wantedFiles(shot: Shot<T>, mode: RawJpgMode, name: (T) -> String): List<T> {
        val importable = shot.files.filter { shot.fileStatus[it] != FileStatus.Unsupported }
        val kinds = shot.files.associateWith { FileKind.of(name(it)) }
        val hasRaw = importable.any { kinds[it] == FileKind.RAW }
        val hasStill = shot.files.any { kinds[it] == FileKind.JPEG || kinds[it] == FileKind.HEIF }
        return when (mode) {
            RawJpgMode.Both -> importable
            RawJpgMode.JpgOnly -> if (hasStill) importable.filter { kinds[it] != FileKind.RAW } else importable
            RawJpgMode.RawOnly -> if (hasRaw) importable.filter { kinds[it] == FileKind.RAW } else importable
        }
    }

    /** その写真でコピーするファイル（取り込み方が入れるファイルのうち、まだ取り込んでいないもの） */
    fun <T> filesFor(shot: Shot<T>, mode: RawJpgMode, name: (T) -> String): List<T> {
        val copy = shot.filesToCopy.toSet()
        return wantedFiles(shot, mode, name).filter { it in copy }
    }

    /**
     * いまの取り込み方でコピーするファイルに、取り込み先の同じ名前（中身の違うファイル）と重なるものがあるか。
     * 「JPG のみ」で、取り込み先に同じ名前の DNG だけがある写真は重ならない（DNG は入れないため。F-7）
     */
    fun <T> hasConflict(shot: Shot<T>, mode: RawJpgMode, name: (T) -> String): Boolean =
        filesFor(shot, mode, name).any { shot.fileStatus[it] == FileStatus.Conflict }

    /** 同じ名前の確認に出す枚数。計画でスキップの対象になる写真と同じ条件で数える */
    fun <T> conflicts(shots: List<Shot<T>>, mode: RawJpgMode, name: (T) -> String): Int =
        shots.count { hasConflict(it, mode, name) }

    /**
     * 取り込み方に合わせた写真の状態。取り込み方が入れるファイルがすべて取込済なら取込済（SPEC 4.2）。
     * RAW のみで DNG を取り込んだ写真は、JPG が SD に残っていても取込済になる。両方に戻すと、JPG の分が新規に戻る
     */
    fun <T> withMode(shot: Shot<T>, mode: RawJpgMode, name: (T) -> String): Shot<T> {
        if (shot.status == ShotStatus.Unsupported) return shot
        val wanted = wantedFiles(shot, mode, name)
        val status = if (wanted.isNotEmpty() && wanted.all { shot.fileStatus[it] == FileStatus.Imported }) ShotStatus.Imported else ShotStatus.New
        return if (status == shot.status) shot else shot.copy(status = status)
    }

    fun <T> plan(
        shots: List<Shot<T>>,
        mode: RawJpgMode,
        policy: ConflictPolicy,
        /** 取り込み先にすでにあるファイル名 */
        existingNames: Collection<String>,
        name: (T) -> String,
    ): Plan<T> {
        val taken = existingNames.mapTo(HashSet()) { it.lowercase() }
        val copies = ArrayList<Copy<T>>()
        val left = ArrayList<T>()
        for (shot in shots) {
            left += shot.leftOnCard
            val files = filesFor(shot, mode, name)
            if (files.isEmpty()) continue
            val clash = files.any { name(it).lowercase() in taken }
            if (clash && hasConflict(shot, mode, name) && policy == ConflictPolicy.Skip) continue
            val names = if (!clash) files.map(name) else numbered(files.map(name), taken)
            files.zip(names).forEach { (f, n) ->
                copies += Copy(f, n)
                taken += n.lowercase()
            }
        }
        return Plan(copies, left)
    }

    /** 組の全員に同じ番号を付けた名前（L1004120.DNG → L1004120_2.DNG）。空いている最小の番号を使う */
    internal fun numbered(names: List<String>, taken: Set<String>): List<String> {
        var n = 2
        while (true) {
            val candidate = names.map { withSuffix(it, n) }
            if (candidate.none { it.lowercase() in taken }) return candidate
            n++
        }
    }

    private fun withSuffix(name: String, n: Int): String {
        val dot = name.lastIndexOf('.')
        return if (dot <= 0) "${name}_$n" else "${name.substring(0, dot)}_$n${name.substring(dot)}"
    }

    /** 「DNG+JPG」 */
    fun <T> formatLabel(copies: List<Copy<T>>): String = RawPairing.formatLabel(copies.map { it.destName })

    /** SD に残るファイルの形式（「CR3・MOV」。拡張子を大文字にして、出てきた順に 1 つずつ） */
    fun leftLabel(names: List<String>): String = names.map { FileKind.extensionOf(it).uppercase() }.distinct().joinToString("・")
}
