package io.github.lighttable.exif

/**
 * RAW+JPG のペア化（CLAUDE.md 方針 5）。同じフォルダで、拡張子を除いた名前が同じ RAW と JPG/HEIF を 1 枚とみなす。
 * - 表示の代表は JPG（なければ HEIF）
 * - 動画は組にしない
 * - RAW だけ、JPG だけの組は作らない
 * 編集の書き出し（SPEC 4.3.3）：`L1004124_edit.JPG`（`_edit2` …）は、同じフォルダに元の `L1004124.*` があれば、その組に入って代表になる
 * （番号の大きいものが代表）。PNG・WebP も編集の元になり、書き出しと組になる（K-5。RAW・JPG とは組にしない）。元がなければ、ふつうの 1 枚として扱う。ショットの束ね（SPEC 3.4 の段階 2）が入るまでの仕組み。
 * 名前が同じでも、編集の設定の元がその写真でなければ組に入れない。撮影日時が合わないときも入れない（どちらかが分からなければ入れる）。元を消して同じ名前の
 * 別の写真を置いたとき、前の書き出しの裏に新しい写真が隠れないように（C-19）
 */
object RawPairing {

    /**
     * @param folder ファイルのあるフォルダ。組はフォルダごとに作る（取り込み元の SD のように、いくつものフォルダのファイルをまとめて渡すとき）。
     *   1 つのフォルダのファイルだけを渡すなら省いてよい
     */
    data class Item<K>(
        val key: K,
        val fileName: String,
        val kind: FileKind,
        val folder: String = "",
        /** 撮影日時（UTC のミリ秒）。編集の設定のない書き出しを組に入れるかを決める。分からなければ null */
        val takenAt: Long? = null,
        /** 編集の書き出しの、編集の設定でつながった元。設定がなければ null */
        val editOf: EditLink<K>? = null,
    )

    /** 編集の書き出しと元のつながり（C-19） */
    sealed interface EditLink<out K> {
        /** 編集の設定がある。source はその元（同じフォルダにないか、もうなければ null） */
        data class Recipe<K>(val source: K?) : EditLink<K>
    }

    data class Result<K>(
        /** 組の鍵（拡張子と `_edit` を除いた名前の小文字。PNG・WebP とその編集の書き出しの組は、元の形式も付ける）。組でなければ null */
        val pairKey: String?,
        val isPrimary: Boolean,
        val members: List<K>,
    )

    fun baseName(fileName: String): String = fileName.substringBeforeLast('.', fileName).lowercase()

    /** 編集の書き出しの番号（`_edit` は 1、`_edit2` は 2）。編集の書き出しの名前でなければ null */
    fun editNumber(fileName: String): Int? =
        EDIT_SUFFIX.find(fileName.substringBeforeLast('.', fileName))?.groupValues?.get(1)?.let { if (it.isEmpty()) 1 else it.toIntOrNull() }

    /** 編集の書き出しなら、元の名前（拡張子と `_edit` を除いた小文字）。そうでなければ baseName */
    fun originalBase(fileName: String): String = stripEdit(baseName(fileName))

    /** 拡張子を除いた名前から、末尾の `_edit`（`_edit2` …）を除く。大文字・小文字はそのまま */
    fun stripEdit(stem: String): String = stem.replace(EDIT_SUFFIX, "")

    /** 各ファイルの組の鍵と、代表かどうか */
    /** @param sameTime 撮影日時が同じとみなすか（編集の設定のない書き出しを組に入れるとき） */
    fun <K> pair(items: List<Item<K>>, sameTime: (Long, Long) -> Boolean = { a, b -> a == b }): Map<K, Result<K>> {
        val out = HashMap<K, Result<K>>(items.size)
        items.groupBy { it.folder }.values.forEach { pairInFolder(it, out, sameTime) }
        return out
    }

