package io.github.lighttable.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.lighttable.exif.FileKind

// テーブル（SPEC 3.3、docs/archive/PLAN.md）。写真ファイルの正本はファイル。ここは索引と読み取った値の控え

/** 並び順 */
enum class SortMode { Newest, Count, Manual }

/** MediaStore のメディアの種類 */
enum class MediaKind { Image, Video }

/**
 * アルバム = 端末上の既存フォルダを「表示する」と登録したもの。
 * 登録を解除しても行は消さず isRegistered = false にする（再登録でタグが戻る）。ファイルには触れない。
 */
@Entity(tableName = "album", indices = [Index(value = ["relativePath"], unique = true)])
data class AlbumEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** MediaStore の BUCKET_ID */
    val bucketId: Long,
    /** MediaStore の RELATIVE_PATH（例：DCIM/M262/。末尾に / が付く） */
    val relativePath: String,
    /** アプリ内だけの表示名。null ならフォルダ名 */
    val displayName: String? = null,
    val coverPhotoId: Long? = null,
    val sortMode: SortMode = SortMode.Newest,
    /** 手動の並び順 */
    val position: Int = 0,
    val isRegistered: Boolean = true,
    val createdAt: Long,
    /** 最後に索引を作ったときの MediaStore の世代（差分更新に使う）。0 なら全件を読む */
    val indexedGeneration: Long = 0,
) {
    /** フォルダ名（RELATIVE_PATH の最後の部分） */
    val folderName: String get() = relativePath.trimEnd('/').substringAfterLast('/')
    val title: String get() = displayName ?: folderName
}

/**
 * 写真・動画 1 ファイル。RAW+JPG は 2 行になり、pairKey が同じで、表示の代表は isPairPrimary の 1 行。
 * Exif の項目は、ないものは null（機種によって欠ける）。
 */
