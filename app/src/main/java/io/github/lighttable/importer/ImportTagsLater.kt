package io.github.lighttable.importer

import java.io.File

/**
 * 取り込んだのに、まだ一覧（索引）に入っていないためにタグを付けられなかった写真（2026-12-29）。
 * 「選んだ写真だけ許可」のあいだは索引を更新しない（SPEC 4.1）ので、コピーはできてもタグを付ける行がない。
 * 付けるはずだったタグをここに残し、すべて許可されて索引を更新したあとに付ける（ImportProcess.addLeftTags）。
 * MediaStore の番号は端末ごとのものなので、バックアップに入らないファイルに置く。Android に依らない。
 * 1 行に 1 枚：「MediaStore の番号:タグの番号,タグの番号」
 */
class ImportTagsLater(private val file: File) {

    /** 付けられなかった写真を足す */
    @Synchronized
    fun add(mediaStoreIds: Collection<Long>, tagIds: Collection<Long>) {
        if (mediaStoreIds.isEmpty() || tagIds.isEmpty()) return
        val all = read()
        mediaStoreIds.forEach { id -> all[id] = all[id].orEmpty() + tagIds }
        write(all)
    }

    /** 残っている写真とタグ（MediaStore の番号 → タグの番号） */
    @Synchronized
    fun pending(): Map<Long, Set<Long>> = read()

    /** 付け終えた写真を消す。付けているあいだに足された分は残す */
    @Synchronized
    fun done(mediaStoreIds: Collection<Long>) {
        val left = read()
        mediaStoreIds.forEach(left::remove)
        write(left)
    }

    private fun read(): LinkedHashMap<Long, Set<Long>> {
        val out = LinkedHashMap<Long, Set<Long>>()
        if (!file.exists()) return out
        for (line in runCatching { file.readLines() }.getOrDefault(emptyList())) {
            val id = line.substringBefore(':').toLongOrNull() ?: continue
            val tags = line.substringAfter(':', "").split(',').mapNotNull { it.toLongOrNull() }.toSet()
            if (tags.isNotEmpty()) out[id] = tags
        }
        return out
    }

    private fun write(all: Map<Long, Set<Long>>) {
        if (all.isEmpty()) {
            file.delete()
            return
        }
        file.parentFile?.mkdirs()
        file.writeText(all.entries.joinToString("\n") { (id, tags) -> "$id:${tags.joinToString(",")}" })
    }
}
