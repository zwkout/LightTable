package io.github.lighttable.exif

/** ファイルの種類。表示とペア化、取り込み方の判断に使う */
enum class FileKind {
    JPEG,
    HEIF,
    RAW,
    VIDEO,
    OTHER,
    ;

    val isStill: Boolean get() = this == JPEG || this == HEIF || this == RAW

    companion object {
        private val jpeg = setOf("jpg", "jpeg", "jpe")
        private val heif = setOf("heic", "heif", "hif", "avif")
        private val video = setOf("mp4", "mov", "m4v", "mts", "m2ts", "3gp", "avi", "mkv", "webm")

        /** 各社の RAW の拡張子 */
        val rawExtensions = setOf(
            "dng", "raf", "cr2", "cr3", "crw", "nef", "nrw", "arw", "srf", "sr2", "orf", "rw2", "rwl",
            "pef", "srw", "3fr", "iiq", "x3f", "erf", "mrw", "kdc", "dcr", "gpr", "mos", "mef",
        )

        /**
         * MediaStore が受け付けない RAW（docs/spike-m1.md、Android 13・16 で確認）。
         * v1 では、この形式はペアの JPG だけを取り込む（SPEC 4.2）。
         */
        val mediaStoreUnsupportedRaw = setOf(
            "cr3", "srf", "sr2", "rwl", "3fr", "iiq", "x3f", "mrw", "kdc", "dcr", "gpr", "mos", "mef",
        )

        fun extensionOf(fileName: String): String = fileName.substringAfterLast('.', "").lowercase()

        /** 拡張子で決め、分からなければ MIME で決める */
        fun of(fileName: String, mimeType: String? = null): FileKind {
            val ext = extensionOf(fileName)
            return when {
                ext in jpeg -> JPEG
                ext in heif -> HEIF
                ext in rawExtensions -> RAW
                ext in video -> VIDEO
                mimeType == null -> OTHER
                mimeType == "image/jpeg" -> JPEG
                mimeType == "image/heic" || mimeType == "image/heif" -> HEIF
                mimeType.startsWith("video/") -> VIDEO
                mimeType.startsWith("image/x-") -> RAW
                else -> OTHER
            }
        }

        /** MediaStore 経由で取り込めるか（v1） */
        fun isMediaStoreImportable(fileName: String, mimeType: String? = null): Boolean {
            val kind = of(fileName, mimeType)
            return kind != OTHER && extensionOf(fileName) !in mediaStoreUnsupportedRaw
        }
    }
}
