package io.github.lighttable.geo

import java.io.Closeable
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.CRC32

/**
 * 写真に位置を書く前に、書き換える所の元のバイトを退避する（棚卸し E-1）。Android に依らない。
 * 書いている途中でアプリが終わっても（最近使ったアプリから払う、裏で止められる）、次に起動したとき [recover] で元に戻す。
 *
 * 退避は、1 つのファイルへの書き込みごとに 1 つ（[dir] の中の `.jnl`）。
 * - 頭：印、書き戻す先（URI の文字列）、元の長さ。`.tmp` に書いて端末の記憶に書き切ってから名前を付け替えるので、`.jnl` の頭は必ず読める
 * - 記録の並び：写真の中の位置・長さ・元のバイト・CRC32。1 つ書くたびに書き切って（fsync）から、写真のその所を書き換える
 * 書き戻しは、記録を後ろから順に書いて（同じ所を 2 回書き換えても、いちばん初めの中身に戻る）、元の長さで切り詰める（末尾に足した分も消える）。
 * 途中で切れた最後の記録は、まだ写真を書き換えていない所なので飛ばす。書き戻しの途中で終わっても、退避は残るので次の起動でやり直す。
 */
class GeoJournal(private val dir: File) {

    /** 書き換える写真のファイル。read は n バイトちょうどを返す（読めなければ例外） */
    interface Target : Closeable {
        fun size(): Long
        fun read(pos: Long, n: Int): ByteArray
        fun write(pos: Long, bytes: ByteArray)
        fun truncate(size: Long)

        /** 書いた中身を端末の記憶に書き切る（退避を消す前に呼ぶ。電源が落ちても、退避を消したのに写真が書きかけ、にならないように） */
        fun sync() {}
    }

    sealed interface Outcome {
        val key: String

        /** 元に戻した */
        data class Restored(override val key: String) : Outcome

        /** 写真が消えていた。退避は捨てた */
        data class Gone(override val key: String) : Outcome

        /** 開けない・書けない（ほかのアプリのファイルの許可が切れたなど）。退避は残し、次の起動でやり直す */
        data class Kept(override val key: String, val error: Throwable) : Outcome
    }

    /**
     * 1 つのファイルへの書き込みを守る。書き換える前に [protect]（または [write]）で元を退避し、
     * 書き終えたら [finish]、途中で失敗したら [rollback]。どちらも呼ばずに終わったら、次の起動の [recover] で元に戻る
     */
    inner class Guard internal constructor(private val target: Target, private val key: String) {
        private val originalSize = target.size()
        private var file: File? = null

        /** 写真の pos から length バイトを、書き換える前に退避する。元の長さより後ろ（末尾に足す所）は、切り詰めて戻すので退避しない */
        fun protect(pos: Long, length: Long) {
            val journal = file ?: begin(key, originalSize).also { file = it }
            val n = minOf(length, originalSize - pos)
            if (pos < 0 || n <= 0) return
            FileOutputStream(journal, true).use { out ->
                val data = DataOutputStream(out.buffered())
                data.writeLong(pos)
                data.writeLong(n)
                val crc = CRC32()
                var done = 0L
                while (done < n) {
                    val chunk = target.read(pos + done, minOf(CHUNK.toLong(), n - done).toInt())
                    crc.update(chunk)
                    data.write(chunk)
                    done += chunk.size
                }
                data.writeInt(crc.value.toInt())
                data.flush()
                out.fd.sync()
            }
        }

        /** 元を退避してから書く */
        fun write(pos: Long, bytes: ByteArray) {
            protect(pos, bytes.size.toLong())
            target.write(pos, bytes)
        }

        /** 書き終えた。写真を書き切ってから退避を消す */
        fun finish() {
            if (file != null) target.sync()
            file?.delete()
            file = null
        }

        /** 書いている途中で失敗した。元に戻して退避を消す。戻せなければ例外を投げ、退避は残す（次の起動でやり直す） */
        fun rollback() {
            val journal = file ?: return
            restore(journal, target)
            finish()
        }
    }

    fun guard(target: Target, key: String): Guard = Guard(target, key)

