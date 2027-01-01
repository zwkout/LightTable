package io.github.lighttable.manage

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import androidx.room.withTransaction
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.data.media.MediaIndexer
import io.github.lighttable.data.media.MediaStoreSource
import io.github.lighttable.data.repo.registerFolder
import io.github.lighttable.importer.ConflictPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 写真をほかのアルバム（登録済みのフォルダ）へ移す（SPEC 4.3.5）。
 * - 写真ごとに、組のファイル（RAW・JPG・編集済み）をまとめて移す。片方だけは移さない。DCIM・Pictures の外のアルバムの写真は、
 *   Pictures にある編集の書き出しも一緒に移す（exports）
 *   （組の途中で失敗したら、移した分を元のフォルダと名前へ戻す。戻せなかったファイルだけ、DB を実際の場所に合わせる）
 * - ファイルの中身は変えない。MediaStore の RELATIVE_PATH を変えるだけ（MediaStore の id はそのまま）
 * - ほかのアプリが作ったファイルは、先に端末の確認（createWriteRequest）を 1 回通す。その URI は foreign に入る
 * - 移し先に同じ名前があれば、スキップするか、組の全員に同じ番号を付けて両方残す
 * - DB の albumId を移し先に直すので、タグと編集の設定は付いたまま
 * - 移し先が新しいフォルダなら、端末の確認のあと、移し始める直前に登録する。1 枚も移せなければ登録を戻す（断ったり失敗したりしたときに、
 *   0 枚のアルバムを残さない。K-9）。移したあとに登録すると、途中でアプリが終わったとき、移した写真がどのアルバムにも出なくなる
 */
class PhotoMover(
    private val context: Context,
    private val db: LtDatabase,
    private val indexer: MediaIndexer,
    /**
     * 写真（組の代表）の、組の外にある編集の書き出し。DCIM・Pictures の外のアルバムの写真の、Pictures にある書き出し（PhotoEditor.exportsElsewhere）。
     * 組のファイルと一緒に移す（2026-12-03 に利用者が決めた。SPEC 4.3.5）
     */
    private val exports: suspend (PhotoEntity) -> List<PhotoEntity> = { emptyList() },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val resolver: ContentResolver get() = context.contentResolver

    /** 移す準備。dest は移し先（まだ登録していない新しいフォルダなら id は 0）、groups は写真ごとの組のファイル、clashes は名前が重なる写真の数、foreign は確認の要るファイル */
    data class Prepared(val dest: AlbumEntity, val groups: List<List<PhotoEntity>>, val clashes: Int, val foreign: List<Uri>, val taken: Set<String>)

    suspend fun prepare(photoIds: Collection<Long>, dest: AlbumEntity): Prepared = withContext(Dispatchers.IO) {
        val groups = photoIds.mapNotNull { db.photos().get(it) }
            .filter { it.albumId != dest.id }
            .map { p ->
                val members = (p.pairKey?.let { k -> db.photos().pairMembers(k) } ?: listOf(p)).filter { it.missingSince == null && it.albumId == p.albumId }
                // 外のアルバムの写真は、Pictures にある編集の書き出しも（移し先にすでにあるものは除く）
                members + exports(p).filter { e -> e.missingSince == null && e.albumId != dest.id && members.none { it.id == e.id } }
            }
            .filter { it.isNotEmpty() }
            .distinctBy { g -> g.map { it.id }.sorted() }
        val taken = namesIn(dest.relativePath).mapTo(HashSet()) { it.lowercase() }
        val clashes = groups.count { g -> g.any { it.fileName.lowercase() in taken } }
        val me = context.packageName
        val foreign = groups.flatten().map { uri(it) }.filter { owner(it) != me }
        Prepared(dest, groups, clashes, foreign, taken)
    }

    /** 移す。移した写真の数を返す。onProgress には、済んだ写真（飛ばしたものも）の数と全体の数を、始める前と写真ごとに渡す（G-2） */
    suspend fun move(prepared: Prepared, policy: ConflictPolicy, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): Int = withContext(Dispatchers.IO) {
        val taken = HashSet(prepared.taken)
        var moved = 0
        val total = prepared.groups.size
        onProgress(0, total)
        var placed = false
        indexer.exclusive {
            // 移し先が登録していないフォルダなら、ここで登録する
            val isNew = prepared.dest.id == 0L || !prepared.dest.isRegistered
            val destId = if (isNew) registerFolder(db, prepared.dest.relativePath, now()) else prepared.dest.id
            for ((i, group) in prepared.groups.withIndex()) {
                if (i > 0) onProgress(i, total)
                val names = group.map { it.fileName }
                val clash = names.any { it.lowercase() in taken }
                if (clash && policy == ConflictPolicy.Skip) continue
                val newNames = if (clash) SelectionActions.numbered(names, taken) else names
                // 移せたファイル（元の行と、移し先で付けた名前）
                val done = ArrayList<Pair<PhotoEntity, String>>()
                for ((p, name) in group.zip(newNames)) {
                    if (!relocate(p, prepared.dest.relativePath, name.takeIf { it != p.fileName })) break
                    done += p to name
                }
                val stranded = if (done.size == group.size) {
                    moved++
                    done
                } else {
                    // 組の途中で失敗した：組が分かれて別々の写真にならないよう、移したファイルをそれぞれ元のフォルダと名前へ戻す
                    // （外のアルバムの写真の編集の書き出しは、元の写真と別のフォルダにある）
                    done.asReversed().filterNot { (p, name) ->
                        val back = db.albums().get(p.albumId)?.relativePath
                        back != null && relocate(p, back, p.fileName.takeIf { it != name })
                    }
                }
                // 移し先に残ったファイル（組を移せた、または戻せなかった）は、DB も移し先へ（DB とファイルの場所をそろえる）
                // 場所の列だけを書く（移す準備のあとに固定した表紙などを、準備のときの行で上書きしないように）
                if (stranded.isNotEmpty()) {
                    db.withTransaction { stranded.forEach { (p, name) -> db.photos().setLocation(p.id, destId, name) } }
                    placed = true
                }
                stranded.forEach { (_, name) -> taken += name.lowercase() }
            }
            if (isNew && !placed) db.albums().get(destId)?.let { db.albums().update(it.copy(isRegistered = false)) }
        }
        onProgress(total, total)
        indexer.sync()
        moved
    }

    /** ファイルをフォルダ relativePath へ移す。name が null なら名前はそのまま。移せたら true */
    private fun relocate(p: PhotoEntity, relativePath: String, name: String?): Boolean {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            if (name != null) put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        }
        return runCatching { resolver.update(uri(p), values, null, null) > 0 }
            .onFailure { Log.w("LtMove", "移せなかった: ${p.fileName} → $relativePath", it) }
            .getOrDefault(false)
    }

    private fun uri(p: PhotoEntity) = MediaStoreSource.contentUri(p.mediaKind, p.mediaStoreId)

    private fun owner(uri: Uri): String? =
        runCatching { resolver.query(uri, arrayOf(MediaStore.MediaColumns.OWNER_PACKAGE_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()

    /** 移し先のフォルダにあるファイルの名前 */
    private fun namesIn(relativePath: String): List<String> {
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.RELATIVE_PATH} = ?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(relativePath))
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        }
        return resolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), args, null)?.use { c ->
            buildList { while (c.moveToNext()) c.getString(0)?.let(::add) }
        }.orEmpty()
    }
}
