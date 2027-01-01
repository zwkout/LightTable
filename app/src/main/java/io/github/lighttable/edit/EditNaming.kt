package io.github.lighttable.edit

import io.github.lighttable.exif.RawPairing

/**
 * 編集の書き出しの名前（SPEC 4.3.3）。元の名前＋`_edit`（重なれば `_edit2` …）。
 * 拡張子は JPEG で、大文字・小文字は元のファイルに合わせる（`L1004124.DNG` → `L1004124_edit.JPG`、`img_1.heic` → `img_1_edit.jpg`）。
 */
object EditNaming {

    fun next(sourceFileName: String, existing: Collection<String>): String {
        val stem = sourceFileName.substringBeforeLast('.', sourceFileName)
        val base = RawPairing.stripEdit(stem)
        val ext = sourceFileName.substringAfterLast('.', "")
        val jpg = if (ext.isNotEmpty() && ext == ext.lowercase()) "jpg" else "JPG"
        val taken = existing.map { it.lowercase() }.toSet()
        var n = 1
        while (true) {
            val name = "${base}_edit${if (n == 1) "" else n.toString()}.$jpg"
            if (name.lowercase() !in taken) return name
            n++
        }
    }

    /** 編集の書き出しの名前か（元の写真と組になるかは RawPairing が決める） */
    fun isEdit(fileName: String): Boolean = RawPairing.editNumber(fileName) != null

    /** 元の写真 sourceFileName と組になる、編集の書き出しの名前か（`L1_edit2.JPG` は `L1.DNG` と組になり、`L1_edit (1).JPG` はならない） */
    fun pairsWith(fileName: String, sourceFileName: String): Boolean =
        isEdit(fileName) && RawPairing.originalBase(fileName) == RawPairing.originalBase(sourceFileName)
}
