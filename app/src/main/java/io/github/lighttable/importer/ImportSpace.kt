package io.github.lighttable.importer

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager

/**
 * 取り込む前の空き容量の確かめ（docs/ideas/04-plan.md A5）。
 * 容量が足りないと、コピーの途中で理由の分からない失敗になるため、始める前に比べる。
 * インポートの画面は、足りないあいだ「インポート」を無効にし、下部バーに「必要な容量 / 空き」を出す（SPEC 4.2）。
 */
object ImportSpace {

    /**
     * 残しておく余裕（バイト）。端末は空きが少なくなると書き込みを止めることがあり、
     * 位置を書くと RAW が少し大きくなる（SPEC 8.3）ので、コピーする合計に足して比べる
     */
    const val RESERVE_BYTES = 200L * 1024 * 1024

    /**
     * 足りない量（バイト）。足りていれば 0。
     * @param copyBytes コピーするファイルのサイズの合計
     * @param availableBytes 取り込み先の空き容量。分からなければ null（比べられないので 0 を返す）
     */
    fun shortfall(copyBytes: Long, availableBytes: Long?, reserveBytes: Long = RESERVE_BYTES): Long {
        if (availableBytes == null || copyBytes <= 0) return 0
        return (copyBytes + reserveBytes - availableBytes).coerceAtLeast(0)
    }

    /** 足りないときに出す値。needBytes はコピーする合計、freeBytes は余裕を引いた、使える空き */
    data class Shortage(val needBytes: Long, val freeBytes: Long) {
        /** あといくら空ければ入るか */
        val missingBytes: Long get() = needBytes - freeBytes
    }

    /** 足りなければ、画面に出す値（「3.4 GB / 空き 1.2 GB」）。足りているか、空きが分からなければ null */
    fun shortage(copyBytes: Long, availableBytes: Long?, reserveBytes: Long = RESERVE_BYTES): Shortage? {
        if (availableBytes == null || shortfall(copyBytes, availableBytes, reserveBytes) == 0L) return null
        // 余裕の分は空きから引いて見せる（コピーする量より空きが多く見えるのに足りない、という表示にならないように）
        return Shortage(copyBytes, (availableBytes - reserveBytes).coerceAtLeast(0))
    }

    /** 計画のコピーの合計サイズ */
    fun <T> copyBytes(plan: ImportPlanner.Plan<T>, size: (T) -> Long): Long = plan.copies.sumOf { size(it.file) }

    /**
     * 取り込み先（内部共有ストレージ）の空き容量。端末が消せるキャッシュも含めた、使える量。
     * 読めなければ null。時間がかかることがあるので、メインスレッドの外で呼ぶ
     */
    fun available(context: Context): Long? = runCatching {
        val storage = context.getSystemService(StorageManager::class.java)
        storage.getAllocatableBytes(storage.getUuidForPath(Environment.getExternalStorageDirectory()))
    }.getOrNull()
}
