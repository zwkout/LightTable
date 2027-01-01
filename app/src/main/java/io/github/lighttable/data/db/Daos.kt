package io.github.lighttable.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

// 一覧に出す写真の条件：消えていない、ペアの代表、登録中のアルバム
private const val VISIBLE = "p.missingSince IS NULL AND p.isPairPrimary = 1 AND a.isRegistered = 1"
// 撮影日時の新しい順。撮影日時の分からない写真（null）は最後にまとめる（SPEC 4.3。SQLite の DESC では null が最後に来る）
private const val NEWEST_FIRST = "ORDER BY p.takenAt DESC, p.fileName DESC"
// カメラ・タグの一覧では、別フォルダの写真と束ねたショットの表紙だけを出す（SPEC 3.4）。アルバムの一覧はフォルダごとなので使わない
private const val SHOT_PRIMARY = "p.isShotPrimary = 1"
// ウィジェットで選んだアルバム・タグ・機種のどれかに入る静止画（SPEC 4.5）
private const val WIDGET_SELECTED = """p.mediaKind = 'Image' AND (
    p.albumId IN (:albumIds)
    OR p.id IN (SELECT photoId FROM tag_photo WHERE tagId IN (:tagIds))
    OR p.cameraKey IN (:cameraKeys)
    OR (:unknownCamera AND p.cameraKey IS NULL))"""
// ウィジェットではショットを 1 枚と数える（SPEC 3.4）。選んだものに入るバージョンのうち、表紙を先に、なければ先に入った 1 枚
private const val WIDGET_ONE_PER_SHOT = """(p.shotKey IS NULL OR p.id = (
    SELECT q.id FROM photo q JOIN album b ON b.id = q.albumId
    WHERE q.shotKey = p.shotKey
      AND q.missingSince IS NULL AND q.isPairPrimary = 1 AND b.isRegistered = 1
      AND q.mediaKind = 'Image' AND (
        q.albumId IN (:albumIds)
        OR q.id IN (SELECT photoId FROM tag_photo WHERE tagId IN (:tagIds))
        OR q.cameraKey IN (:cameraKeys)
        OR (:unknownCamera AND q.cameraKey IS NULL))
    ORDER BY q.isShotPrimary DESC, q.id LIMIT 1))"""

/** アルバムと、一覧に出す枚数・最新の撮影日時 */
data class AlbumSummary(
    val id: Long,
    val relativePath: String,
    val displayName: String?,
    val position: Int,
    val count: Int,
    val latestTakenAt: Long?,
) {
    val title: String get() = displayName ?: relativePath.trimEnd('/').substringAfterLast('/')
}

/** タグと枚数 */
data class TagSummary(
    val id: Long,
    val name: String,
    val position: Int,
    val createdAt: Long,
    val count: Int,
    val latestTakenAt: Long?,
)

/** カメラ（機種）と枚数・最終撮影日時。cameraKey が null は「不明なカメラ」 */
data class CameraSummary(
    val cameraKey: String?,
    val count: Int,
    val latestTakenAt: Long?,
)

@Dao
interface AlbumDao {
    @Insert
    suspend fun insert(album: AlbumEntity): Long

    @Update
    suspend fun update(album: AlbumEntity)

    @Query("SELECT * FROM album WHERE id = :id")
    suspend fun get(id: Long): AlbumEntity?

    /** アルバムの場所を書き換える（別のアプリで登録フォルダの名前を変えた・フォルダごと移したとき。SPEC 3.3） */
    @Query("UPDATE album SET relativePath = :relativePath, bucketId = :bucketId WHERE id = :id")
    suspend fun setLocation(id: Long, relativePath: String, bucketId: Long)

    /** 索引を作った世代だけを書く（索引の更新のあいだに変えた登録・表示名を、古い行で上書きしないため） */
    @Query("UPDATE album SET indexedGeneration = :generation WHERE id = :id")
    suspend fun setIndexedGeneration(id: Long, generation: Long)

    @Query("SELECT * FROM album WHERE relativePath = :relativePath")
    suspend fun byRelativePath(relativePath: String): AlbumEntity?

