package io.github.lighttable.importer

import android.util.Log
import androidx.room.withTransaction
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.ImportHistoryEntity
import io.github.lighttable.data.db.ImportItemEntity
import io.github.lighttable.data.db.ImportItemStatus
import io.github.lighttable.data.db.ImportJobEntity
import io.github.lighttable.data.db.ImportJobStatus
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.media.MediaIndexer
import io.github.lighttable.data.repo.DestinationRepository
import io.github.lighttable.data.repo.TagRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** 取り込み先へ書く口。MediaStoreCopier が実体で、テストでは作り物に差し替える */
interface ImportCopier {
    /** 1 ファイルをコピーする。止められない処理（最後まで終わってから返る） */
    fun copy(item: ImportItemEntity, relativePath: String): MediaStoreCopier.Result

    /** 取り込み先のフォルダにある、このアプリが作ったファイル（書きかけも含む） */
    fun ownFiles(relativePath: String): List<DestFile>

    /** このアプリが作ったファイルを消す（書きかけの後始末と、利用者が中止したときの取り消しに使う。端末の確認は出ない） */
    fun delete(mediaStoreId: Long): Boolean
}

/** 取り込み先のファイル。addedAt は MediaStore の DATE_ADDED（秒） */
data class DestFile(val mediaStoreId: Long, val name: String, val sizeBytes: Long, val pending: Boolean, val addedAt: Long)

/**
 * 取り込みの仕事の中身（ImportWorker から呼ぶ。WorkManager に依らないのでテストできる）。
 * 1. 前の実行が途中で落ちていたら、取り込み先と照らし合わせる（ImportRecovery）
 * 2. 1 ファイルずつコピーして記録する
 * 3. 終わったら索引を更新し、コピーした分（前の実行が落ちたか止められていたら、この回の済んだ分すべて）に選んだタグを付け、
 *    機種ごとの取り込み先を覚え、仕事の状態を書く
 * 中止（WorkManager の取り消し）はコルーチンの取り消しで届く。コピーは止められないので、コピーし終えた 1 枚の記録と
 * 3 の後始末は取り消されないところ（NonCancellable）で行う。書かないと、ファイルはあるのに取込済にならず、仕事も Running のまま残る。
 * 利用者が中止したとき（cancelledByUser）は、取り込みそのものを取り消す：この回（最初の取り込み、または 1 回の再試行）でコピーしたファイルを消し、
 * 取込済の記録を消して、タグも取り込み先も残さない（SPEC 4.2、2026-11-18・11-27）。
 * Android に止められたとき（同じく取り消しで届く）は、コピーした分を残し、仕事を実行中のままにする。WorkManager が入れ直すまでも
 * 取り込み中とみなし（ImportRunner.active）、入れ直したら続きを取り込む（A-3、2026-11-27）。
 */