    /**
     * 残っている退避をすべて書き戻す（起動したときに呼ぶ）。新しい退避から順に戻す（同じ写真に 2 つあれば、古いほうの元の中身が残る）。
     * open は書き戻す先を開く。写真が消えていれば null（退避を捨てる）、開けなければ例外（退避を残す）。
     * 開いた先は、書き戻したあとで閉じる
     */
    fun recover(open: (key: String) -> Target?): List<Outcome> {
        val files = dir.listFiles().orEmpty()
        files.filter { it.name.endsWith(TMP) }.forEach { it.delete() }
        return files.filter { it.name.endsWith(JNL) }.sortedByDescending { it.name }.mapNotNull { journal ->
            val key = runCatching { readHead(journal).first }.getOrNull()
            if (key == null) {
                journal.delete()
                return@mapNotNull null
            }
            try {
                val target = open(key)
                if (target == null) {
                    journal.delete()
                    Outcome.Gone(key)
                } else {
                    target.use { restore(journal, it); it.sync() }
                    journal.delete()
                    Outcome.Restored(key)
                }
            } catch (e: FileNotFoundException) {
                journal.delete()
                Outcome.Gone(key)
            } catch (e: Exception) {
                Outcome.Kept(key, e)
            }
        }
    }

    /** 退避の頭を書き切ってから名前を付ける */
    private fun begin(key: String, originalSize: Long): File {
        dir.mkdirs()
        val name = "%019d-%d".format(System.currentTimeMillis(), counter.incrementAndGet())
        val tmp = File(dir, name + TMP)
        FileOutputStream(tmp).use { out ->
            DataOutputStream(out.buffered()).apply {
                writeInt(MAGIC)
                writeUTF(key)
                writeLong(originalSize)
                flush()
            }
            out.fd.sync()
        }
        val file = File(dir, name + JNL)
        if (!tmp.renameTo(file)) {
            tmp.delete()
            throw IOException("退避を作れない: $file")
        }
        return file
    }

    /** 頭（書き戻す先と元の長さ）と、記録の始まりの位置 */
    private fun readHead(journal: File): Triple<String, Long, Long> =
        RandomAccessFile(journal, "r").use { raf ->
            if (raf.readInt() != MAGIC) throw IOException("退避の印が違う")
            val key = raf.readUTF()
            val size = raf.readLong()
            Triple(key, size, raf.filePointer)
        }

    private class Record(val dataAt: Long, val pos: Long, val length: Long)

    /** 記録を後ろから書き戻し、元の長さで切り詰める */
    private fun restore(journal: File, target: Target) {
        val (_, originalSize, start) = readHead(journal)
        RandomAccessFile(journal, "r").use { raf ->
            val records = ArrayList<Record>()
            var at = start
            while (at + 16 <= raf.length()) {
                raf.seek(at)
                val pos = raf.readLong()
                val length = raf.readLong()
                val dataAt = at + 16
                if (pos < 0 || length <= 0 || dataAt + length + 4 > raf.length()) break // 途中で切れた記録
                val crc = CRC32()
                eachChunk(raf, dataAt, length) { _, chunk -> crc.update(chunk) }
                raf.seek(dataAt + length)
                if (raf.readInt() != crc.value.toInt()) break
                records += Record(dataAt, pos, length)
                at = dataAt + length + 4
            }
            records.asReversed().forEach { r -> eachChunk(raf, r.dataAt, r.length) { offset, chunk -> target.write(r.pos + offset, chunk) } }
        }
        if (target.size() > originalSize) target.truncate(originalSize)
    }

    private fun eachChunk(raf: RandomAccessFile, from: Long, length: Long, block: (offset: Long, chunk: ByteArray) -> Unit) {
        var done = 0L
        while (done < length) {
            val chunk = ByteArray(minOf(CHUNK.toLong(), length - done).toInt())
            raf.seek(from + done)
            raf.readFully(chunk)
            block(done, chunk)
            done += chunk.size
        }
    }

    companion object {
        /**
         * 書く許可がなくて書き戻せなかった写真（書き戻す先の鍵）。ほかのアプリの写真は、強制停止や端末の再起動で書く許可
         * （createWriteRequest）が消えると開けない。利用者が許可を取り直せば書き戻せる（2026-12-08 に利用者が決めた。棚卸し E-1）。
         * 許可と関係のない失敗（記憶の不足など）は、取り直しても戻せないので入れない（次の起動でやり直す）
         */
        fun needsPermission(outcomes: List<Outcome>): List<String> =
            outcomes.filter { it is Outcome.Kept && it.error is SecurityException }.map { it.key }.distinct()

        private const val MAGIC = 0x4C54474A // "LTGJ"
        private const val TMP = ".tmp"
        private const val JNL = ".jnl"
        private const val CHUNK = 1 shl 20
        private val counter = AtomicLong()
    }
}