    /**
     * 大文字と小文字を区別せずに引く（端末のフォルダは区別しない。C-17）。同じ綴りがあればそれ、なければ登録中のものを先に
     */
    @Query("SELECT * FROM album WHERE relativePath = :relativePath COLLATE NOCASE ORDER BY relativePath = :relativePath DESC, isRegistered DESC, id LIMIT 1")
    suspend fun byRelativePathIgnoringCase(relativePath: String): AlbumEntity?

    @Query("SELECT * FROM album WHERE isRegistered = 1 ORDER BY position, id")
    suspend fun registered(): List<AlbumEntity>

    @Query("SELECT * FROM album WHERE id = :id")
    fun observe(id: Long): Flow<AlbumEntity?>

    @Query(
        """
        SELECT a.id, a.relativePath, a.displayName, a.position,
               COUNT(p.id) AS count, MAX(p.takenAt) AS latestTakenAt
        FROM album a LEFT JOIN photo p ON p.albumId = a.id AND p.missingSince IS NULL AND p.isPairPrimary = 1
        WHERE a.isRegistered = 1
        GROUP BY a.id
        ORDER BY a.position, a.id
        """,
    )
    fun observeSummaries(): Flow<List<AlbumSummary>>

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM album")
    suspend fun nextPosition(): Int
}

@Dao
interface PhotoDao {
    @Insert
    suspend fun insertAll(photos: List<PhotoEntity>): List<Long>

    @Update
    suspend fun updateAll(photos: List<PhotoEntity>)

    @Query("SELECT * FROM photo WHERE id = :id")
    suspend fun get(id: Long): PhotoEntity?

    /** 索引の更新用：アルバムの全行（消えた行も含む） */
    @Query("SELECT * FROM photo WHERE albumId = :albumId")
    suspend fun allInAlbum(albumId: Long): List<PhotoEntity>

    /** 移動・リネームの付け替え候補：消えた行で、名前とサイズが同じもの */
    @Query("SELECT * FROM photo WHERE missingSince IS NOT NULL AND fileName = :fileName AND sizeBytes = :sizeBytes")
    suspend fun missingMatches(fileName: String, sizeBytes: Long): List<PhotoEntity>

    /** 消えてから一定時間たった行を消す（タグの関連も CASCADE で消える） */
    @Query("DELETE FROM photo WHERE missingSince IS NOT NULL AND missingSince < :before")
    suspend fun purgeMissing(before: Long): Int

    /** Exif をまだ読んでいない静止画 */
    @Query("SELECT * FROM photo WHERE exifVersion < :version AND missingSince IS NULL AND mediaKind = 'Image' ORDER BY takenAt DESC LIMIT :limit")
    suspend fun needingExif(version: Int, limit: Int): List<PhotoEntity>

    /** 位置のない静止画の Exif を読み直させる（写真の位置を読む許可が増えたとき。SPEC 8.7） */
    @Query("UPDATE photo SET exifVersion = 0 WHERE latitude IS NULL AND missingSince IS NULL AND mediaKind = 'Image'")
    suspend fun rereadWithoutLocation(): Int

    /**
     * Exif の項目だけを書く。読んでいる間にファイルが変わっていたら（dateModified が違えば）書かない。
     * 索引の更新と同時に動いても、新しい値を古い値で上書きしないため。
     * 撮影日時は Exif の値にする。Exif に撮影日時がなければ空にする（MediaStore の値で埋めない。G-16）。
     * Exif を読めなかったとき（read = false。CR3 など）だけ、今の値（MediaStore の DATE_TAKEN）のまま
     */
    @Query(
        """
        UPDATE photo SET make = :make, model = :model, cameraKey = :cameraKey, lens = :lens,
            fNumber = :fNumber, exposureTime = :exposureTime, iso = :iso, focalLength = :focalLength,
            takenAt = CASE WHEN :read THEN :takenAt ELSE takenAt END, takenOffsetMinutes = :offsetMinutes, exifVersion = :version,
            takenClock = :takenClock,
            orientation = COALESCE(:orientation, orientation),
            latitude = :latitude, longitude = :longitude, imageUniqueId = :imageUniqueId,
            sourceName = :sourceName, madeAt = :madeAt
        WHERE id = :id AND dateModified = :dateModified
        """,
    )
    suspend fun updateExif(
        id: Long, dateModified: Long, make: String?, model: String?, cameraKey: String?, lens: String?,
        fNumber: Double?, exposureTime: Double?, iso: Int?, focalLength: Double?,
        takenAt: Long?, offsetMinutes: Int?, version: Int,
        /** RAW の向き（MediaStore が持たないので Exif から）。null なら今の値のまま */
        orientation: Int? = null,
        /** 撮った場所（SPEC 8.7）。読めなければ null（位置のない写真） */
        latitude: Double? = null,
        longitude: Double? = null,
        /** Exif の ImageUniqueID（SPEC 3.4）。別フォルダの現像済みを束ねるのに使う */
        imageUniqueId: String? = null,
        /** 現像の元のファイル名（XMP の crs:RawFileName。SPEC 3.4） */
        sourceName: String? = null,
        /** 作られた日時（Exif の DateTime。UTC のミリ秒）。ショットの表紙の順に使う（SPEC 3.4） */
        madeAt: Long? = null,
        /** カメラの時計の日時（時差なし。PhotoEntity.takenClock）。束ねと撮った所の日時の表示に使う（E-3・G-4） */
        takenClock: Long? = null,
        /** Exif を読めたか。false なら撮影日時は今の値のまま */
        read: Boolean = true,
    )

