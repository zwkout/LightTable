package io.github.lighttable.data.repo

import androidx.room.withTransaction
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.AlbumSummary
import io.github.lighttable.data.db.CameraDestinationEntity
import io.github.lighttable.data.db.CameraNameEntity
import io.github.lighttable.data.db.CameraSummary
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.data.db.TagEntity
import io.github.lighttable.data.db.TagPhotoEntity
import io.github.lighttable.data.db.TagSummary
import io.github.lighttable.data.media.DeviceFolder
import io.github.lighttable.data.media.ImageFolders
import io.github.lighttable.data.media.IndexScheduler
import io.github.lighttable.data.media.MediaRow
import io.github.lighttable.data.media.MediaSource
import io.github.lighttable.data.media.ShotLinker
import io.github.lighttable.exif.FileKind
import io.github.lighttable.exif.ShotLinking
import io.github.lighttable.geo.PlaceRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext

/** 写真一覧・ビューアの「何の写真か」 */
sealed interface PhotoQuery {
    data class Album(val albumId: Long) : PhotoQuery
    data class Tag(val tagId: Long) : PhotoQuery
    /** cameraKey が null なら「不明なカメラ」 */
    data class Camera(val cameraKey: String?) : PhotoQuery
    /** 地図のしるしにまとめた写真（SPEC 8.7） */
    data class Place(val range: PlaceRange) : PhotoQuery
}

/** アルバム（登録したフォルダ） */
/** フォルダ名に使えない文字 */
private const val INVALID_CHARS = "/\\:*?\"<>|"

/**
 * フォルダ（RELATIVE_PATH。末尾に /）をアルバムとして登録し、その id を返す。まだファイルがなくてもよい（最初のファイルを入れたときにできる）。
 * 同じフォルダのアルバムがあればそれを使い、前に登録を解除していれば登録し直す。
 * 新しいフォルダを作るとき（取り込み先・アルバムに移す）と、編集を Pictures に書き出すとき（SPEC 4.3.3）に使う
 */
suspend fun registerFolder(db: LtDatabase, relativePath: String, now: Long, spellingFromDevice: Boolean = false): Long {
    // 大文字と小文字だけが違う綴りのアルバムも同じフォルダ（端末は区別しない）。端末から読んだ綴りなら、それに合わせる（C-17）
    db.albums().byRelativePathIgnoringCase(relativePath)?.let { a ->
        val path = if (spellingFromDevice) relativePath else a.relativePath
        if (!a.isRegistered || path != a.relativePath) db.albums().update(a.copy(isRegistered = true, relativePath = path, indexedGeneration = if (path != a.relativePath) 0 else a.indexedGeneration))
        return a.id
    }
    return db.albums().insert(AlbumEntity(bucketId = 0, relativePath = relativePath, createdAt = now, position = db.albums().nextPosition()))
}

