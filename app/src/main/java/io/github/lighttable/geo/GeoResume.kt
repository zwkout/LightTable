package io.github.lighttable.geo

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * 書く許可がなくて位置を書けなかった写真（棚卸し E-19。2026-12-09 に利用者が決めた）。
 * 位置を書いている途中で強制停止か再起動が起きると、WorkManager が残りをやり直すが、ほかのアプリの写真の書く許可
 * （createWriteRequest）は消えているので書けない。その写真をここに残し、ライブラリのお知らせに「続ける」を出す。
 * 押すと端末の確認を 1 回出し、許可されたら書きかけの写真を元に戻して（E-1）、残りを書く仕事を始め直す。
 * 中身はファイルに置く（アプリを閉じても残る）。Android に依らない
 */
class GeoResume(private val file: File) {

    private val _task = MutableStateFlow<GeoTask?>(null)

    /** ファイルを読んだか（起動時の読み込みより先に仕事が足しても、前の中身を消さないように） */
    private var loaded = false

    /** 続きを書く写真。なければ null */
    val task: StateFlow<GeoTask?> = _task

    /** ファイルから読む（起動したときに裏のスレッドで呼ぶ）。読めなければ消す */
    @Synchronized
    fun load() {
        loaded = true
        _task.value = if (file.exists()) GeoTask.decode(runCatching { file.readText() }.getOrDefault(""))?.takeIf { it.items.isNotEmpty() } else null
        if (_task.value == null) file.delete()
    }

    /** 書けなかった写真を足す。同じファイルが前からあれば、新しいほうに置き換える */
    @Synchronized
    fun add(more: List<GeoTask.Item>) {
        if (more.isEmpty()) return
        if (!loaded) load()
        val merged = merge(_task.value, more)
        file.parentFile?.mkdirs()
        file.writeText(merged.encode())
        _task.value = merged
    }

    /** 続きを取り出して消す（許可を取り直したとき）。なければ null */
    @Synchronized
    fun take(): GeoTask? {
        if (!loaded) load()
        val t = _task.value
        _task.value = null
        file.delete()
        return t
    }

    companion object {
        /**
         * 写真 1 枚に書いた結果から、許可がなくて書けなかったファイルだけを残した写真を作る。そのようなファイルがなければ null。
         * 書けたファイル・位置がもうあるファイル・書けない形のファイルは入れない
         */
        fun leftover(item: GeoTask.Item, results: List<GeoWriter.Result>): GeoTask.Item? {
            val files = item.files.filterIndexed { i, _ -> results.getOrNull(i) == GeoWriter.Result.NoPermission }
            return if (files.isEmpty()) null else item.copy(files = files)
        }

        /** 前の続きに足す。同じファイル（URI）は新しいほうだけを残す。中身のなくなった写真は消す */
        fun merge(old: GeoTask?, more: List<GeoTask.Item>): GeoTask {
            val newUris = more.flatMap { it.files }.mapTo(HashSet()) { it.uri }
            val kept = old?.items.orEmpty().mapNotNull { item ->
                item.files.filter { it.uri !in newUris }.takeIf { it.isNotEmpty() }?.let { item.copy(files = it) }
            }
            return GeoTask(kept + more)
        }
    }
}