    @Query("SELECT * FROM photo WHERE mediaStoreId IN (:ids)")
    suspend fun byMediaStoreIds(ids: List<Long>): List<PhotoEntity>

    @Query("SELECT * FROM photo WHERE mediaStoreId = :mediaStoreId")
    suspend fun byMediaStoreId(mediaStoreId: Long): PhotoEntity?

    /**
     * MediaStore の id を、別のファイルに使われたので手放す（mediaStoreId は一意なので、行の id の負の値を入れておく）。
     * その行は消えた行として、名前 + サイズ + 撮影日時での付け替えを待つ
     */
    @Query("UPDATE photo SET mediaStoreId = -id, missingSince = COALESCE(missingSince, :at) WHERE id = :id")
    suspend fun releaseMediaStoreId(id: Long, at: Long)

    @Query("SELECT * FROM photo WHERE pairKey = :pairKey")
    suspend fun pairMembers(pairKey: String): List<PhotoEntity>

    /** ショット（別フォルダの写真と束ねたもの）の写真。組の相方は入らない（表紙と同じく、組の代表だけがショットの鍵を持つ） */
    @Query("SELECT * FROM photo WHERE shotKey = :shotKey")
    suspend fun shotMembers(shotKey: String): List<PhotoEntity>

    /**
     * ショットに束ねる候補（ShotLinking）：登録中のアルバムにある、消えていない、組の代表の静止画で、機種と Exif の撮影日時
     * （時計の時刻）のあるもの
     */
    @Query(
        """
        SELECT p.* FROM photo p JOIN album a ON a.id = p.albumId
        WHERE $VISIBLE AND p.mediaKind = 'Image' AND p.cameraKey IS NOT NULL AND p.takenClock IS NOT NULL
        """,
    )
    suspend fun shotCandidates(): List<PhotoEntity>

    /** 今ショットに入っている写真（束ね直しで外すものを見つける） */
    @Query("SELECT * FROM photo WHERE shotKey IS NOT NULL")
    suspend fun inShots(): List<PhotoEntity>

    /** ショットの鍵と表紙かだけを書く（Exif の読み取りと同時に動いても、ほかの列を古い値で上書きしないため） */
    @Query("UPDATE photo SET shotKey = :shotKey, isShotPrimary = :isPrimary WHERE id = :id")
    suspend fun setShot(id: Long, shotKey: String?, isPrimary: Boolean)

    /** 写真を移した先のアルバムと名前だけを書く（移す準備のあとに変わった列を、古い値で上書きしないため） */
    @Query("UPDATE photo SET albumId = :albumId, fileName = :fileName WHERE id = :id")
    suspend fun setLocation(id: Long, albumId: Long, fileName: String)

    /** ショットの表紙の固定を書く（null で外す）。ほかの列には触れない */
    @Query("UPDATE photo SET coverPinnedAt = :at WHERE id = :id")
    suspend fun setCoverPin(id: Long, at: Long?)

    /** ショットの全員の、表紙の固定を外す */
    @Query("UPDATE photo SET coverPinnedAt = NULL WHERE shotKey = :shotKey")
    suspend fun clearCoverPins(shotKey: String)

