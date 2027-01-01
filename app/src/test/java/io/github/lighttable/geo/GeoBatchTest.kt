package io.github.lighttable.geo

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 選んだ写真に 1 枚ずつ位置を書く。中止は写真ごとの切れ目で効く（棚卸し E-2） */
class GeoBatchTest {

    @Test
    fun 書けた写真の数を返し進み具合を知らせる() = runTest {
        val started = ArrayList<Int>()
        val n = GeoBatch.writeEach(listOf("a", "b", "c"), onStart = { started += it }) { it != "b" }
        assertEquals(2, n)
        assertEquals(listOf(0, 1, 2), started)
    }

    @Test
    fun 中止したら書いている写真は最後まで書き次の写真からは書かない() = runTest {
        val written = ArrayList<String>()
        lateinit var job: Job
        val run = async {
            GeoBatch.writeEach(listOf("a", "b", "c"), onStart = {}) { item ->
                if (item == "a") job.cancel() // 1 枚目を書いている間に「中止」
                written += item
                true
            }
        }
        job = run
        val result = runCatching { run.await() }
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertEquals(listOf("a"), written)
    }

    @Test
    fun ほかのアプリのファイルはまとめて問い合わせる() {
        // 前は 1 件ずつ主スレッドで問い合わせ、多くの写真では画面が止まった（E-13）
        val ids = (1L..1200L).toList()
        val asked = ArrayList<List<Long>>()
        val foreign = GeoBatch.foreign(ids, id = { it }, packageName = "me") { chunk ->
            asked += chunk
            chunk.filter { it != 7L }.associateWith { if (it % 2 == 0L) "me" else "other" } // 7 は行がない
        }
        assertEquals(listOf(500, 500, 200), asked.map { it.size })
        assertEquals(ids.filter { it % 2 == 1L }, foreign)
    }
}