class AlbumRepository(
    private val db: LtDatabase,
    private val source: MediaSource,
    private val scheduler: IndexScheduler,
    /** 登録を解除したら、別のフォルダの写真との束ね（ショット）を決め直す（SPEC 3.4） */
    private val shotLinker: ShotLinker = ShotLinker(db),
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun observeSummaries(): Flow<List<AlbumSummary>> = db.albums().observeSummaries()

    fun observeHead(albumId: Long, limit: Int): Flow<List<PhotoEntity>> = db.photos().observeAlbumHead(albumId, limit)

    fun observe(albumId: Long): Flow<AlbumEntity?> = db.albums().observe(albumId)

    /** 端末内のフォルダの一覧（「フォルダを表示」）。写真の多い順 */
    suspend fun deviceFolders(): List<DeviceFolder> = withContext(Dispatchers.IO) {
        source.listFolders().sortedByDescending { it.count }
    }

    suspend fun registeredPaths(): Set<String> = db.albums().registered().map { it.relativePath }.toSet()

    /** 登録前のフォルダのサムネイル用に、新しい順に limit 件 */
    suspend fun folderHead(relativePath: String, limit: Int): List<MediaRow> = withContext(Dispatchers.IO) {
        source.folderHead(relativePath, limit)
    }

    /** 「フォルダを表示」の決定：選んだフォルダを登録し、外したフォルダの登録を解除する */
    suspend fun applySelection(folders: List<DeviceFolder>, selected: Set<String>) {
        val registered = registeredPaths()
        folders.filter { it.relativePath in selected && it.relativePath !in registered }.forEach { register(it) }
        registered.filter { it !in selected }.forEach { path -> db.albums().byRelativePath(path)?.let { unregister(it.id) } }
    }

    /** フォルダを登録する。前に登録を解除したフォルダなら、そのまま戻す（タグも戻る） */
    suspend fun register(folder: DeviceFolder): Long {
        // 大文字と小文字だけが違う綴りの前の行も同じフォルダ。綴りは端末に合わせる（C-17）
        val existing = db.albums().byRelativePathIgnoringCase(folder.relativePath)
        val id = if (existing != null) {
            db.albums().update(existing.copy(isRegistered = true, relativePath = folder.relativePath, bucketId = folder.bucketId, indexedGeneration = 0))
            existing.id
        } else {
            db.albums().insert(
                AlbumEntity(bucketId = folder.bucketId, relativePath = folder.relativePath, createdAt = now(), position = db.albums().nextPosition()),
            )
        }
        scheduler.request()
        return id
    }

    /**
     * 新しいフォルダ（parent/名前/）を登録する。取り込み先（DCIM）に使う。アルバムに移すときは [newFolder]。
     * 実際のフォルダは、最初のファイルを入れたときにできる。名前に使えない文字があれば null。同じフォルダがあればそれを使う。
     */
    suspend fun createFolder(name: String, parent: String = "DCIM"): Long? =
        folderPath(name, parent)?.let { registerFolder(db, it, now()) }

    /**
     * 新しいフォルダ（parent/名前/）の、まだ登録していないアルバム（id は 0）。同じフォルダのアルバムがあればそれ（登録を解除したものも）。
     * アルバムに移すときに使い、登録は端末の確認のあとに PhotoMover がする（端末の確認を断ったときに、0 枚のアルバムを残さない。K-9）。
     * 名前に使えない文字があれば null
     */
    suspend fun newFolder(name: String, parent: String): AlbumEntity? =
        folderPath(name, parent)?.let { path -> db.albums().byRelativePathIgnoringCase(path) ?: AlbumEntity(bucketId = 0, relativePath = path, createdAt = now()) }

    private fun folderPath(name: String, parent: String): String? {
        val n = name.trim()
        if (n.isEmpty() || n.any { it in INVALID_CHARS } || n.startsWith('.')) return null
        return "$parent/$n/"
    }

    /** 登録を解除する。ファイルには触れない。束ねていた別のフォルダの写真は、カメラ・タグの一覧に 1 枚で戻る */
    suspend fun unregister(albumId: Long) {
        val a = db.albums().get(albumId) ?: return
        db.albums().update(a.copy(isRegistered = false))
        shotLinker.relink()
    }

    /** アプリ内だけの表示名。null か空ならフォルダ名に戻す */
    suspend fun rename(albumId: Long, name: String?) {
        val a = db.albums().get(albumId) ?: return
        db.albums().update(a.copy(displayName = name?.trim()?.ifEmpty { null }))
    }
}

