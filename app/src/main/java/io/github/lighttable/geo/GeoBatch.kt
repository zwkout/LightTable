package io.github.lighttable.geo

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 選んだ写真に位置を書く手順（カメラの一覧の選択中。SPEC 8.6）。Android に依らない */
object GeoBatch {

    /**
     * items を 1 枚ずつ write で書き、書けた写真の数を返す。onStart は書き始める前に、その写真の番号で呼ぶ。
     * 中止（コルーチンの取り消し）は写真ごとの切れ目で見る。書いている写真は最後まで書き、次の写真からは書かない
     * （ファイルの途中では止めない。棚卸し E-2）。中止されたら CancellationException を投げる
     */
    suspend fun <T> writeEach(items: List<T>, onStart: (index: Int) -> Unit, write: (T) -> Boolean): Int {
        var written = 0
        items.forEachIndexed { i, item ->
            currentCoroutineContext().ensureActive()
            onStart(i)
            if (write(item)) written++
        }
        currentCoroutineContext().ensureActive()
        return written
    }

    /**
     * items のうち、ほかのアプリのファイル（持ち主が packageName でない、または行がない）。
     * 持ち主は owners でまとめて引く（id の [CHUNK] 件ずつ。SQLite の引数の上限より少なく）。前は 1 件ずつ問い合わせていた（E-13）
     */
    fun <T> foreign(items: List<T>, id: (T) -> Long, packageName: String, owners: (ids: List<Long>) -> Map<Long, String?>): List<T> {
        val owner = HashMap<Long, String?>()
        items.map(id).distinct().chunked(CHUNK).forEach { owner.putAll(owners(it)) }
        return items.filter { owner[id(it)] != packageName }
    }

    private const val CHUNK = 500
}