@Entity(
    tableName = "photo",
    foreignKeys = [ForeignKey(entity = AlbumEntity::class, parentColumns = ["id"], childColumns = ["albumId"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index(value = ["mediaStoreId"], unique = true),
        Index("albumId"),
        Index("takenAt"),
        Index("cameraKey"),
        Index("pairKey"),
        Index("shotKey"),
        Index(value = ["fileName", "sizeBytes"]),
    ],
)
data class PhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mediaStoreId: Long,
    val albumId: Long,
    val mediaKind: MediaKind,
    val fileKind: FileKind,
    val fileName: String,
    val mimeType: String?,
    val sizeBytes: Long,
    /** MediaStore の DATE_MODIFIED（秒） */
    val dateModified: Long,
    /** MediaStore の GENERATION_MODIFIED */
    val generation: Long,
    /**
     * 撮影日時（UTC のミリ秒）。null は撮影日時の分からない写真で、一覧の最後にまとめ、ギャラリーの時刻も出さない（SPEC 4.3・4.4）。
     * 静止画は Exif から読んだ値（読むまでは MediaStore の DATE_TAKEN）。Exif に撮影日時がなければ null で、更新日時などで埋めない
     * （埋めると、撮った写真のあいだに割り込む。G-16。2026-12-07 に利用者が決めた）。動画は MediaStore の DATE_TAKEN で、なければ null（更新日時で埋めない。G-17。2026-12-08 に利用者が決めた）
     */
    val takenAt: Long?,
    /** 撮影時のタイムゾーン（分）。Exif にないことが多い（例：Leica M Typ 262） */
    val takenOffsetMinutes: Int? = null,
    /**
     * カメラの時計の日時（Exif の撮影日時そのもの。時差なし）を UTC とみなしたミリ秒（version 10 で追加）。Exif から読めなければ null。
     * 端末の時刻帯によらないので、別のフォルダの写真の束ね（ShotLinking。E-3）と、撮った所の日時の表示（G-4）に使う
     */
    val takenClock: Long? = null,
    val width: Int = 0,
    val height: Int = 0,
    /** 回転（0/90/180/270） */
    val orientation: Int = 0,
    val durationMs: Long? = null,
    val make: String? = null,
    val model: String? = null,
    /** カメラのタブでまとめる鍵。Exif がなければ null（「不明なカメラ」） */
    val cameraKey: String? = null,
    val lens: String? = null,
    val fNumber: Double? = null,
    /** シャッター速度（秒） */
    val exposureTime: Double? = null,
    val iso: Int? = null,
    /** 焦点距離（mm） */
    val focalLength: Double? = null,
    /** 撮った場所（度）。索引で Exif の GPS の欄から読む（ExifReader。ない・伏せられていれば null）。地図のタブに並べる（SPEC 8.7） */
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** RAW+JPG の組の鍵（アルバム id ＋ 拡張子を除いた名前）。組でなければ null */
    val pairKey: String? = null,
    /** 一覧に出す代表か。組でない写真は常に true */
    @ColumnInfo(defaultValue = "1") val isPairPrimary: Boolean = true,
    /** Exif の ImageUniqueID（version 5 で追加）。現像の書き出しにも元と同じ値が残るので、別フォルダの写真を束ねるのに使う（SPEC 3.4） */
    val imageUniqueId: String? = null,
    /** 別フォルダの写真と束ねたショットの鍵（version 5 で追加。ShotLinker が決める）。束ねていなければ null */
    val shotKey: String? = null,
    /** ショットの表紙か。カメラ・タグの一覧には表紙だけを出す。束ねていない写真は常に true */
    @ColumnInfo(defaultValue = "1") val isShotPrimary: Boolean = true,
    /** 現像の元のファイル名（XMP の crs:RawFileName。version 6 で追加）。現像の書き出しにだけある。同じアルバムの再書き出しを束ねるのに使う（SPEC 3.4） */
    val sourceName: String? = null,
    /** ファイルが作られた日時（UTC のミリ秒。Exif の DateTime。version 6 で追加）。ショットの表紙の順に使う（SPEC 3.4） */
    val madeAt: Long? = null,
    /**
     * ショットの表紙に固定した時刻（version 7 で追加。null は固定なし）。ビューアの版の長押しで決める（SPEC 3.4）。
     * 組の代表（ショットの候補）に持ち、1 つのショットに 1 つだけ。索引の更新や束ね直しでは消さない
     */
    val coverPinnedAt: Long? = null,
    /** Exif を読んだときの ExifReader.VERSION。0 ならまだ読んでいない */
    val exifVersion: Int = 0,
    /** MediaStore から消えた日時。移動・リネームの付け替えを待つ間だけ値がある */
    val missingSince: Long? = null,
) {
    /** 表示上の縦横比（回転を反映）。分からなければ 3:2 */
    val aspect: Float
        get() {
            if (width <= 0 || height <= 0) return 3f / 2f
            val rotated = orientation == 90 || orientation == 270
            return if (rotated) height.toFloat() / width else width.toFloat() / height
        }
}

/** タグ（アプリ内だけの分類）。削除しても写真ファイルは消えない */
@Entity(tableName = "tag", indices = [Index(value = ["name"], unique = true)])
data class TagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val createdAt: Long,
    val coverPhotoId: Long? = null,
    val position: Int = 0,
)