/** 写真 */
class PhotoRepository(
    private val db: LtDatabase,
    /** 表紙の固定を変えたら、ショットの表紙を決め直す（SPEC 3.4） */
    private val shotLinker: ShotLinker = ShotLinker(db),
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun observe(query: PhotoQuery): Flow<List<PhotoEntity>> = when (query) {
        is PhotoQuery.Album -> db.photos().observeAlbum(query.albumId)
        is PhotoQuery.Tag -> db.photos().observeTag(query.tagId)
        is PhotoQuery.Camera -> db.photos().observeCamera(query.cameraKey)
        is PhotoQuery.Place -> query.range.bounds.let { db.photos().observePlace(it.south, it.west, it.north, it.east) }
            .map { list -> if (query.range.except.isEmpty()) list else list.filter { it.id !in query.range.except } }
    }

    /** 表示しているアルバムのすべての写真（タグを付ける写真を選ぶ画面。SPEC 4.3） */
    fun observeEverything(): Flow<List<PhotoEntity>> = db.photos().observeEverything()

    /** 地図のタブに並べる写真（位置のある静止画。SPEC 8.7） */
    fun observeMapped(): Flow<List<PhotoEntity>> = db.photos().observeMapped()

    suspend fun get(id: Long): PhotoEntity? = db.photos().get(id)

    /** RAW+JPG の組の全員（組でなければ自分だけ） */
    suspend fun members(photo: PhotoEntity): List<PhotoEntity> =
        photo.pairKey?.let { db.photos().pairMembers(it) } ?: listOf(photo)

    /**
     * ショット（別のフォルダにある同じ写真。SPEC 3.4）の写真ごとの組（消えていないファイル）。
     * 組の代表の作られた日時が新しい順（ショットの表紙と同じ順。いちばん後ろが元の写真）。束ねていなければ、この写真の組だけ
     */
    suspend fun shotGroups(photo: PhotoEntity): List<List<PhotoEntity>> {
        suspend fun present(p: PhotoEntity) = members(p).filter { it.missingSince == null }.ifEmpty { listOf(p) }
        val own = present(photo)
        // ショットの鍵は組の代表だけが持つ
        val key = own.firstNotNullOfOrNull { it.shotKey } ?: return listOf(own)
        val heads = db.photos().shotMembers(key).filter { it.missingSince == null && it.id !in own.map { o -> o.id } }
        val ownHead = own.firstOrNull { it.shotKey == key } ?: photo
        return (listOf(ownHead to own) + heads.map { it to present(it) })
            .sortedWith(
                compareByDescending<Pair<PhotoEntity, List<PhotoEntity>>> { ShotLinking.madeTime(it.first.madeAt, it.first.takenAt, it.first.dateModified) }
                    .thenByDescending { it.first.fileKind != FileKind.RAW }.thenByDescending { it.first.id },
            )
            .map { it.second }
    }

    /**
     * ショットの表紙に固定する（pinned = false なら固定をやめ、作られた日時のいちばん新しいものに戻す。SPEC 3.4）。
     * headId はショットの候補になる組の代表。1 つのショットに固定は 1 つなので、ほかの写真の固定を外してから書く。
     * 書いたあと束ね直すので、カメラ・タグの一覧の表紙がすぐ替わる。決め直したあとの表紙の id を返す
     */
    suspend fun setCoverPinned(headId: Long, pinned: Boolean): Long? {
        db.withTransaction {
            val head = db.photos().get(headId) ?: return@withTransaction
            head.shotKey?.let { db.photos().clearCoverPins(it) }
            db.photos().setCoverPin(head.id, if (pinned) now() else null)
        }
        shotLinker.relink()
        val key = db.photos().get(headId)?.shotKey ?: return null
        return db.photos().shotMembers(key).firstOrNull { it.isShotPrimary }?.id
    }
}

/** タグ。写真に付けると、RAW+JPG の組の両方に付く */
class TagRepository(private val db: LtDatabase, private val now: () -> Long = System::currentTimeMillis) {

    companion object {
        /** 近い日のタグとみなす前後の日数 */
        const val NEAR_DAYS = 3
        /** 近い日のタグがないときに出す、最近使ったタグの数 */
        const val RECENT_TAGS = 5
        private const val NEAR_WINDOW = NEAR_DAYS * 24L * 60 * 60 * 1000

        /** IN (...) に渡す id の数の上限（SQLite の変数の数の上限より小さく。ほかの IN 句と同じ 500） */
        private const val SQL_CHUNK = 500
    }

    sealed interface CreateResult {
        data class Created(val id: Long) : CreateResult
        data class Exists(val id: Long) : CreateResult
        data object Blank : CreateResult
    }

