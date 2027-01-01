package io.github.lighttable.data.media

import androidx.room.withTransaction
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.exif.ExifReader
import io.github.lighttable.exif.RawPairing
import io.github.lighttable.exif.FileKind
import io.github.lighttable.exif.ExifReaderVersion
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 登録したフォルダの写真の索引を作る（差分更新）。
 * 1. 各アルバムの MediaStore の行と DB を比べ、直す行と消えた行を先に書く
 * 2. 新しい行を足す。消えた行と「ファイル名 + サイズ + 撮影日時」が一致すれば、その行に付け替えてタグを引き継ぐ
 *    （フォルダ間の移動も拾えるよう、全アルバムの 1 を終えてから 2 をする）。
 *    付け替えは 2 周に分ける。1 周目は同じフォルダの消えた行だけ、全アルバムで済ませてから、2 周目で残りをフォルダをまたいで探す
 *    （同じファイルが 2 つの登録フォルダにあるとき、別のフォルダの行を取らないように）。
 *    MediaStore の id が別のファイルに振り直されていたら（IndexDiff.diff）、古い行に id を手放させ、編集の設定の id も合わせる
 * 3. RAW+JPG の組（編集の書き出しを含む）を決め直し、組に入った写真に組のタグをそろえる
 * 消えてから 30 日たった行は消す。終わったら、別のフォルダにある同じショットの写真を束ね直す（ShotLinker。SPEC 3.4）。
 */
