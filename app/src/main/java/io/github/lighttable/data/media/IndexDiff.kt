package io.github.lighttable.data.media

import io.github.lighttable.data.db.EditRecipeEntity
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.exif.ExifReaderVersion
import io.github.lighttable.exif.FileKind
import io.github.lighttable.exif.RawPairing
import kotlin.math.abs

/**
 * 索引の差分（Android に依存しない）。MediaStore の今の行と DB の行を比べて、
 * 足す行・直す行・消えた行を決める。消えた行はすぐ消さず missingSince を付ける（SPEC 3.3）。
 */
object IndexDiff {

    data class Result(
        val inserts: List<PhotoEntity>,
        val updates: List<PhotoEntity>,
        /** MediaStore から消えた行の id */
        val missing: List<Long>,
        val unchanged: Int,
        /** 足す行のうち、MediaStore の撮影日時（DATE_TAKEN）が空のもの（MediaStore の id）。撮影日時は空（静止画は Exif を読むまで） */
        val undated: Set<Long> = emptySet(),
    )

    /**
     * MediaStore の id は、端末の索引の作り直しや機種変更の復元で、別のファイルに振り直されることがある。
     * id が同じでも同じファイルと言えなければ（sameFile）別のファイルとして扱い、
     * 古い行は「消えた行」に、新しい行は「足す行」に回す（付け替えは MediaIndexer が名前 + サイズ + 撮影日時で行う）。
     * その場の改名（名前だけ変わる）と編集（同じ名前で中身が変わる）は、同じファイルとして直す。
     */
    fun diff(albumId: Long, existing: List<PhotoEntity>, rows: List<MediaRow>): Result {
        val byMediaId = existing.associateBy { it.mediaStoreId }
        // 同じファイルと分かった行（photo の id）
        val seen = HashSet<Long>()
        val inserts = ArrayList<PhotoEntity>()
        val updates = ArrayList<PhotoEntity>()
        val undated = HashSet<Long>()
        var unchanged = 0
        for (row in rows) {
            val old = byMediaId[row.id]?.takeIf { sameFile(it, row.fileName, row.sizeBytes, row.dateModified) }
            if (old != null) seen += old.id
            when {
                old == null -> {
                    inserts += fromRow(albumId, row)
                    if (row.dateTaken == null) undated += row.id
                }
                old.missingSince != null || old.generation != row.generation || old.sizeBytes != row.sizeBytes ||
                    old.dateModified != row.dateModified || old.fileName != row.fileName ||
                    // 動画の撮影日時は MediaStore の値だけで決まる。前の版で更新日時で埋めた動画は、ここで空に戻す（G-17）
                    (old.mediaKind == MediaKind.Video && old.takenAt != row.dateTaken) -> updates += refresh(old, albumId, row)
                else -> unchanged++
            }
        }
        val missing = existing.filter { it.id !in seen && it.missingSince == null }.map { it.id }
        return Result(inserts, updates, missing, unchanged, undated)
    }

    /**
     * 同じ MediaStore の id の行が、同じファイルを指しているか。
     * 名前（大文字小文字を無視）が同じか、サイズと更新日時（秒）の両方が同じなら同じファイル。
     * 改名では更新日時は変わらない（API 36・33 で確かめた。docs/ideas/05-device-check.md 3）。
     * サイズだけでは決めない（圧縮なしの RAW は、全部が同じサイズになる機種がある）
     */
    fun sameFile(old: PhotoEntity, fileName: String, sizeBytes: Long, dateModified: Long): Boolean =
        old.fileName.equals(fileName, ignoreCase = true) || (old.sizeBytes == sizeBytes && old.dateModified == dateModified)

    /**
     * 新しい行。撮影日時は MediaStore の値。なければ空（静止画の撮影日時は Exif で決める。分からない写真・動画を更新日時で埋めると、
     * 撮った写真のあいだに割り込む。G-16・G-17）。Exif はあとで読む（動画は読まない）
     */
    fun fromRow(albumId: Long, row: MediaRow): PhotoEntity = PhotoEntity(
        mediaStoreId = row.id,
        albumId = albumId,
        mediaKind = row.mediaKind,
        fileKind = if (row.mediaKind == MediaKind.Video) FileKind.VIDEO else FileKind.of(row.fileName, row.mimeType),
        fileName = row.fileName,
        mimeType = row.mimeType,
        sizeBytes = row.sizeBytes,
        dateModified = row.dateModified,
        generation = row.generation,
        takenAt = row.dateTaken,
        width = row.width,
        height = row.height,
        orientation = row.orientation,
        durationMs = row.durationMs,
        exifVersion = if (row.mediaKind == MediaKind.Video) ExifReaderVersion else 0,
    )

    /** 既存の行を MediaStore の値で直す。中身が変わったなら Exif を読み直す */
    fun refresh(old: PhotoEntity, albumId: Long, row: MediaRow): PhotoEntity {
        val contentChanged = old.sizeBytes != row.sizeBytes || old.dateModified != row.dateModified
        val fresh = fromRow(albumId, row)
        return old.copy(
            albumId = albumId,
            fileName = row.fileName,
            fileKind = fresh.fileKind,
            mimeType = row.mimeType,
            sizeBytes = row.sizeBytes,
            dateModified = row.dateModified,
            generation = row.generation,
            width = row.width,
            height = row.height,
            // RAW の向きは Exif から読んだもの（MediaStore では 0）。中身が同じなら残す
            orientation = if (fresh.fileKind == FileKind.RAW && row.orientation == 0 && !contentChanged) old.orientation else row.orientation,
            durationMs = row.durationMs,
            // Exif を読んだ静止画は、読んだ撮影日時のまま（Exif になければ空のまま。MediaStore の値で埋めない。G-16）
            takenAt = when {
                // 動画は MediaStore の値だけ（更新日時で埋めない。G-17）
                contentChanged || old.mediaKind == MediaKind.Video -> fresh.takenAt
                old.mediaKind == MediaKind.Image && old.exifVersion > 0 -> old.takenAt
                else -> old.takenAt ?: fresh.takenAt
            },
            exifVersion = if (contentChanged) fresh.exifVersion else old.exifVersion,
            missingSince = null,
        )
    }