    fun observeSummaries(): Flow<List<TagSummary>> = db.tags().observeSummaries()
    fun observeAll(): Flow<List<TagEntity>> = db.tags().observeAll()
    fun observeAlbumsOf(tagId: Long): Flow<List<AlbumEntity>> = db.tags().observeAlbumsOfTag(tagId)
    fun observeHead(tagId: Long, limit: Int): Flow<List<PhotoEntity>> = db.photos().observeTagHead(tagId, limit)
    fun observe(tagId: Long): Flow<TagEntity?> = db.tags().observe(tagId)
    fun observeOfPhoto(photoId: Long): Flow<List<TagEntity>> = db.tags().observeOfPhoto(photoId)

    /**
     * 撮影日時が times の範囲の前後 NEAR_DAYS 日にある写真に付いたタグの id。
     * タグは旅行などの思い出のまとまりなので、付けるときは近い日のタグだけを候補に出す（SPEC 4.3）
     */
    fun observeNear(times: Collection<Long>): Flow<Set<Long>> =
        if (times.isEmpty()) flowOf(emptySet())
        else db.tags().observeNearIds(times.min() - NEAR_WINDOW, times.max() + NEAR_WINDOW).map { it.toSet() }

    /** タグのシートの候補：近い日のタグ。1 つもなければ、最近使ったタグ（2026-12-29 に利用者が決めた。SPEC 4.3） */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeSuggested(times: Collection<Long>): Flow<Set<Long>> =
        observeNear(times).flatMapLatest { near ->
            if (near.isNotEmpty()) flowOf(near) else db.tags().observeRecentIds(RECENT_TAGS).map { it.toSet() }
        }

    /**
     * 選んだ写真のすべてに付いているタグの id。
     * SQLite の変数の上限を超えないよう、SQL_CHUNK 枚ずつ数えて、どの組にも付いているタグを残す（「すべて選択」で何万枚にもなる）
     */
    fun observeOnAll(photoIds: Collection<Long>): Flow<Set<Long>> {
        val chunks = photoIds.distinct().chunked(SQL_CHUNK)
        if (chunks.isEmpty()) return flowOf(emptySet())
        return combine(chunks.map { c -> db.tags().observeOnAll(c, c.size) }) { lists ->
            lists.map { it.toSet() }.reduce { acc, s -> acc intersect s }
        }
    }

    suspend fun create(name: String): CreateResult {
        val n = name.trim().replace(Regex("\\s+"), " ")
        if (n.isEmpty()) return CreateResult.Blank
        db.tags().byName(n)?.let { return CreateResult.Exists(it.id) }
        return CreateResult.Created(db.tags().insert(TagEntity(name = n, createdAt = now(), position = db.tags().nextPosition())))
    }

    /** 名前を変える。空や、ほかのタグと同じ名前なら false */
    suspend fun rename(tagId: Long, name: String): Boolean {
        val n = name.trim().replace(Regex("\\s+"), " ")
        if (n.isEmpty()) return false
        val other = db.tags().byName(n)
        if (other != null && other.id != tagId) return false
        val tag = db.tags().get(tagId) ?: return false
        db.tags().update(tag.copy(name = n))
        return true
    }

    suspend fun delete(tagId: Long) = db.tags().delete(tagId)

    /** 写真（代表の id）にタグを付ける。組の相方にも付ける */
    suspend fun add(tagId: Long, photoIds: Collection<Long>) = db.withTransaction {
        val t = now()
        db.tags().link(expand(photoIds).map { TagPhotoEntity(tagId, it, t) })
    }

    suspend fun remove(tagId: Long, photoIds: Collection<Long>) = db.withTransaction {
        expand(photoIds).chunked(SQL_CHUNK).forEach { db.tags().unlink(tagId, it) }
    }

