package io.github.lighttable.exif

/**
 * Exif の Make と Model から、カメラのタブでまとめる名前を作る。
 * - Model がメーカー名で始まるならそのまま（LEICA M (Typ 262)、NIKON Z 6_2、Canon EOS R5）
 * - そうでなければ、短くしたメーカー名を前に付ける（FUJIFILM X-Pro3、SONY ILCE-7M4、Google Pixel 8）
 * どちらもなければ null（「不明なカメラ」）。
 */
object CameraKey {

    /** 会社の形態などを表す語。ここから後ろを切り捨てる */
    private val makeSuffix = Regex(
        """[,.]|\s+(corporation|corp|company|co|imaging|camera|optical|inc|ltd|ag|gmbh|digital|electronics)\b.*""",
        RegexOption.IGNORE_CASE,
    )

    fun shortMake(make: String): String {
        val cleaned = clean(make) ?: return ""
        val cut = makeSuffix.find(cleaned)?.let { cleaned.substring(0, it.range.first) } ?: cleaned
        return cut.trim().ifEmpty { cleaned }
    }

    fun of(make: String?, model: String?): String? {
        val mk = make?.let { clean(it) }
        val md = model?.let { clean(it) }
        if (md == null) return mk?.let { shortMake(it) }
        if (mk == null) return md
        val short = shortMake(mk)
        val firstWord = mk.substringBefore(' ')
        val startsWithMake = md.startsWith(short, ignoreCase = true) || md.startsWith(firstWord, ignoreCase = true)
        return if (startsWithMake) md else "$short $md"
    }

    /** 前後の空白・NUL を除き、続く空白を 1 つにする。空や「unknown」は null */
    internal fun clean(s: String): String? {
        val t = s.replace('\u0000', ' ').trim().replace(Regex("\\s+"), " ")
        return t.takeUnless { it.isEmpty() || it.equals("unknown", ignoreCase = true) }
    }
}