    /** 取り込み先フォルダの既存ファイル（取込済の判定に使う） */
    @Query("SELECT * FROM photo WHERE albumId = :albumId AND missingSince IS NULL")
    suspend fun presentInAlbum(albumId: Long): List<PhotoEntity>

    @Query("SELECT p.* FROM photo p JOIN album a ON a.id = p.albumId WHERE p.albumId = :albumId AND $VISIBLE $NEWEST_FIRST")
    fun observeAlbum(albumId: Long): Flow<List<PhotoEntity>>

    @Query(
        """
        SELECT p.* FROM photo p JOIN album a ON a.id = p.albumId
        WHERE $VISIBLE AND $SHOT_PRIMARY AND p.id IN (SELECT photoId FROM tag_photo WHERE tagId = :tagId)
        $NEWEST_FIRST
        """,
    )
    fun observeTag(tagId: Long): Flow<List<PhotoEntity>>

    /** 表示しているアルバムのすべての写真（タグを付ける写真を選ぶ画面。SPEC 4.3） */
    @Query("SELECT p.* FROM photo p JOIN album a ON a.id = p.albumId WHERE $VISIBLE AND $SHOT_PRIMARY $NEWEST_FIRST")
    fun observeEverything(): Flow<List<PhotoEntity>>

    /** cameraKey が null のときは「不明なカメラ」 */
    @Query(
        """
        SELECT p.* FROM photo p JOIN album a ON a.id = p.albumId
        WHERE $VISIBLE AND $SHOT_PRIMARY AND p.mediaKind = 'Image' AND p.cameraKey IS :cameraKey
        $NEWEST_FIRST
        """,
    )
    fun observeCamera(cameraKey: String?): Flow<List<PhotoEntity>>

    /** 地図のタブ（SPEC 8.7）：位置のある静止画。組（RAW+JPG）は代表だけ */
    @Query(
        """
        SELECT p.* FROM photo p JOIN album a ON a.id = p.albumId
        WHERE $VISIBLE AND p.mediaKind = 'Image' AND p.latitude IS NOT NULL AND p.longitude IS NOT NULL
        $NEWEST_FIRST
        """,
    )
    fun observeMapped(): Flow<List<PhotoEntity>>

    /** 地図のしるしの写真（SPEC 8.7）：範囲（南西と北東の角。境目を含む）の中の、位置のある静止画 */
    @Query(
        """
        SELECT p.* FROM photo p JOIN album a ON a.id = p.albumId
        WHERE $VISIBLE AND p.mediaKind = 'Image'
            AND p.latitude BETWEEN :south AND :north AND p.longitude BETWEEN :west AND :east
        $NEWEST_FIRST
        """,
    )
    fun observePlace(south: Double, west: Double, north: Double, east: Double): Flow<List<PhotoEntity>>

    /** ライブラリの行のサムネイル列（新しい順に n 枚） */
    @Query("SELECT p.* FROM photo p JOIN album a ON a.id = p.albumId WHERE p.albumId = :albumId AND $VISIBLE $NEWEST_FIRST LIMIT :limit")
    fun observeAlbumHead(albumId: Long, limit: Int): Flow<List<PhotoEntity>>

    @Query(
        """
        SELECT p.* FROM photo p JOIN album a ON a.id = p.albumId
        WHERE $VISIBLE AND $SHOT_PRIMARY AND p.id IN (SELECT photoId FROM tag_photo WHERE tagId = :tagId)
        $NEWEST_FIRST LIMIT :limit
        """,
    )
    fun observeTagHead(tagId: Long, limit: Int): Flow<List<PhotoEntity>>

    @Query(
        """
        SELECT p.* FROM photo p JOIN album a ON a.id = p.albumId
        WHERE $VISIBLE AND $SHOT_PRIMARY AND p.mediaKind = 'Image' AND p.cameraKey IS :cameraKey
        $NEWEST_FIRST LIMIT :limit
        """,
    )
    fun observeCameraHead(cameraKey: String?, limit: Int): Flow<List<PhotoEntity>>

    @Query(
        """
        SELECT p.cameraKey AS cameraKey, COUNT(*) AS count, MAX(p.takenAt) AS latestTakenAt
        FROM photo p JOIN album a ON a.id = p.albumId
        WHERE $VISIBLE AND $SHOT_PRIMARY AND p.mediaKind = 'Image'
        GROUP BY p.cameraKey
        """,
    )
    fun observeCameraSummaries(): Flow<List<CameraSummary>>

