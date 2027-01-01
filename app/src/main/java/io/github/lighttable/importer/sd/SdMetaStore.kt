package io.github.lighttable.importer.sd

import android.util.AtomicFile
import android.util.Log
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * 取り込み元ごとに、一度読んだ撮影情報を覚えておく（SPEC 4.2）。アプリを起動し直したあと・カードを挿し直したあとに、
 * 増えた写真だけを読めば済むように。なくなっても読み直すだけなので、端末のキャッシュに置く（dir）。
 * 場所・大きさ・更新日時のどれかが違うファイルは、別のファイルとみなす（カードを初期化して番号が一周したときなど）
 */
class SdMetaStore(private val dir: File) {

    /** 同じファイルとみなす鍵 */
    data class Key(val uri: String, val sizeBytes: Long, val lastModified: Long)

    /** 覚えている撮影情報。ない・読めない・形が古いときは空（読み直す） */
    fun load(sourceId: String): Map<Key, SdMeta> {
        val file = fileOf(sourceId)
        if (!file.exists()) return emptyMap()
        return runCatching {
            DataInputStream(AtomicFile(file).openRead().buffered()).use { d ->
                if (d.readInt() != FORMAT) return emptyMap()
                val n = d.readInt()
                buildMap {
                    repeat(n) {
                        val key = Key(d.readUTF(), d.readLong(), d.readLong())
                        put(key, SdMeta(d.readNullable { readLong() }, d.readNullable { readUTF() }, d.readNullable { readLong() }, d.readNullable { readLong() }))
                    }
                }
            }
        }.onFailure { Log.w(TAG, "覚えた撮影情報を読めない", it) }.getOrDefault(emptyMap())
    }

    /**
     * 取り込み元の撮影情報を、いまの分で置き換える。何も読めなかったファイル（読む途中でカードを抜いたときなど）と、
     * 更新日時の分からないファイルは覚えず、次も読む
     */
    fun save(sourceId: String, metas: Map<SdFile, SdMeta>) {
        val rows = metas.filter { (f, m) -> f.lastModified > 0 && m != SdMeta.EMPTY }
        runCatching {
            dir.mkdirs()
            val file = AtomicFile(fileOf(sourceId))
            val out = file.startWrite()
            try {
                val d = DataOutputStream(out.buffered())
                d.writeInt(FORMAT)
                d.writeInt(rows.size)
                rows.forEach { (f, m) ->
                    d.writeUTF(f.uri.toString())
                    d.writeLong(f.sizeBytes)
                    d.writeLong(f.lastModified)
                    d.writeNullable(m.takenAt) { writeLong(it) }
                    d.writeNullable(m.cameraKey) { writeUTF(it) }
                    d.writeNullable(m.durationMs) { writeLong(it) }
                    d.writeNullable(m.takenClock) { writeLong(it) }
                }
                d.flush()
                file.finishWrite(out)
            } catch (e: Exception) {
                file.failWrite(out)
                throw e
            }
        }.onFailure { Log.w(TAG, "撮影情報を覚えられない", it) }
    }

    /** 取り込み元の id（UUID や「folder:primary:DCIM」）を、ファイルの名前に使える形にする */
    private fun fileOf(sourceId: String) = File(dir, sourceId.toByteArray().joinToString("") { "%02x".format(it) }.takeLast(MAX_NAME))

    private inline fun <T> DataInputStream.readNullable(value: DataInputStream.() -> T): T? = if (readBoolean()) value() else null

    private inline fun <T : Any> DataOutputStream.writeNullable(v: T?, write: DataOutputStream.(T) -> Unit) {
        writeBoolean(v != null)
        if (v != null) write(v)
    }

    private companion object {
        const val TAG = "LtImport"
        /** 形の番号。SdMeta の項目や、撮影日時・機種の読み方（ExifParser）を変えたら 1 つ増やす（前に覚えた分を捨てて読み直す） */
        const val FORMAT = 1
        /** ファイルの名前の長さの上限（端末の上限は 255 バイト。書きかけの「.new」が付く） */
        const val MAX_NAME = 200
    }
}
