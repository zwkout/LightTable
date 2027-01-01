package io.github.lighttable.ui.viewer

import io.github.lighttable.exif.FileKind
import io.github.lighttable.exif.RawPairing

/**
 * 組の写真を削除するときのシートの行（SPEC 4.3.2）。1 ファイルだけの写真は行を作らない（すぐ端末の確認ダイアログへ）。
 * - RAW+JPG の組：「RAW と JPG」「JPG だけ」「RAW だけ」
 * - 編集の書き出しがある組：「すべて」「編集済みだけ」「元の写真だけ」（2026-11-03 にユーザーが決めた）
 */
object DeleteChoices {

    enum class Kind { RawAndOther, OtherOnly, RawOnly, All, EditsOnly, OriginalsOnly }

    data class Choice<T>(val kind: Kind, val files: List<T>)

    fun <T> of(members: List<T>, fileName: (T) -> String, fileKind: (T) -> FileKind): List<Choice<T>> {
        if (members.size <= 1) return emptyList()
        val edits = members.filter { RawPairing.editNumber(fileName(it)) != null }
        val originals = members - edits.toSet()
        if (edits.isNotEmpty() && originals.isNotEmpty()) {
            return listOf(Choice(Kind.All, members), Choice(Kind.EditsOnly, edits), Choice(Kind.OriginalsOnly, originals))
        }
        val raws = members.filter { fileKind(it) == FileKind.RAW }
        val others = members - raws.toSet()
        if (raws.isNotEmpty() && others.isNotEmpty()) {
            return listOf(Choice(Kind.RawAndOther, members), Choice(Kind.OtherOnly, others), Choice(Kind.RawOnly, raws))
        }
        return listOf(Choice(Kind.All, members))
    }
}
