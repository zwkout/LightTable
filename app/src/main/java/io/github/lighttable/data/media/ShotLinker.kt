package io.github.lighttable.data.media

import androidx.room.withTransaction
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.exif.FileKind
import io.github.lighttable.exif.ShotLinking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 別のフォルダにある同じショットの写真を束ね直して、DB に書く（SPEC 3.4。判定は ShotLinking）。
 * カメラ・タグの一覧は、ショットの表紙だけを出す。アルバムの一覧はフォルダごとのまま。
 * 索引の更新、Exif の読み取り、アルバムの登録の解除のあとに呼ぶ。
 */
class ShotLinker(
    private val db: LtDatabase,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    /** 束ね直す。値が変わった行だけを書き、書いた行の数を返す */
    suspend fun relink(): Int = mutex.withLock {
        withContext(Dispatchers.IO) {
            val candidates = db.photos().shotCandidates()
            val decided = ShotLinking.link(
                candidates.map {
                    ShotLinking.Item(
                        id = it.id, albumId = it.albumId, cameraKey = it.cameraKey!!, clock = it.takenClock!!,
                        takenAt = it.takenAt, imageUniqueId = it.imageUniqueId,
                        dateModified = it.dateModified, isRaw = it.fileKind == FileKind.RAW,
                        fileName = it.fileName, sourceName = it.sourceName, madeAt = it.madeAt, pinnedAt = it.coverPinnedAt,
                    )
                },
            )
            // 候補の今の値と、候補から外れたのにショットの鍵を持つ行（登録を解除したアルバム、消えた行、組の相方になった行など）
            val current = (candidates + db.photos().inShots()).associateBy { it.id }
            val changes = current.values.mapNotNull { p ->
                val r = decided[p.id] ?: ShotLinking.Result(null, true)
                if (p.shotKey == r.shotKey && p.isShotPrimary == r.isPrimary) null else Triple(p, r.shotKey, r.isPrimary)
            }
            if (changes.isEmpty()) return@withContext 0
            val t = now()
            db.withTransaction {
                changes.forEach { (p, key, primary) -> db.photos().setShot(p.id, key, primary) }
                // 新しく写真が入ったショットでは、タグを全員（組の相方も）にそろえる。入った写真はショットのタグを引き継ぎ、
                // 入った写真のタグもショットのほかの写真に広がる（2026-11-28 に利用者が決めた。SPEC 3.4）
                changes.mapNotNullTo(HashSet()) { (p, key, _) -> key?.takeIf { it != p.shotKey } }.forEach { key ->
                    db.tags().shareInShot(key, t)
                }
            }
            changes.size
        }
    }
}
