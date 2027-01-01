package io.github.lighttable.data.media

/**
 * 写真を入れられる場所。MediaStore は画像を DCIM と Pictures の中にしか入れられない
 * （ほかの場所は `Primary directory ... not allowed` で断られる。C-6）。
 * 編集の書き出し先（EditDestination）と、取り込み先に出すアルバム（F-3）は、この判定を使う
 */
object ImageFolders {

    /** 画像を入れられる先頭のディレクトリ。MediaStore は大文字・小文字を区別しない */
    private val TOP_DIRS = listOf("DCIM", "Pictures")

    /** relativePath（MediaStore の RELATIVE_PATH。末尾の / はあってもなくてもよい）が、画像を入れられる場所か */
    fun accepts(relativePath: String): Boolean {
        val top = relativePath.substringBefore('/')
        return TOP_DIRS.any { it.equals(top, ignoreCase = true) }
    }
}
