package io.github.lighttable.geo

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 選んだタイムラインのファイルを読み、写真の期間（[from]〜[to]）の点だけを持つ照合器を作る。
 * 位置ログはアプリに残さない（SPEC 8.4）。作った照合器は画面が閉じれば捨てる。
 */
class TimelineLoader(private val resolver: ContentResolver) {

    sealed interface Result {
        data class Ready(val matcher: LocationMatcher) : Result

        /** タイムラインは読めたが、写真の期間の記録がない（K-7） */
        data object OutOfPeriod : Result

        /** タイムラインとして読めない */
        data object Unreadable : Result
    }

    suspend fun load(uri: Uri, from: Long, to: Long): Result = withContext(Dispatchers.IO) {
        resultOf(
            runCatching {
                resolver.openInputStream(uri)?.bufferedReader()?.use { TimelineReader.read(it, from - MARGIN, to + MARGIN) }
            }.getOrNull(),
        )
    }

    /** 選んだファイルの名前（分からなければ「タイムライン」の代わりに URI の末尾） */
    fun displayName(uri: Uri): String = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()

    companion object {
        internal fun resultOf(read: TimelineReader.Result?): Result = when {
            read !is TimelineReader.Result.Ok -> Result.Unreadable
            read.log.isEmpty -> Result.OutOfPeriod
            else -> Result.Ready(LocationMatcher(read.log))
        }

        /** 写真の期間の前後に持つ幅（照合で前後の点を探すため） */
        private const val MARGIN = 6 * 60 * 60_000L
    }
}