    /**
     * 写真に、組の相方と、ショット（別のフォルダにある同じ写真。SPEC 3.4）のほかの写真とその組の相方を足す。
     * どの画面から付け外ししても、ショットの全ファイルにそろう。
     * 消えた行（missingSince あり）は除く。
     * 消えた行に付け外しすると、その行があとで別のファイルに付け替わったとき、関係のないタグを持ち込むため
     */
    private suspend fun expand(photoIds: Collection<Long>): Set<Long> {
        val out = LinkedHashSet<Long>()
        /** 写真と、その組の相方（消えていないもの）。ショットの鍵は組の代表だけが持つ */
        suspend fun withPair(p: PhotoEntity): List<PhotoEntity> =
            listOf(p) + (p.pairKey?.let { k -> db.photos().pairMembers(k).filter { it.id != p.id && it.missingSince == null } } ?: emptyList())
        for (id in photoIds) {
            val p = db.photos().get(id) ?: continue
            val pair = withPair(p)
            out += pair.map { it.id }
            pair.mapNotNull { it.shotKey }.distinct().forEach { k ->
                db.photos().shotMembers(k).filter { it.missingSince == null && it.id !in out }.forEach { m -> out += withPair(m).map { it.id } }
            }
        }
        return out
    }
}

/** カメラ（Exif の機種でまとめたもの） */
class CameraRepository(private val db: LtDatabase) {

    fun observeSummaries(): Flow<List<CameraSummary>> = db.photos().observeCameraSummaries()
    fun observeHead(cameraKey: String?, limit: Int): Flow<List<PhotoEntity>> = db.photos().observeCameraHead(cameraKey, limit)

    /**
     * 利用者が付けた機種の表示名（機種 → 表示名）。ライブラリのカメラのタブの見出し、カメラの写真の画面の題名、
     * ギャラリーの冒頭の機種に使う
     */
    fun observeNames(): Flow<Map<String, String>> =
        db.cameraNames().observeAll().map { list -> list.associate { it.cameraKey to it.name } }.onEach { lastNames = it }

    /** 最後に読んだ表示名。写真の画面を開いた最初のコマから、付けた名前で題名を出すのに使う（ライブラリが先に読んでいる） */
    @Volatile
    var lastNames: Map<String, String> = emptyMap()
        private set

    /** 機種の表示名（付けた名前がなければ機種名）。最後に読んだ値から引く */
    fun cachedName(cameraKey: String): String = lastNames[cameraKey] ?: cameraKey

    /** 機種の表示名を変える。空か機種名と同じなら、付けた名前を消して機種名に戻す */
    suspend fun rename(cameraKey: String, name: String) {
        val n = name.trim()
        if (n.isEmpty() || n == cameraKey) db.cameraNames().delete(cameraKey)
        else db.cameraNames().upsert(CameraNameEntity(cameraKey, n))
    }
}

/** 機種ごとの前回の取り込み先 */
class DestinationRepository(private val db: LtDatabase, private val now: () -> Long = System::currentTimeMillis) {
    /**
     * 前回の取り込み先。そのアルバムの登録を解除していれば null（解除したフォルダに取り込まないように。B-2）。
     * DCIM・Pictures の外のアルバムも null（そこには取り込めない。F-3、2026-12-03 に利用者が決めた）
     */
    suspend fun get(cameraKey: String): Long? =
        db.cameraDestinations().get(cameraKey)?.albumId?.takeIf { id ->
            db.albums().get(id)?.let { it.isRegistered && ImageFolders.accepts(it.relativePath) } == true
        }
    suspend fun remember(cameraKey: String, albumId: Long) =
        db.cameraDestinations().upsert(CameraDestinationEntity(cameraKey, albumId, now()))

    /** 覚えているもの（saved。observeAll）のうち、いま取り込める取り込み先だけ（[get]）。機種 → アルバム */
    suspend fun importable(saved: List<CameraDestinationEntity>): Map<String?, Long> =
        // buildMap の中で get と書くと、作りかけの Map の get になる（いつも null）ので使わない
        saved.mapNotNull { s -> get(s.cameraKey)?.let { s.cameraKey to it } }.toMap()

    /** 覚えている機種と取り込み先（機種の名前順） */
    fun observeAll(): Flow<List<CameraDestinationEntity>> = db.cameraDestinations().observeAll()
}
