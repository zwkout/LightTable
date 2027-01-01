package io.github.lighttable.importer

import io.github.lighttable.data.media.IndexDiff
import io.github.lighttable.exif.FileKind
import io.github.lighttable.exif.RawPairing

/**
 * 取込済の判定（SPEC 4.2）。Android に依存しない。
 * 次のどちらかに「ファイル名 + サイズ（+ 撮影日時）」が一致すれば取込済とする。
 * - import_history（このアプリで前に取り込んだ記録）
 * - 取り込み先フォルダの既存ファイル（ほかの方法でコピーしたもの）
 * 撮影日時は、両方に値があるときだけ比べる（RAW は読めないことがある。SD の撮影情報はあとから順に読む）。
 * 記録の撮影日時は、取り込んだ時点で撮影情報を読めていなければファイルの更新日時なので、それとも比べる。
 * どちらも、時差の分のずれ（14 時間以内で 15 分の倍数 ±1 秒）は同じとみなす（IndexDiff.sameTakenAt。SPEC 3.3 の付け替えと同じ。A-2、2026-11-27）。
 * 時差のない Exif は端末の時刻帯で読み、SD（FAT）の更新日時も時刻帯を持たないので、取り込んだあとに端末の時刻帯が変わるとずれるため。
 * 記録と照らすとき、撮影日時を比べられなければ（どちらかにない）、取り込んだときの SD のフォルダも同じかを見る（A-11、2026-11-27。
 * 別のフォルダの、同じ名前・同じ大きさの Exif のない動画などを取込済にしないため）。取り込み先のファイルは SD のフォルダを持たないので見ない。
 * 取り込み先から消した写真の記録は、呼び出す側で除く（もう一度取り込めるように）。
 */
object ImportJudge {

    /**
     * 比べるためのファイルの情報。modifiedAt は SD のファイルの更新日時（記録の撮影日時の代わりと比べる）。
     * folder は SD の中のフォルダ（SdFile.folder）。SD のファイルでは RAW+JPG の組をこの中でまとめ、記録では取り込んだときのフォルダ
     * （sourcePath のフォルダ。どちらもツリーのルートからの場所）。取り込み先では使わない
     */
    data class FileInfo(val fileName: String, val sizeBytes: Long, val takenAt: Long?, val modifiedAt: Long? = null, val folder: String = "")

    enum class FileStatus {
        /** まだ取り込んでいない */
        New,

        /** 取り込み済み */
        Imported,

        /** 取り込み先に、同じ名前で中身の違うファイルがある（スキップか両方残すかを選ぶ。ConflictPolicy） */
        Conflict,

        /** v1 では取り込めない形式（CR3 など。MediaStore が受け付けない） */
        Unsupported,
    }

    /** 一覧に出す 1 枚（RAW+JPG は 1 枚）の状態 */
    enum class ShotStatus { New, Imported, Unsupported }

    data class Shot<T>(
        val files: List<T>,
        /** 表示の代表 */
        val primary: T,
        val status: ShotStatus,
        val fileStatus: Map<T, FileStatus>,
    ) {
        /** 取り込むときにコピーするファイル（取込済・対象外を除く） */
        val filesToCopy: List<T> get() = files.filter { fileStatus[it] == FileStatus.New || fileStatus[it] == FileStatus.Conflict }

        /** v1 では取り込めずに SD に残るファイル */
        val leftOnCard: List<T> get() = files.filter { fileStatus[it] == FileStatus.Unsupported }
    }

    /**
     * 記録と取り込み先を、名前で引けるようにしたもの。判定の前に 1 回だけ作る（1 ファイルごとに全件をなめないため。A-7）。
     * 鍵は、名前の大文字小文字を無視した比べ方（equals の ignoreCase）と同じになるようにそろえた形
     */
    class Known(history: List<FileInfo>, destination: List<FileInfo>) {
        internal val history: Map<String, List<FileInfo>> = history.groupBy { nameKey(it.fileName) }
        internal val destination: Map<String, List<FileInfo>> = destination.groupBy { nameKey(it.fileName) }
    }

    fun fileStatus(file: FileInfo, history: List<FileInfo>, destination: List<FileInfo>): FileStatus = fileStatus(file, Known(history, destination))

    fun fileStatus(file: FileInfo, known: Known): FileStatus {
        if (!FileKind.isMediaStoreImportable(file.fileName)) return FileStatus.Unsupported
        val key = nameKey(file.fileName)
        if (known.history[key].orEmpty().any { same(file, it) && ((file.takenAt != null && it.takenAt != null) || file.folder == it.folder) }) return FileStatus.Imported
        val sameName = known.destination[key].orEmpty()
        return when {
            sameName.isEmpty() -> FileStatus.New
            // 更新日時は記録と比べるためのもの。取り込み先の撮影日時は Exif から読んだ値なので、撮影日時どうしだけを比べる（K-1）
            sameName.any { same(file.copy(modifiedAt = null), it) } -> FileStatus.Imported
            else -> FileStatus.Conflict
        }
    }

    private fun same(a: FileInfo, b: FileInfo): Boolean =
        a.fileName.equals(b.fileName, ignoreCase = true) &&
            a.sizeBytes == b.sizeBytes &&
            (a.takenAt == null || b.takenAt == null || sameTime(a.takenAt, b.takenAt) || sameTime(a.modifiedAt, b.takenAt))

    private fun sameTime(a: Long?, b: Long): Boolean = a != null && IndexDiff.sameTakenAt(a, b)

    /** 名前の鍵。equals(ignoreCase = true) と同じく、1 文字ずつ大文字にしてから小文字にしてそろえる（String.equalsIgnoreCase の比べ方） */
    private fun nameKey(name: String): String = String(CharArray(name.length) { name[it].uppercaseChar().lowercaseChar() })

    /**
     * SD 上のファイルを RAW+JPG の組にまとめ、それぞれの状態を決める。
     * 組の状態：取り込めるファイルがすべて取込済なら Imported、取り込めるファイルが 1 つもなければ Unsupported。
     */
    fun <T> judge(
        files: List<T>,
        info: (T) -> FileInfo,
        history: List<FileInfo>,
        destination: List<FileInfo>,
    ): List<Shot<T>> {
        val known = Known(history, destination)
        return judge(files, info) { known }
    }

    /** [judge] の、ファイルごとに照らす先（記録と取り込み先）が違う形。機種ごとに取り込み先を分けるときに使う */
    fun <T> judge(files: List<T>, info: (T) -> FileInfo, known: (T) -> Known): List<Shot<T>> {
        val pairs = RawPairing.pair(files.map { f -> info(f).let { RawPairing.Item(f, it.fileName, FileKind.of(it.fileName), it.folder) } })
        val seen = HashSet<T>()
        val shots = ArrayList<Shot<T>>()
        for (f in files) {
            if (!seen.add(f)) continue
            val members = pairs.getValue(f).members
            seen.addAll(members)
            val primary = members.first { pairs.getValue(it).isPrimary }
            val statuses = members.associateWith { fileStatus(info(it), known(it)) }
            val importable = statuses.filterValues { it != FileStatus.Unsupported }
            val status = when {
                importable.isEmpty() -> ShotStatus.Unsupported
                importable.values.all { it == FileStatus.Imported } -> ShotStatus.Imported
                else -> ShotStatus.New
            }
            shots += Shot(members, primary, status, statuses)
        }
        return shots
    }
}