@Entity(
    tableName = "tag_photo",
    primaryKeys = ["tagId", "photoId"],
    foreignKeys = [
        ForeignKey(entity = TagEntity::class, parentColumns = ["id"], childColumns = ["tagId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = PhotoEntity::class, parentColumns = ["id"], childColumns = ["photoId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("photoId")],
)
data class TagPhotoEntity(
    val tagId: Long,
    val photoId: Long,
    val taggedAt: Long,
)

/** 機種ごとの前回の取り込み先（例：LEICA M (Typ 262) → DCIM/M262） */
@Entity(
    tableName = "camera_destination",
    foreignKeys = [ForeignKey(entity = AlbumEntity::class, parentColumns = ["id"], childColumns = ["albumId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("albumId")],
)
data class CameraDestinationEntity(
    @PrimaryKey val cameraKey: String,
    val albumId: Long,
    val updatedAt: Long,
)

/**
 * 機種に利用者が付けた表示名（例：NIKON Z f → Z f）。ライブラリのカメラのタブの見出し、カメラの写真の画面の題名、ギャラリーの冒頭の機種に使い、
 * Exif の値（cameraKey）とほかの画面の表示は変えない（version 12 で追加。2026-12-10 に利用者が決め、12-11 に広げた）
 */
@Entity(tableName = "camera_name")
data class CameraNameEntity(
    @PrimaryKey val cameraKey: String,
    val name: String,
)

/** 取り込んだファイルの記録（取込済の判定に使う） */
@Entity(
    tableName = "import_history",
    indices = [Index(value = ["fileName", "sizeBytes"]), Index("volumeId")],
)
data class ImportHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** SD のボリューム UUID */
    val volumeId: String,
    /** SD 上の場所。選んだフォルダ（ツリーのルート）からの場所で、SdFile.path と同じ形（例：100LEICA/L1004120.DNG） */
    val sourcePath: String,
    /** SD 上のファイル名 */
    val fileName: String,
    val sizeBytes: Long,
    val takenAt: Long?,
    val importedAt: Long,
    val destAlbumId: Long,
    /** 取り込み先で実際に付いた名前（「両方残す」で番号を付けたときに違う） */
    val destFileName: String,
    val destMediaStoreId: Long?,
)

enum class ImportJobStatus { Queued, Running, Done, Failed, Cancelled }

enum class ImportItemStatus { Pending, Done, Failed, Skipped }

/** 1 回のインポート（WorkManager の 1 仕事）。失敗分の再試行に使う */
@Entity(tableName = "import_job")
data class ImportJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** この回（最初の取り込み、または失敗分の再試行）を始めた時刻。再試行で今の時刻に書き直す（ImportDao.requeue。2026-11-27） */
    val createdAt: Long,
    val volumeId: String,
    /** 取り込み先。機種ごとに分けて入れるときは、いちばん多く入れるアルバム（写真ごとの取り込み先は ImportItemEntity.destAlbumId） */
    val destAlbumId: Long,
    /** 取り込んだ写真に付けるタグの id（カンマ区切り） */
    val tagIds: String = "",
    /** 取り込んだ写真の機種。終わったら、この機種の取り込み先として覚える（version 2 で追加）。全部の機種を並べて取り込んだときは null */
    val cameraKey: String? = null,
    val status: ImportJobStatus = ImportJobStatus.Queued,
    val workId: String? = null,
    /**
     * v1 では取り込めず SD に残したファイルの数と形式（「CR3・MOV」）。完了の画面に出す（SPEC 4.2）。
     * 仕事に持たせて、ライブラリや通知から入り直した進捗の画面でも出す（J-2。version 9 で追加）
     */
    @ColumnInfo(defaultValue = "0") val leftCount: Int = 0,
    @ColumnInfo(defaultValue = "''") val leftLabel: String = "",
)

@Entity(
    tableName = "import_item",
    foreignKeys = [ForeignKey(entity = ImportJobEntity::class, parentColumns = ["id"], childColumns = ["jobId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("jobId")],
)
data class ImportItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val jobId: Long,
    /** SAF の document URI */
    val sourceUri: String,
    val sourcePath: String,
    val fileName: String,
    /** 取り込み先での名前 */
    val destFileName: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val takenAt: Long?,
    val status: ImportItemStatus = ImportItemStatus.Pending,
    val error: String? = null,
    val destMediaStoreId: Long? = null,
    /** 書く位置（SPEC 8。version 4 で追加）。位置ログで照合できた写真だけ。組の両方に同じ位置が入る */
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** 位置を書けたか */
    @ColumnInfo(defaultValue = "0") val geoWritten: Boolean = false,
    /** 入れるアルバム（機種ごとに分けて入れるとき。version 13 で追加）。null なら仕事の destAlbumId */
    val destAlbumId: Long? = null,
    /** 写真の機種（全部の機種を並べて取り込んだとき。version 13 で追加）。destAlbumId もあれば、終わったらこの機種の取り込み先として覚える */
    val cameraKey: String? = null,
)

/**
 * 編集の設定（SPEC 4.3.3。version 3 で追加）。編集の書き出し 1 つにつき 1 行。
 * もう一度編集するときは、元の写真をこの設定で開き、保存すると同じ書き出しを置き換える。
 * 写真の行（photo）は索引の更新で付け替わることがあるので、MediaStore の id で結ぶ。
 * 切り抜きの座標は、元の写真を正立させたときの高さを 1 とした単位（ui/edit/EditGeometry）。
 */
@Entity(tableName = "edit_recipe")
data class EditRecipeEntity(
    @PrimaryKey val editMediaStoreId: Long,
    val sourceMediaStoreId: Long,
    /** 90° 回転の回数（時計回り） */
    val quarterTurns: Int,
    /** 角度（度。時計回りが正） */
    val angle: Float,
    val cropLeft: Float,
    val cropTop: Float,
    val cropRight: Float,
    val cropBottom: Float,
    /** 比率のチップ（EditRatio の名前）。自由なら null */
    val ratio: String?,
    val savedAt: Long,
)