    /**
     * ウィジェットのシャッフル（SPEC 4.5）：選んだアルバム・タグ・機種のどれかに入る静止画から、でたらめに limit 枚。
     * 組（RAW+JPG）は代表の 1 枚だけ、同じショットのバージョンも 1 枚だけなので、同じ写真が 2 回入らない。
     * unknownCamera は「不明なカメラ」を選んだとき
     */
    @Query(
        """
        SELECT p.* FROM photo p JOIN album a ON a.id = p.albumId
        WHERE $VISIBLE AND $WIDGET_SELECTED AND $WIDGET_ONE_PER_SHOT
        ORDER BY RANDOM() LIMIT :limit
        """,
    )
    suspend fun randomForWidget(albumIds: List<Long>, tagIds: List<Long>, cameraKeys: List<String>, unknownCamera: Boolean, limit: Int): List<PhotoEntity>

    /** ウィジェットに用意した次の写真が、まだ出せるか（[randomForWidget] と同じ条件。ゴミ箱に移した、登録を解除した、など） */
    @Query(
        """
        SELECT EXISTS(SELECT 1 FROM photo p JOIN album a ON a.id = p.albumId
        WHERE p.id = :photoId AND $VISIBLE AND $WIDGET_SELECTED AND $WIDGET_ONE_PER_SHOT)
        """,
    )
    suspend fun isWidgetPhoto(photoId: Long, albumIds: List<Long>, tagIds: List<Long>, cameraKeys: List<String>, unknownCamera: Boolean): Boolean
}