    private fun <K> pairInFolder(items: List<Item<K>>, out: MutableMap<K, Result<K>>, sameTime: (Long, Long) -> Boolean) {
        // 元のファイル（編集の書き出しでない静止画）。編集の書き出しは、元があり、元とつながっているときだけ元の組に入れる（C-19）
        val sources = items.filter { editNumber(it.fileName) == null }
        val originals = sources.filter { it.kind.isStill }.groupBy { baseName(it.fileName) }
        // PNG・WebP の元（K-5）。同じ名前の RAW・JPG とは別の写真なので、組も分ける
        val pictures = sources.filter { isEditablePicture(it) }.groupBy { baseName(it.fileName) }

        /** 編集の書き出し it が、元 s とつながっているか */
        fun linked(it: Item<K>, s: Item<K>): Boolean {
            // 撮影日時が合うか（どちらかが分からなければ合うとみなす）
            val sameShot = it.takenAt == null || s.takenAt == null || sameTime(s.takenAt, it.takenAt)
            return when (val link = it.editOf) {
                // 編集の設定の元で、撮影日時も合う。端末で元を消して同じ名前の別の写真を置くと、MediaStore が前と同じ id を
                // 付け直すことがあり、id だけでは別の写真と分からない（エミュレータで起きた）
                is EditLink.Recipe -> s.key == link.source && sameShot
                // 編集の設定がない（ほかの端末で作ったものなど）：撮影日時が合うか、分からなければ入れる
                null -> sameShot
            }
        }

        /** 編集の書き出しが入る組の鍵。編集の書き出しでないか、つながる元がなければ null */
        fun editGroup(it: Item<K>): String? {
            if (it.kind != FileKind.JPEG || editNumber(it.fileName) == null) return null
            val base = originalBase(it.fileName)
            val groups = (originals[base].orEmpty().filter { s -> linked(it, s) }.map { base } + pictures[base].orEmpty().filter { s -> linked(it, s) }.map(::pictureKey)).distinct()
            // 編集の設定がなく、同じ名前の JPG と PNG のどちらの書き出しか分からなければ、組に入れない（違うほうの写真を裏に隠さない）
            return groups.singleOrNull()
        }
        val editGroups = HashMap<K, String>()
        items.forEach { i -> editGroup(i)?.let { editGroups[i.key] = it } }
        fun isEdit(it: Item<K>): Boolean = it.key in editGroups
        items.groupBy { editGroups[it.key] ?: if (it.kind.isStill) baseName(it.fileName) else if (isEditablePicture(it)) pictureKey(it) else null }.forEach { (base, group) ->
            val edits = group.filter(::isEdit)
            val raws = group.filter { it.kind == FileKind.RAW }
            // PNG・WebP の組では、元はその 1 枚だけ（pictureKey が形式ごとに分ける）
            val others = group.filter { (it.kind == FileKind.JPEG || it.kind == FileKind.HEIF || isEditablePicture(it)) && !isEdit(it) }
            val paired = raws.isNotEmpty() && others.isNotEmpty()
            val edited = edits.isNotEmpty() && (raws.isNotEmpty() || others.isNotEmpty())
            if (base == null || !(paired || edited)) {
                group.forEach { out[it.key] = Result(null, true, listOf(it.key)) }
                return@forEach
            }
            val primary = edits.maxByOrNull { editNumber(it.fileName)!! }
                ?: others.firstOrNull { it.kind == FileKind.JPEG } ?: others.firstOrNull() ?: raws.first()
            val members = group.map { it.key }
            group.forEach { out[it.key] = Result(base, it === primary, members) }
        }
    }

    /** RAW・JPG・HEIF のほかに、アプリで編集できる画像か（PNG・WebP。GIF などは一部だけを読めず、編集できない） */
    private fun isEditablePicture(it: Item<*>): Boolean = it.kind == FileKind.OTHER && FileKind.extensionOf(it.fileName) in editablePictures

    /** PNG・WebP の組の鍵。`|` はファイル名に使えないので、RAW・JPG の組の鍵（名前だけ）と重ならない */
    private fun pictureKey(it: Item<*>): String = "${baseName(it.fileName)}|${FileKind.extensionOf(it.fileName)}"

    private val editablePictures = setOf("png", "webp")

    /** 組の中身を「DNG+JPG」のように表す（大文字の拡張子、RAW を先に） */
    fun formatLabel(fileNames: Collection<String>): String =
        fileNames.map { FileKind.extensionOf(it) }
            .distinct()
            .sortedBy { if (it in FileKind.rawExtensions) 0 else 1 }
            .joinToString("+") { if (it == "jpeg") "JPG" else it.uppercase() }

    private val EDIT_SUFFIX = Regex("_edit(\\d*)$", RegexOption.IGNORE_CASE)
}