class MediaIndexer(
    private val db: LtDatabase,
    private val source: MediaSource,
    private val exifReader: ExifReader,
    private val locationMark: LocationReadMark = LocationReadMark.InMemory(),
    /** 別のフォルダにある同じショットの写真を束ね直す（AppContainer で 1 つ作り、AlbumRepository と分け合う） */
    private val shotLinker: ShotLinker = ShotLinker(db),
    /**
     * 写真を読む権限の状態（AppContainer で MediaPermission.access を渡す）。すべての写真を読めるときだけ索引を作る。
     * 「選んだ写真だけ許可」では、見えない写真を「消えた」とみなして、30 日後にタグごと消してしまうため
     */
    private val access: () -> MediaAccess = { MediaAccess.Full },
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** 前に Exif を読んだとき、写真の位置を読めたか（端末ごとの印。SettingsRepository が持つ） */
    interface LocationReadMark {
        var readable: Boolean

        class InMemory(override var readable: Boolean = true) : LocationReadMark
    }
    private val mutex = Mutex()

    data class Report(val albums: Int, val inserted: Int, val updated: Int, val relinked: Int, val missing: Int, val purged: Int)

    /** すべての写真を読める権限がなければ、何もせずに返す（access） */
    suspend fun sync(): Report = mutex.withLock {
        if (access() != MediaAccess.Full) return@withLock Report(0, 0, 0, 0, 0, 0)
        withContext(Dispatchers.IO) {
            val generation = source.currentGeneration()
            val targets = db.albums().registered().filter { it.indexedGeneration == 0L || it.indexedGeneration != generation }
            val t = now()
            var inserted = 0
            var updated = 0
            var relinked = 0
            var missing = 0

            class Pending(val album: AlbumEntity, var inserts: List<PhotoEntity>, val undated: Set<Long>)
            val pending = ArrayList<Pending>()

            for (target in targets) {
                var album = target
                var rows = source.queryFolder(album.relativePath)
                // 登録フォルダが空になったのに、消えていない写真があれば、別のアプリでフォルダの名前を変えた・移したかを見る
                if (rows.isEmpty()) relocatedFolder(album)?.let { (path, bucketId) ->
                    db.albums().setLocation(album.id, path, bucketId)
                    album = album.copy(relativePath = path, bucketId = bucketId)
                    rows = source.queryFolder(path)
                }
                // 大文字と小文字だけが違う綴りで登録したフォルダは、端末の綴りに付け替える（端末のフォルダは区別しないので 1 つしかない。C-17）
                if (rows.isEmpty()) source.queryFolderIgnoringCase(album.relativePath).firstOrNull()?.let { r ->
                    if (r.relativePath != album.relativePath && db.albums().byRelativePath(r.relativePath) == null) {
                        db.albums().setLocation(album.id, r.relativePath, r.bucketId)
                        album = album.copy(relativePath = r.relativePath, bucketId = r.bucketId)
                        rows = source.queryFolder(r.relativePath)
                    }
                }
                // DB の行は書くのと同じトランザクションで読む（読んでから書くまでに固定した表紙などを、古い行で上書きしないように）
                val diff = db.withTransaction {
                    val existing = db.photos().allInAlbum(album.id)
                    val diff = IndexDiff.diff(album.id, existing, rows)
                    val missingIds = diff.missing.toSet()
                    val gone = existing.filter { it.id in missingIds }.map { it.copy(missingSince = t) }
                    if (diff.updates.isNotEmpty()) db.photos().updateAll(diff.updates)
                    if (gone.isNotEmpty()) db.photos().updateAll(gone)
                    missing += gone.size
                    diff
                }
                updated += diff.updates.size
                pending += Pending(album, diff.inserts, diff.undated)
            }

            // 付け替えた行の、元の MediaStore の id → 新しい id（編集の設定を直すのに使う）
            val moved = HashMap<Long, Long>()
            // 別のファイルに使われて手放した id と、手放す前の id（行の id → MediaStore の id）
            val released = HashSet<Long>()
            val releasedFrom = HashMap<Long, Long>()

            /** 新しい行 p を、消えた行 target に付け替える（target が null なら何もしない）。id を別のファイルの行が持っていれば手放させる */
            suspend fun relink(p: PhotoEntity, holder: PhotoEntity?, target: PhotoEntity?, dated: Boolean) {
                // id の振り直し。mediaStoreId は一意
                if (holder != null && holder.id != target?.id) {
                    db.photos().releaseMediaStoreId(holder.id, t)
                    releasedFrom.putIfAbsent(holder.id, holder.mediaStoreId)
                    released += holder.mediaStoreId
                }
                if (target == null) return
                moved[releasedFrom[target.id] ?: target.mediaStoreId] = p.mediaStoreId
                // MediaStore に撮影日時がなければ、元の行の値（Exif で読んだもの）を残す。動画は MediaStore の値だけ（G-17）。
                // 時計の時刻も、読み直すまで元の行の値を使う。
                // ショットの表紙の固定は利用者が決めたものなので、移動・改名しても残す（SPEC 3.4）
                db.photos().updateAll(
                    listOf(
                        p.copy(
                            id = target.id, exifVersion = 0, takenAt = if (dated || p.mediaKind == MediaKind.Video) p.takenAt else target.takenAt ?: p.takenAt,
                            takenClock = target.takenClock, coverPinnedAt = target.coverPinnedAt,
                        ),
                    ),
                )
                relinked++
            }

            // 1 周目：同じフォルダの中の付け替え。全アルバムで済ませてから、フォルダをまたぐ付け替えをする。
            // 先にすると、同じファイルが 2 つの登録フォルダにあるとき、別のフォルダの行を取ってしまう
            for (pend in pending) {
                db.withTransaction {
                    pend.inserts = pend.inserts.filter { p ->
                        val dated = p.mediaStoreId !in pend.undated
                        val candidates = db.photos().missingMatches(p.fileName, p.sizeBytes).filter { it.albumId == pend.album.id }
                        val target = IndexDiff.relinkTarget(p, candidates, dated) ?: return@filter true
                        relink(p, db.photos().byMediaStoreId(p.mediaStoreId), target, dated)
                        false
                    }
                }
            }
            // 2 周目：残りを、フォルダをまたいで付け替える（本当の移動）か、新しい行として足す
            for (pend in pending) {
                val album = pend.album
                db.withTransaction {
                    val fresh = ArrayList<PhotoEntity>()
                    for (p in pend.inserts) {
                        val dated = p.mediaStoreId !in pend.undated
                        // 同じ id の行が同じファイルなら、MediaStore の中での移動（id はそのまま）。登録を解除したアルバムからの移動もここで拾う
                        val holder = db.photos().byMediaStoreId(p.mediaStoreId)
                        val target = holder?.takeIf { IndexDiff.sameFile(it, p.fileName, p.sizeBytes, p.dateModified) }
                            ?: IndexDiff.relinkTarget(p, db.photos().missingMatches(p.fileName, p.sizeBytes), dated)
                        relink(p, holder, target, dated)
                        if (target == null) fresh += p
                    }
                    if (fresh.isNotEmpty()) db.photos().insertAll(fresh)
                    inserted += fresh.size
                    repairPairs(album.id, t)
                    db.albums().setIndexedGeneration(album.id, generation)
                }
            }
            if (released.isNotEmpty() || moved.any { it.key != it.value }) remapRecipes(moved, released)
            val purged = db.photos().purgeMissing(t - KEEP_MISSING_MS)
            shotLinker.relink()
            Report(targets.size, inserted, updated, relinked, missing, purged)
        }
    }

    /**
     * 登録フォルダの写真がまるごと別のフォルダに移っていれば、その場所（RELATIVE_PATH と bucket）。
     * 別のアプリでフォルダの名前を変えたり移したりしても、MediaStore の id は変わらない（API 36 で確かめた。SPEC 3.3）。
     * 消えていない写真を id で引き、見つかったものがすべて 1 つの別のフォルダにあり、そのフォルダをまだアルバムにしていなければ返す。
     * 移った先が登録済みのフォルダなら null（そのアルバムの更新で、フォルダをまたぐ付け替えになる）。前に登録を解除したフォルダも null
     */
    private suspend fun relocatedFolder(album: AlbumEntity): Pair<String, Long>? {
        val present = db.photos().presentInAlbum(album.id)
        if (present.isEmpty()) return null
        val found = source.queryByIds(present.map { it.mediaStoreId })
        val place = found.map { it.relativePath to it.bucketId }.distinct().singleOrNull() ?: return null
        if (place.first == album.relativePath || db.albums().byRelativePath(place.first) != null) return null
        return place
    }

    /** アルバムの中の組を決め直す。トランザクションの中で呼ぶ */
    private suspend fun repairPairs(albumId: Long, at: Long) {
        val present = db.photos().presentInAlbum(albumId)
        val repaired = IndexDiff.repair(albumId, present, recipesOf(present))
        if (repaired.isNotEmpty()) db.photos().updateAll(repaired)
        // 組に入った写真（後から入った編集の書き出しなど）に、組のタグをそろえる（消えた行のタグは写さない。TagDao.shareInPair）
        repaired.forEach { p -> p.pairKey?.let { db.tags().shareInPair(p.id, it, at) } }
    }

    /** 写真（MediaStore の id）のアルバムの組を決め直す。編集の設定を残したあとに呼ぶ（K-5） */
    suspend fun repairPairsOf(mediaStoreId: Long) = exclusive {
        db.withTransaction { db.photos().byMediaStoreId(mediaStoreId)?.let { repairPairs(it.albumId, now()) } }
    }

    /** 編集の設定のある書き出しの行の id → 設定の元の行の id（present の中になければ null）。組を決めるのに使う（C-19） */
    private suspend fun recipesOf(present: List<PhotoEntity>): Map<Long, Long?> {
        val edits = present.filter { RawPairing.editNumber(it.fileName) != null }
        if (edits.isEmpty()) return emptyMap()
        val byMediaStoreId = present.associateBy { it.mediaStoreId }
        val editIds = edits.map { it.mediaStoreId }.toSet()
        return edits.map { it.mediaStoreId }.chunked(SQL_CHUNK).flatMap { db.editRecipes().touching(it) }
            .filter { it.editMediaStoreId in editIds }
            .associate { r -> byMediaStoreId.getValue(r.editMediaStoreId).id to byMediaStoreId[r.sourceMediaStoreId]?.id }
    }

    /** 編集の設定（MediaStore の id で結んでいる）を、付け替えで変わった id に合わせる。分からなくなった設定は捨てる */
    private suspend fun remapRecipes(moved: Map<Long, Long>, released: Set<Long>) = db.withTransaction {
        val ids = (moved.keys + moved.values + released).toList()
        val touched = ids.chunked(SQL_CHUNK).flatMap { db.editRecipes().touching(it) }.distinctBy { it.editMediaStoreId }
        if (touched.isEmpty()) return@withTransaction
        val kept = IndexDiff.remapRecipes(touched, moved, released)
        touched.map { it.editMediaStoreId }.chunked(SQL_CHUNK).forEach { db.editRecipes().deleteAll(it) }
        if (kept.isNotEmpty()) db.editRecipes().putAll(kept)
    }

    /**
     * 索引の更新と重ならないように、ファイルを動かす（アルバムに移すなど）。
     * 動かしている途中に索引の更新が走ると、移し元では消えた行、移し先では新しい行に見えてしまうため
     */
    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }

    /** Exif をまだ読んでいない写真を、batch 枚ずつ読む。読んだ枚数を返す */
    suspend fun readExif(batch: Int = 40, onProgress: (done: Int) -> Unit = {}): Int = withContext(Dispatchers.IO) {
        // 写真の位置を読む許可が、前に読んだときから増えていたら、位置のない写真を読み直す
        // （許可がないと、ほかのアプリの写真の位置は伏せられて、位置のない写真として読まれている。SPEC 8.7）
        val readable = exifReader.locationReadable
        if (readable != locationMark.readable) {
            if (readable) db.photos().rereadWithoutLocation()
            locationMark.readable = readable
        }
        var done = 0
        while (true) {
            val photos = db.photos().needingExif(ExifReaderVersion, batch)
            if (photos.isEmpty()) break
            done += readAndStore(photos)
            onProgress(done)
        }
        // 読んだ ImageUniqueID・撮影日時・機種・元のファイル名・作られた日時で束ね直す。読んだ枚数が 0 でも（索引の更新のあとに読み終えていることがある）
        shotLinker.relink()
        done
    }

    /**
     * 渡した写真（MediaStore の id）のうち、Exif をまだ読んでいないものだけを読み、束ね直す（編集の書き出しなど）。
     * 位置を読む許可が増えたときの読み直しはしない（位置のない写真ぜんぶを読み直し終えるまで待たせないように。C-7）。
     * 読み直しは、次の readExif で行う。reread なら、もう読んだ写真も読み直す
     */
    suspend fun readExifOf(mediaStoreIds: Collection<Long>, reread: Boolean = false): Int = withContext(Dispatchers.IO) {
        val photos = mediaStoreIds.toList().chunked(SQL_CHUNK).flatMap { db.photos().byMediaStoreIds(it) }
            .filter { (reread || it.exifVersion < ExifReaderVersion) && it.missingSince == null && it.mediaKind == MediaKind.Image }
        val done = if (photos.isEmpty()) 0 else readAndStore(photos)
        shotLinker.relink()
        done
    }

    /** 写真の Exif を読んで書く。読んだ枚数を返す */
    private suspend fun readAndStore(photos: List<PhotoEntity>): Int {
        var done = 0
        // 先に 1 回分を読み、書き込みは 1 つのトランザクションにまとめる（1 枚ごとに一覧や要約が読み直されないように。
        // ファイルを読むあいだは DB を握らない）
        // アプリの編集の書き出しは、保存した時刻を撮影日時にしない（K-6）
        val savedAt = photos.map { it.mediaStoreId }.chunked(SQL_CHUNK).flatMap { db.editRecipes().touching(it) }.associate { it.editMediaStoreId to it.savedAt }
        val read = photos.map { p -> p to exifReader.read(MediaStoreSource.contentUri(MediaKind.Image, p.mediaStoreId), savedAt[p.mediaStoreId]) }
        db.withTransaction {
            for ((p, e) in read) {
                db.photos().updateExif(
                    id = p.id, dateModified = p.dateModified,
                    make = e?.make, model = e?.model, cameraKey = e?.cameraKey, lens = e?.lens,
                    fNumber = e?.fNumber, exposureTime = e?.exposureTime, iso = e?.iso, focalLength = e?.focalLength,
                    takenAt = e?.takenAt, offsetMinutes = e?.offsetMinutes, version = ExifReaderVersion,
                    // MediaStore は DNG などの向きを持たない（0 になる）ので、RAW だけ Exif の向きを使う
                    orientation = e?.orientation?.takeIf { p.fileKind == FileKind.RAW },
                    latitude = e?.latitude, longitude = e?.longitude,
                    imageUniqueId = e?.imageUniqueId,
                    sourceName = e?.sourceName, madeAt = e?.madeAt,
                    takenClock = e?.takenClock, read = e != null,
                )
                done++
            }
        }
        return done
    }

    companion object {
        /** 消えた行を付け替えのために残す期間 */
        val KEEP_MISSING_MS = TimeUnit.DAYS.toMillis(30)

        /** IN (...) に渡す id の数の上限（SQLite の変数の数の上限より小さく） */
        private const val SQL_CHUNK = 400
    }
}