    /**
     * 移動・リネームの付け替え：新しく現れたファイルと、消えた行のうち
     * 「ファイル名 + サイズ + 撮影日時」が一致するものを選ぶ（SPEC 3.3）。撮影日時は両方にあるときだけ、sameTakenAt で比べる。
     * いくつも合えば、最後に消えた行（そのファイルのいちばん新しい控え。古い行は前の付け替えに失敗した残り）、
     * 同じなら撮影日時の差がいちばん小さいものを選ぶ。
     * @param freshDated 新しい行の撮影日時が MediaStore の DATE_TAKEN か。false（MediaStore に撮影日時がない）なら撮影日時は比べない
     */
    fun relinkTarget(fresh: PhotoEntity, missing: List<PhotoEntity>, freshDated: Boolean = true): PhotoEntity? {
        val freshTaken = fresh.takenAt.takeIf { freshDated }
        fun distance(old: PhotoEntity): Long = if (old.takenAt == null || freshTaken == null) 0L else abs(old.takenAt / 1000 - freshTaken / 1000)
        return missing.filter { old ->
            old.missingSince != null &&
                old.fileName.equals(fresh.fileName, ignoreCase = true) &&
                old.sizeBytes == fresh.sizeBytes &&
                (old.takenAt == null || freshTaken == null || sameTakenAt(old.takenAt, freshTaken))
        }.minWithOrNull(compareByDescending<PhotoEntity> { it.missingSince }.thenBy { distance(it) })
    }

    /**
     * 2 つの撮影日時（ミリ秒）が同じ 1 枚のものと言えるか（2026-11-13 に利用者が決めた。SPEC 11 章）。
     * - 秒にそろえて、差が 1 秒以内（MediaStore は秒未満まで持ち、アプリの Exif の読み取りは秒まで）
     * - 時差の分の差：14 時間以内で、15 分の倍数 ±1 秒（時差のない Exif を、MediaStore とアプリが別の時間帯で読んだ）
     */
    fun sameTakenAt(a: Long, b: Long): Boolean {
        val d = abs(Math.floorDiv(a, 1000L) - Math.floorDiv(b, 1000L))
        val quarters = (d + QUARTER_HOUR_S / 2) / QUARTER_HOUR_S
        return quarters <= MAX_OFFSET_S / QUARTER_HOUR_S && abs(d - quarters * QUARTER_HOUR_S) <= 1
    }

    private const val QUARTER_HOUR_S = 15 * 60L
    private const val MAX_OFFSET_S = 14 * 3600L

    /**
     * 編集の設定（MediaStore の id で結んでいる）を、索引の更新で id が変わった行に合わせて直す。
     * @param recipes 直す対象になりうる設定（moved・released のどれかの id を使っているもの）
     * @param moved 付け替えた行の、元の id → 新しい id
     * @param released 別のファイルに使われた id（その id の元のファイルは、付け替えられていなければもう分からない）
     * @return 残す設定（id は新しいもの）。元の写真か書き出しのどちらかが分からなくなった設定は捨てる
     */
    fun remapRecipes(recipes: List<EditRecipeEntity>, moved: Map<Long, Long>, released: Set<Long>): List<EditRecipeEntity> {
        val taken = moved.values.toSet()
        fun map(id: Long): Long? = moved[id] ?: id.takeIf { it !in released && it !in taken }
        return recipes.mapNotNull { r ->
            val edit = map(r.editMediaStoreId) ?: return@mapNotNull null
            val source = map(r.sourceMediaStoreId) ?: return@mapNotNull null
            r.copy(editMediaStoreId = edit, sourceMediaStoreId = source)
        }.distinctBy { it.editMediaStoreId }
    }

    /**
     * アルバム内の RAW+JPG の組を決め直す。変わった行だけ返す。
     * @param recipes 編集の設定のある書き出しの行の id → 設定の元の行の id（元がこのアルバムにないか、もうなければ null）。
     *   編集の書き出しは、元とつながっているときだけ組に入れる（C-19）
     */
    fun repair(albumId: Long, present: List<PhotoEntity>, recipes: Map<Long, Long?> = emptyMap()): List<PhotoEntity> {
        val pairs = RawPairing.pair(
            present.map { RawPairing.Item(it.id, it.fileName, it.fileKind, takenAt = it.takenAt, editOf = if (it.id in recipes) RawPairing.EditLink.Recipe(recipes[it.id]) else null) },
            sameTime = ::sameTakenAt,
        )
        return present.mapNotNull { p ->
            val r = pairs.getValue(p.id)
            val key = r.pairKey?.let { "$albumId/$it" }
            if (p.pairKey == key && p.isPairPrimary == r.isPrimary) null else p.copy(pairKey = key, isPairPrimary = r.isPrimary)
        }
    }
}