@Dao
interface TagDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(tag: TagEntity): Long

    @Update
    suspend fun update(tag: TagEntity)

    @Query("DELETE FROM tag WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM tag WHERE id = :id")
    suspend fun get(id: Long): TagEntity?

    @Query("SELECT * FROM tag WHERE id = :id")
    fun observe(id: Long): Flow<TagEntity?>

    /** 写真に付いているタグ（ビューア） */
    @Query("SELECT t.* FROM tag t JOIN tag_photo tp ON tp.tagId = t.id WHERE tp.photoId = :photoId ORDER BY t.position, t.createdAt")
    fun observeOfPhoto(photoId: Long): Flow<List<TagEntity>>

    /** 選んだ写真のすべてに付いているタグ（写真一覧の複数選択） */
    @Query("SELECT tagId FROM tag_photo WHERE photoId IN (:photoIds) GROUP BY tagId HAVING COUNT(DISTINCT photoId) = :count")
    fun observeOnAll(photoIds: List<Long>, count: Int): Flow<List<Long>>

    /** 撮影日時が from〜to の写真に付いているタグ（タグのシートで、近い日のタグだけを出す） */
    @Query(
        """
        SELECT DISTINCT tp.tagId FROM tag_photo tp JOIN photo p ON p.id = tp.photoId
        WHERE p.missingSince IS NULL AND p.takenAt BETWEEN :from AND :to
        """,
    )
    fun observeNearIds(from: Long, to: Long): Flow<List<Long>>

    /** 最近使った（写真に付けた・作った）タグを、新しい順に limit 個（タグのシートで、近い日のタグがないときに出す） */
    @Query(
        """
        SELECT t.id FROM tag t LEFT JOIN tag_photo tp ON tp.tagId = t.id
        GROUP BY t.id ORDER BY MAX(COALESCE(MAX(tp.taggedAt), 0), t.createdAt) DESC LIMIT :limit
        """,
    )
    fun observeRecentIds(limit: Int): Flow<List<Long>>

    @Query("SELECT * FROM tag WHERE name = :name")
    suspend fun byName(name: String): TagEntity?

    @Query("SELECT * FROM tag ORDER BY position, createdAt")
    fun observeAll(): Flow<List<TagEntity>>

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM tag")
    suspend fun nextPosition(): Int

    @Query(
        """
        SELECT t.id, t.name, t.position, t.createdAt,
               COUNT(p.id) AS count, MAX(p.takenAt) AS latestTakenAt
        FROM tag t
        LEFT JOIN tag_photo tp ON tp.tagId = t.id
        LEFT JOIN photo p ON p.id = tp.photoId AND p.missingSince IS NULL AND p.isPairPrimary = 1 AND p.isShotPrimary = 1
            AND p.albumId IN (SELECT id FROM album WHERE isRegistered = 1)
        GROUP BY t.id
        ORDER BY t.position, t.createdAt
        """,
    )
    fun observeSummaries(): Flow<List<TagSummary>>

    /** タグの写真が含まれるアルバム（ライブラリのタグの行の 2 行目） */
    @Query(
        """
        SELECT a.* FROM album a
        WHERE a.isRegistered = 1 AND a.id IN (
            SELECT p.albumId FROM photo p JOIN tag_photo tp ON tp.photoId = p.id
            WHERE tp.tagId = :tagId AND p.missingSince IS NULL
        )
        ORDER BY a.position, a.id
        """,
    )
    fun observeAlbumsOfTag(tagId: Long): Flow<List<AlbumEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun link(links: List<TagPhotoEntity>)

    @Query("DELETE FROM tag_photo WHERE tagId = :tagId AND photoId IN (:photoIds)")
    suspend fun unlink(tagId: Long, photoIds: List<Long>)

    @Query("SELECT tagId FROM tag_photo WHERE photoId = :photoId")
    suspend fun tagIdsOf(photoId: Long): List<Long>

    @Query("SELECT * FROM tag_photo WHERE photoId IN (:photoIds)")
    suspend fun linksOf(photoIds: List<Long>): List<TagPhotoEntity>

    /**
     * 組の中でタグをそろえる：組のほかのファイルに付いているタグを、この写真にも付ける。
     * 組に後から入ったファイル（編集の書き出しなど）が、写真のタグを引き継ぐ。
     * 消えた行（missingSince あり）は組の鍵を持ったままなので、写す元から除く（同じ名前の別の写真にタグが広がらないように）
     */
    @Query(
        """
        INSERT OR IGNORE INTO tag_photo (tagId, photoId, taggedAt)
        SELECT DISTINCT tp.tagId, :photoId, :at FROM tag_photo tp JOIN photo p ON p.id = tp.photoId
        WHERE p.pairKey = :pairKey AND p.id != :photoId AND p.missingSince IS NULL
        """,
    )
    suspend fun shareInPair(photoId: Long, pairKey: String, at: Long)

    /**
     * ショットの中でタグをそろえる：ショットの写真とその組の相方（消えていないもの）のどれかに付いているタグを、その全員に付ける（SPEC 3.4）。
     * 写真が後から束ねられたとき、その写真はショットのタグを引き継ぎ、その写真のタグもショットのほかの写真に広がる。
     * ショットの鍵は組の代表だけが持つので、相方は組の鍵でたどる。消えた行は、写す元にも写す先にも入れない
     */
    @Query(
        """
        WITH members AS (
            SELECT id FROM photo
            WHERE missingSince IS NULL
              AND (shotKey = :shotKey OR pairKey IN (SELECT pairKey FROM photo WHERE shotKey = :shotKey AND pairKey IS NOT NULL))
        )
        INSERT OR IGNORE INTO tag_photo (tagId, photoId, taggedAt)
        SELECT DISTINCT tp.tagId, m.id, :at FROM members m, tag_photo tp
        WHERE tp.photoId IN (SELECT id FROM members)
        """,
    )
    suspend fun shareInShot(shotKey: String, at: Long)
}

@Dao
interface EditRecipeDao {
    @Upsert
    suspend fun put(recipe: EditRecipeEntity)

    @Query("SELECT * FROM edit_recipe WHERE editMediaStoreId = :editMediaStoreId")
    suspend fun get(editMediaStoreId: Long): EditRecipeEntity?

    /** 書き出しか元の写真のどちらかが ids に入る設定（索引の更新で id が変わったときに直す） */
    @Query("SELECT * FROM edit_recipe WHERE editMediaStoreId IN (:ids) OR sourceMediaStoreId IN (:ids)")
    suspend fun touching(ids: List<Long>): List<EditRecipeEntity>

    @Query("DELETE FROM edit_recipe WHERE editMediaStoreId IN (:editMediaStoreIds)")
    suspend fun deleteAll(editMediaStoreIds: List<Long>)

