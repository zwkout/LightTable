package io.github.lighttable.edit

import io.github.lighttable.data.media.ImageFolders

/**
 * 編集の書き出し先のフォルダ（SPEC 4.3.3。C-6）。
 * MediaStore は画像を DCIM と Pictures の中にしか入れられない（ほかの場所は `Primary directory ... not allowed` で断られる）。
 * そこで、元のフォルダが DCIM・Pictures の外なら、先頭のディレクトリを Pictures に替えた同じ名前のフォルダに書き出す
 * （`Download/LtC6/` → `Pictures/LtC6/`、先頭のディレクトリの直下の `Download/` → `Pictures/Download/`）。
 * 2026-12-02 に利用者が決めた。DCIM・Pictures の中は元と同じフォルダ
 */
object EditDestination {

    private const val PICTURES = "Pictures"

    /** 元のフォルダ（RELATIVE_PATH）→ 書き出し先のフォルダ（末尾に / が付く） */
    fun folderFor(relativePath: String): String {
        val path = relativePath.trimEnd('/') + "/"
        if (ImageFolders.accepts(path)) return path
        val top = path.substringBefore('/')
        val rest = path.substringAfter('/')
        return when {
            top.isEmpty() -> "$PICTURES/"
            rest.isEmpty() -> "$PICTURES/$top/"
            else -> "$PICTURES/$rest"
        }
    }
}
