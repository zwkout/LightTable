package io.github.lighttable.importer

/** 取り込み先（SPEC 4.2）。機種（null は機種の分からない写真）ごとに、入れるアルバムを引く */
sealed interface ImportDest {
    /** その機種の写真を入れるアルバム。まだ決まっていなければ null */
    fun albumFor(camera: String?): Long?

    /** どの機種の写真も 1 つのアルバムに入れる */
    data class One(val albumId: Long?) : ImportDest {
        override fun albumFor(camera: String?): Long? = albumId
    }

    /** 機種ごとのアルバムに分けて入れる（全部の機種を並べているとき。2026-12-31 に利用者が決めた） */
    data class PerCamera(val albums: Map<String?, Long>) : ImportDest {
        override fun albumFor(camera: String?): Long? = albums[camera]
    }
}