class ImportProcess(
    private val db: LtDatabase,
    private val copier: ImportCopier,
    private val indexer: MediaIndexer,
    private val tags: TagRepository,
    private val destinations: DestinationRepository,
    /** 終わったあとに呼ぶ（取り込み元の一覧を読み直して、取込済の印を付け直す） */
    private val onFinished: () -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    /** 利用者が中止を頼んだ仕事か（ImportRunner.cancelledByUser）。システムに止められただけなら false */
    private val cancelledByUser: (jobId: Long) -> Boolean = { false },
    /** まだ索引に入っていなくてタグを付けられなかった写真を残す所（「選んだ写真だけ許可」のとき） */
    private val tagsLater: ImportTagsLater? = null,
) {

    /**
     * @param isStopped WorkManager に止められたか
     * @param progress 進み具合（通知と WorkManager の進捗）。中止のあとは例外を投げることがある
     * @return 仕事か取り込み先がなければ false
     */
    suspend fun run(jobId: Long, workId: String?, isStopped: () -> Boolean, progress: suspend (done: Int, total: Int) -> Unit): Boolean {
        val job = db.imports().job(jobId) ?: return false
        val album = db.albums().get(job.destAlbumId) ?: return false
        // 前の実行が後始末（finish）の前に落ちたか（kill など）、Android に止められた。その実行でコピーした分にはタグが付いていない
        val resumed = job.status == ImportJobStatus.Running
        if (db.imports().markRunning(jobId, workId) == 0) {
            // ワーカーが動いていないあいだに中止された（ImportRunner.cancel と、ワーカーの起動が重なった）
            Log.i(TAG, "始まる前に中止された仕事：$jobId")
            return true
        }

        // この実行でコピーした（または、前の実行でコピーし終えていたと分かった）ファイル。タグを付ける
        val copied = ArrayList<Long>()
        var error: Throwable? = null
        try {
            withContext(NonCancellable) { recover(job, copied) }
            val albums = HashMap<Long, AlbumEntity?>().apply { put(album.id, album) }
            val all = db.imports().items(jobId)
            val total = all.count { it.status != ImportItemStatus.Skipped }
            var done = all.count { it.status == ImportItemStatus.Done }
            report(progress, done, total)
            for (item in all.filter { it.status == ImportItemStatus.Pending }) {
                if (isStopped() || !currentCoroutineContext().isActive) break
                val to = item.destAlbumId ?: job.destAlbumId
                val folder = albums.getOrPut(to) { db.albums().get(to) }?.relativePath
                val r = if (folder != null) copier.copy(item, folder) else MediaStoreCopier.Result.Failed("取り込み先のアルバムがない：$to")
                withContext(NonCancellable) { record(job, item, r) }
                if (r is MediaStoreCopier.Result.Done) {
                    copied += r.mediaStoreId
                    done++
                }
                report(progress, done, total)
            }
        } catch (e: Throwable) {
            if (e !is CancellationException) error = e
            throw e
        } finally {
            val cancelled = isStopped() || !currentCoroutineContext().isActive
            withContext(NonCancellable) { finish(job, album, copied, resumed, cancelled, error) }
        }
        return true
    }

    /**
     * ワーカーが動いていない仕事を、利用者の中止で取り消す（ImportRunner.cancel から呼ぶ。プロセスが落ちて WorkManager の再実行を待っている仕事など）。
     * 動いている仕事の中止（finish）と同じ結果にする：前の実行の書きかけ・記録し損ねを取り込み先と照らし合わせてから、
     * この回で取り込んだ分を消し、取込済の記録を消す。タグは付けず、取り込み先も覚えない。仕事の状態は呼び出し元が書く
     */
    suspend fun revert(jobId: Long) {
        val job = db.imports().job(jobId) ?: return
        recover(job, ArrayList())
        undo(job)
        indexer.sync()
        onFinished()
    }

    /** 前の実行の続き：公開まで終えていたファイルは記録だけし、書きかけで残ったファイルは消す */
    private suspend fun recover(job: ImportJobEntity, copied: MutableList<Long>) {
        val pending = db.imports().items(job.id).filter { it.status == ImportItemStatus.Pending }
        // 取り込み先は写真ごとに違うことがあるので、アルバムごとに照らし合わせる
        pending.groupBy { it.destAlbumId ?: job.destAlbumId }.forEach { (albumId, rows) ->
            db.albums().get(albumId)?.let { recover(job, it, rows, copied) }
        }
    }

    private suspend fun recover(job: ImportJobEntity, album: AlbumEntity, pending: List<ImportItemEntity>, copied: MutableList<Long>) {
        val items = db.imports().items(job.id)
        val own = copier.ownFiles(album.relativePath)
        if (own.isEmpty()) return
        val claimed = items.mapNotNullTo(HashSet()) { it.destMediaStoreId } +
            own.map { it.mediaStoreId }.chunked(500).flatMap { db.imports().recordedDestIds(it) }
        val plan = ImportRecovery.plan(pending, own, job.createdAt, claimed)
        plan.discard.forEach { if (!copier.delete(it)) Log.w(TAG, "書きかけを消せない: $it") }
        for ((item, file) in plan.finished) {
            val geoWritten = item.latitude != null && file.sizeBytes != item.sizeBytes
            record(job, item, MediaStoreCopier.Result.Done(file.mediaStoreId, file.name, geoWritten))
            copied += file.mediaStoreId
        }
        if (plan.finished.isNotEmpty() || plan.discard.isNotEmpty()) {
            Log.i(TAG, "前の実行の続き：記録 ${plan.finished.size} 件、書きかけを消す ${plan.discard.size} 件")
        }
    }

    /** 1 ファイルの結果を書く。済んだファイルは、取込済の判定に使う記録も同時に入れる */
    private suspend fun record(job: ImportJobEntity, item: ImportItemEntity, r: MediaStoreCopier.Result) = db.withTransaction {
        when (r) {
            is MediaStoreCopier.Result.Done -> {
                db.imports().updateItem(item.copy(status = ImportItemStatus.Done, error = null, destMediaStoreId = r.mediaStoreId, destFileName = r.actualName, geoWritten = r.geoWritten))
                db.imports().insertHistory(
                    listOf(
                        ImportHistoryEntity(
                            volumeId = job.volumeId, sourcePath = item.sourcePath, fileName = item.fileName, sizeBytes = item.sizeBytes,
                            takenAt = item.takenAt, importedAt = now(), destAlbumId = item.destAlbumId ?: job.destAlbumId,
                            destFileName = r.actualName, destMediaStoreId = r.mediaStoreId,
                        ),
                    ),
                )
            }
            is MediaStoreCopier.Result.Failed -> db.imports().updateItem(item.copy(status = ImportItemStatus.Failed, error = r.reason))
        }
    }

    /** 進み具合を知らせる。知らせられなくても（中止のあとの setForeground など）取り込みと後始末は続ける */
    private suspend fun report(progress: suspend (Int, Int) -> Unit, done: Int, total: Int) {
        try {
            progress(done, total)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "進み具合を知らせられない", e)
        }
    }

    /**
     * 後始末：索引を更新してタグを付け（RAW+JPG の組の両方に付く）、取り込み先を覚え、仕事の状態を書く。
     * Android に止められたとき（cancelled で、利用者の中止ではない）も、コピーした分にタグを付けて取り込み先を覚えるが、仕事は実行中のまま残す（入れ直されたら続ける）。
     * @param resumed 前の実行が後始末の前に落ちたか、止められていた。そのときは、この回の済んだ行すべてにタグを付ける（付いていれば何も変わらない）。
     *   後始末まで進んだ回の分（失敗分の再試行の前に取り込んだ分）には付け直さない。利用者が外したタグを戻さないため
     */
    private suspend fun finish(job: ImportJobEntity, album: AlbumEntity, copied: List<Long>, resumed: Boolean, cancelled: Boolean, error: Throwable?) {
        val userCancelled = cancelled && cancelledByUser(job.id)
        val stoppedBySystem = cancelled && !userCancelled
        try {
            if (userCancelled) {
                undo(job)
                indexer.sync()
                onFinished()
                return
            }
            indexer.sync()
            val tagIds = job.tagIds.split(',').mapNotNull { it.toLongOrNull() }
            val targets = if (!resumed) copied else (copied + thisRound(job).mapNotNull { it.destMediaStoreId }).distinct()
            if (tagIds.isNotEmpty() && targets.isNotEmpty()) {
                val rows = targets.chunked(500).flatMap { db.photos().byMediaStoreIds(it) }
                val photoIds = rows.map { it.id }
                tagIds.forEach { tags.add(it, photoIds) }
                // 索引に入らなかった写真のタグは、索引を更新できたときに付ける
                tagsLater?.add(targets - rows.mapTo(HashSet()) { it.mediaStoreId }, tagIds)
            }
            job.cameraKey?.let { destinations.remember(it, album.id) }
            // 機種ごとに分けて入れたときは、それぞれの機種の取り込み先を覚える（1 つにまとめて入れたときは、行に取り込み先がないので覚えない）
            db.imports().items(job.id).mapNotNull { i -> i.cameraKey?.let { camera -> i.destAlbumId?.let { camera to it } } }.distinct()
                .forEach { (camera, to) -> destinations.remember(camera, to) }
            onFinished()
        } finally {
            // 止められた仕事は実行中のまま（markRunning が書いた）。中止が後から届いたら、ImportRunner.end が取り消して中止と書く
            if (!stoppedBySystem) writeStatus(job, cancelled, error)
        }
    }

    /**
     * 前の取り込みで付けられなかったタグを付ける（索引を更新したあとに呼ぶ。IndexScheduler の onIndexed）。
     * 索引にない写真（よそで消された、アルバムの登録を解除した）と、消したタグは、あきらめて忘れる
     */
    suspend fun addLeftTags() {
        val left = tagsLater?.pending().orEmpty()
        if (left.isEmpty()) return
        val photoOf = left.keys.chunked(500).flatMap { db.photos().byMediaStoreIds(it) }.associate { it.mediaStoreId to it.id }
        left.values.flatten().distinct().forEach { tagId ->
            if (db.tags().get(tagId) == null) return@forEach
            val ids = left.filterValues { tagId in it }.keys.mapNotNull(photoOf::get)
            if (ids.isNotEmpty()) tags.add(tagId, ids)
        }
        tagsLater?.done(left.keys)
    }

    private suspend fun writeStatus(job: ImportJobEntity, cancelled: Boolean, error: Throwable?) {
        val items = db.imports().items(job.id)
        // 思わぬ失敗で止まったときは、残りを失敗にして再試行できるようにする
        if (error != null && !cancelled) {
            items.filter { it.status == ImportItemStatus.Pending }
                .forEach { db.imports().updateItem(it.copy(status = ImportItemStatus.Failed, error = error.message ?: error.javaClass.simpleName)) }
        }
        val failed = db.imports().items(job.id).count { it.status == ImportItemStatus.Failed }
        val status = when {
            cancelled -> ImportJobStatus.Cancelled
            failed > 0 -> ImportJobStatus.Failed
            else -> ImportJobStatus.Done
        }
        db.imports().updateJob(db.imports().job(job.id)!!.copy(status = status))
    }

    /**
     * この回で取り込んだ行（済んだ行のうち、回を始めた時刻 job.createdAt から後に取込済の記録を書いたもの）。
     * 回は、最初の取り込みか 1 回の再試行（ImportDao.requeue が createdAt を書き直す）。記録は 1 枚ごとに書くので、回の途中で落ちても見分けられる
     */
    private suspend fun thisRound(job: ImportJobEntity): List<ImportItemEntity> {
        val done = db.imports().items(job.id).filter { it.status == ImportItemStatus.Done && it.destMediaStoreId != null }
        val ids = done.mapNotNull { it.destMediaStoreId }.chunked(500).flatMapTo(HashSet()) { db.imports().destIdsImportedSince(it, job.createdAt) }
        return done.filter { it.destMediaStoreId in ids }
    }

    /**
     * 利用者の中止：この回で取り込んだファイル（回の途中で落ちる前にコピーした分も）を消し、取込済の記録を消して、行を待ちに戻す。
     * 前の回の分は、後始末まで終えて写真もタグもあるので残す（SD の不調で元が読めないときに写真を失わない。2026-11-27）。記録が見つからない行も残す。
     * 消せなかったファイルは、取込済のまま残す（記録を消すと、次の取り込みで同じ写真を二重にコピーするため）
     */
    private suspend fun undo(job: ImportJobEntity) {
        val done = thisRound(job)
        var kept = 0
        for (item in done) {
            val id = item.destMediaStoreId!!
            if (!copier.delete(id)) {
                kept++
                continue
            }
            db.withTransaction {
                db.imports().deleteHistoryByDest(listOf(id))
                db.imports().updateItem(item.copy(status = ImportItemStatus.Pending, destMediaStoreId = null, geoWritten = false))
            }
        }
        Log.i(TAG, "中止で取り消した：${done.size - kept} 件（消せずに残した ${kept} 件）")
    }

    private companion object {
        const val TAG = "LtImport"
    }
}
