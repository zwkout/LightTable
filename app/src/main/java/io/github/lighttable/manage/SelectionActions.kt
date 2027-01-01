package io.github.lighttable.manage

import io.github.lighttable.exif.FileKind

/**
 * 複数選択の操作（SPEC 4.3.5）のうち、画面にも MediaStore にも依らない決まりごと。
 */
object SelectionActions {

    /**
     * アルバムに移すときに、移し先で名前が重なったら「両方残す」で付ける名前。組の全員に同じ番号を付ける
     * （L1.DNG・L1.JPG → L1_2.DNG・L1_2.JPG）。編集の書き出しは、番号を `_edit` の前に入れて組のままにする（L1_edit.JPG → L1_2_edit.JPG）。
     * 空いている最小の番号（2 から）を使う。
     */
    fun numbered(names: List<String>, taken: Set<String>): List<String> {
        var n = 2
        while (true) {
            val candidate = names.map { withNumber(it, n) }
            if (candidate.none { it.lowercase() in taken }) return candidate
            n++
        }
    }

    private fun withNumber(name: String, n: Int): String {
        val dot = name.lastIndexOf('.')
        val stem = if (dot <= 0) name else name.substring(0, dot)
        val ext = if (dot <= 0) "" else name.substring(dot)
        val edit = EDIT_SUFFIX.find(stem)
        return if (edit != null) "${stem.substring(0, edit.range.first)}_$n${edit.value}$ext" else "${stem}_$n$ext"
    }

    private val EDIT_SUFFIX = Regex("_edit\\d*$", RegexOption.IGNORE_CASE)

    enum class DeleteKind { All, JpgOnly, RawOnly }

    data class DeleteChoice<T>(val kind: DeleteKind, val files: List<T>)

    /**
     * 選んだ写真をゴミ箱に移すときのシートの行。組（2 ファイル以上の写真）が 1 つもなければ行を作らない（すぐ端末の確認へ）。
     * - すべて：選んだ写真のファイルをすべて（編集済みも）
     * - JPG だけ：RAW 以外の写真（カメラ JPEG・編集済み）。JPG だけの写真はそのまま消え、動画は残す（K-3）
     * - RAW だけ：RAW。RAW のない写真は何もしない
     * RAW が 1 つもなければ、選び分けるものがないので「すべて」だけにする（K-3）。0 ファイルになる行は出さない。
     */
    fun <T> deleteChoices(groups: List<List<T>>, kind: (T) -> FileKind): List<DeleteChoice<T>> {
        if (groups.none { it.size > 1 }) return emptyList()
        val all = groups.flatten()
        val raws = all.filter { kind(it) == FileKind.RAW }
        if (raws.isEmpty()) return listOf(DeleteChoice(DeleteKind.All, all))
        return listOf(
            DeleteChoice(DeleteKind.All, all),
            DeleteChoice(DeleteKind.JpgOnly, all.filter { kind(it) != FileKind.RAW && kind(it) != FileKind.VIDEO }),
            DeleteChoice(DeleteKind.RawOnly, raws),
        ).filter { it.files.isNotEmpty() }
    }
}