    @Upsert
    suspend fun putAll(recipes: List<EditRecipeEntity>)
}

@Dao
interface CameraDestinationDao {
    @Query("SELECT * FROM camera_destination WHERE cameraKey = :cameraKey")
    suspend fun get(cameraKey: String): CameraDestinationEntity?

    @Upsert
    suspend fun upsert(entity: CameraDestinationEntity)

    @Query("SELECT * FROM camera_destination ORDER BY cameraKey")
    fun observeAll(): Flow<List<CameraDestinationEntity>>
}

@Dao
interface CameraNameDao {
    @Query("SELECT * FROM camera_name")
    fun observeAll(): Flow<List<CameraNameEntity>>

    @Upsert
    suspend fun upsert(entity: CameraNameEntity)

    @Query("DELETE FROM camera_name WHERE cameraKey = :cameraKey")
    suspend fun delete(cameraKey: String)
}

/** 取り込みの仕事と、その写真 */
data class ImportProgress(val job: ImportJobEntity, val items: List<ImportItemEntity>)

@Dao
interface ImportDao {
    @Insert
    suspend fun insertHistory(entries: List<ImportHistoryEntity>)

    /** 名前とサイズが同じ記録（取込済の判定） */
    @Query("SELECT * FROM import_history WHERE fileName IN (:fileNames)")
    suspend fun historyFor(fileNames: List<String>): List<ImportHistoryEntity>

    /** 取り込みの記録がすでに指している、取り込み先のファイル（MediaStore の id） */
    @Query("SELECT destMediaStoreId FROM import_history WHERE destMediaStoreId IN (:ids)")
    suspend fun recordedDestIds(ids: List<Long>): List<Long>

    /** ids のうち、since 以降に取り込んだ記録のあるファイル（MediaStore の id）。中止で消す、その回の分を選ぶ */
    @Query("SELECT destMediaStoreId FROM import_history WHERE destMediaStoreId IN (:ids) AND importedAt >= :since")
    suspend fun destIdsImportedSince(ids: List<Long>, since: Long): List<Long>

    /** 取り込みを取り消したファイルの記録を消す（もう一度取り込めるように） */
    @Query("DELETE FROM import_history WHERE destMediaStoreId IN (:ids)")
    suspend fun deleteHistoryByDest(ids: List<Long>): Int

    /** カードごとの、取り込んだ機種（新しく取り込んだ順）。設定の「SD カードの通知」でカードの名前にする */
    @Query(
        """
        SELECT volumeId, cameraKey, MAX(createdAt) AS lastAt FROM (
            SELECT volumeId, cameraKey, createdAt, status FROM import_job
            UNION ALL
            SELECT j.volumeId, i.cameraKey, j.createdAt, j.status FROM import_item i JOIN import_job j ON j.id = i.jobId
        )
        WHERE cameraKey IS NOT NULL AND status != 'Cancelled'
        GROUP BY volumeId, cameraKey ORDER BY lastAt DESC
        """,
    )
    fun observeVolumeCameras(): Flow<List<VolumeCamera>>

    /**
     * カードごとの、取り込んだ写真のうち撮影日時の新しい 3 枚（カードの中では新しい順）。設定の「SD カードの通知」でカードを見分けるために出す。
     * ライブラリに出している写真だけ（消した写真、組の RAW、登録を外したアルバムの写真は入れない）
     */
    @Query(
        """
        SELECT r.volumeId AS volumeId, p.* FROM (
            SELECT h.volumeId AS volumeId, p.id AS photoId,
                ROW_NUMBER() OVER (PARTITION BY h.volumeId ORDER BY p.takenAt DESC, p.fileName DESC, p.id DESC) AS place
            FROM (SELECT DISTINCT volumeId, destMediaStoreId FROM import_history) h
            JOIN photo p ON p.mediaStoreId = h.destMediaStoreId JOIN album a ON a.id = p.albumId
            WHERE $VISIBLE
        ) r JOIN photo p ON p.id = r.photoId
        WHERE r.place <= 3 ORDER BY r.volumeId, r.place
        """,
    )
    fun observeVolumePhotos(): Flow<List<VolumePhoto>>

    @Insert
    suspend fun insertJob(job: ImportJobEntity): Long

    @Update
    suspend fun updateJob(job: ImportJobEntity)

    @Query("SELECT * FROM import_job WHERE id = :id")
    suspend fun job(id: Long): ImportJobEntity?

    @Query("SELECT * FROM import_job WHERE id = :id")
    fun observeJob(id: Long): Flow<ImportJobEntity?>

    /**
     * 実行を始める印を付ける。中止した仕事なら付けずに 0 を返す（ワーカーが動いていないあいだの中止 cancelIdle と、ワーカーの起動が重なったときなど）。
     * 中止した仕事は、再試行（requeue で待ちに戻す）でしか動かさない。Android に止められた仕事は実行中のまま残るので（A-3）、入れ直されたら続ける。
     * A-3 の前は、止められた仕事も中止（workId あり）と書いていた。その仕事が入れ直されても動かさない（ほかの取り込みと二重にコピーしないため）
     */
    @Query("UPDATE import_job SET status = 'Running', workId = :workId WHERE id = :id AND status != 'Cancelled'")
    suspend fun markRunning(id: Long, workId: String?): Int

    /**
     * ワーカーが動いていない仕事（まだ始まっていない、落ちて再実行を待っている）を中止にする。変えた行の数を返す。
     * ワーカーが動いているかは ImportRunner が見分ける（動いていれば、ワーカーが中止を受けて Cancelled と書く）
     */
    @Query("UPDATE import_job SET status = 'Cancelled', workId = NULL WHERE id = :id AND status IN ('Queued', 'Running')")
    suspend fun cancelIdle(id: Long): Int

    /**
     * 失敗分の再試行で、仕事を待ちに戻す。createdAt を今の時刻にして、再試行の回を始める
     * （中止で消すのは、この時刻から取り込んだ分だけ。ImportProcess.undo。SPEC 4.2、2026-11-27）
     */
    @Query("UPDATE import_job SET status = 'Queued', createdAt = :at WHERE id = :id")
    suspend fun requeue(id: Long, at: Long)

    /** Queued・Running のまま残った仕事（作ってから before より前のもの） */
    @Query("SELECT * FROM import_job WHERE status IN ('Queued', 'Running') AND createdAt < :before")
    suspend fun unfinishedJobs(before: Long): List<ImportJobEntity>

    /** 残った仕事を終わりにする（その間に終わりの状態を書いた仕事には触れない） */
    @Query("UPDATE import_job SET status = :status WHERE id = :id AND status IN ('Queued', 'Running')")
    suspend fun closeUnfinished(id: Long, status: ImportJobStatus): Int

    @Insert
    suspend fun insertItems(items: List<ImportItemEntity>)

    @Update
    suspend fun updateItem(item: ImportItemEntity)

    @Query("SELECT * FROM import_item WHERE jobId = :jobId ORDER BY id")
    suspend fun items(jobId: Long): List<ImportItemEntity>

    @Query("UPDATE import_item SET status = 'Pending', error = NULL WHERE jobId = :jobId AND status = 'Failed'")
    suspend fun resetFailed(jobId: Long): Int

    @Query("SELECT * FROM import_item WHERE jobId = :jobId ORDER BY id")
    fun observeItems(jobId: Long): Flow<List<ImportItemEntity>>

    /**
     * 仕事と、その写真（進み具合の画面）。2 つは別々に届くので、仕事が終わったら写真を読み直す
     * （終わりの状態は全部の写真を書いたあとに書く。前の写真のまま出すと、完了の枚数が一瞬少なく出る）
     */
    fun observeProgress(jobId: Long): Flow<ImportProgress?> = combine(observeJob(jobId), observeItems(jobId)) { job, items ->
        val running = job?.status == ImportJobStatus.Queued || job?.status == ImportJobStatus.Running
        job?.let { ImportProgress(it, if (running) items else items(jobId)) }
    }

    @Transaction
    suspend fun createJob(job: ImportJobEntity, items: List<ImportItemEntity>): Long {
        val id = insertJob(job)
        insertItems(items.map { it.copy(jobId = id) })
        return id
    }
}

/** カード（ボリューム）で取り込んだ機種と、最後に取り込んだ時刻 */
data class VolumeCamera(val volumeId: String, val cameraKey: String, val lastAt: Long)

/** カード（ボリューム）から取り込んだ写真 */
data class VolumePhoto(val volumeId: String, @Embedded val photo: PhotoEntity)
