package io.github.lighttable.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.lighttable.exif.FileKind
import io.github.lighttable.exif.ShotLinking
import java.time.ZoneId

/**
 * アプリの DB。version を上げるときは Migration を書く（schemas/ にスキーマを残している）。
 * 位置情報の後付け（SPEC 8 章）では、位置ログを DB に持たない。取り込みの行（import_item）に書く位置だけを持つ（version 4）。
 */
@Database(
    entities = [
        AlbumEntity::class,
        PhotoEntity::class,
        TagEntity::class,
        TagPhotoEntity::class,
        CameraDestinationEntity::class,
        ImportHistoryEntity::class,
        ImportJobEntity::class,
        ImportItemEntity::class,
        EditRecipeEntity::class,
        CameraNameEntity::class,
    ],
    version = 13,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class LtDatabase : RoomDatabase() {
    abstract fun albums(): AlbumDao
    abstract fun photos(): PhotoDao
    abstract fun tags(): TagDao
    abstract fun cameraDestinations(): CameraDestinationDao
    abstract fun imports(): ImportDao
    abstract fun editRecipes(): EditRecipeDao
    abstract fun cameraNames(): CameraNameDao

    companion object {
        fun build(context: Context): LtDatabase =
            Room.databaseBuilder(context, LtDatabase::class.java, "lighttable.db")
                .addMigrations(*MIGRATIONS)
                .build()

        /** 1 → 2：import_job に cameraKey を足す */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE import_job ADD COLUMN cameraKey TEXT")
            }
        }

        /** 2 → 3：編集の設定（edit_recipe）を足す（SPEC 4.3.3） */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `edit_recipe` (`editMediaStoreId` INTEGER NOT NULL, `sourceMediaStoreId` INTEGER NOT NULL, " +
                        "`quarterTurns` INTEGER NOT NULL, `angle` REAL NOT NULL, `cropLeft` REAL NOT NULL, `cropTop` REAL NOT NULL, " +
                        "`cropRight` REAL NOT NULL, `cropBottom` REAL NOT NULL, `ratio` TEXT, `savedAt` INTEGER NOT NULL, PRIMARY KEY(`editMediaStoreId`))",
                )
            }
        }

        /** 3 → 4：取り込みの行（import_item）に、書く位置と書けたかを足す（SPEC 8） */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE import_item ADD COLUMN latitude REAL")
                db.execSQL("ALTER TABLE import_item ADD COLUMN longitude REAL")
                db.execSQL("ALTER TABLE import_item ADD COLUMN geoWritten INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** 4 → 5：写真に、ImageUniqueID と、別フォルダの写真と束ねたショット（鍵と表紙か）を足す（SPEC 3.4） */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photo ADD COLUMN imageUniqueId TEXT")
                db.execSQL("ALTER TABLE photo ADD COLUMN shotKey TEXT")
                db.execSQL("ALTER TABLE photo ADD COLUMN isShotPrimary INTEGER NOT NULL DEFAULT 1")
            }
        }

        /** 5 → 6：写真に、現像の元のファイル名と作られた日時を足す（SPEC 3.4。Exif の読み直しで埋まる） */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photo ADD COLUMN sourceName TEXT")
                db.execSQL("ALTER TABLE photo ADD COLUMN madeAt INTEGER")
            }
        }

        /** 6 → 7：写真に、ショットの表紙に固定した時刻を足す（SPEC 3.4。null は固定なし） */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photo ADD COLUMN coverPinnedAt INTEGER")
            }
        }

        /** 7 → 8：写真のショットの鍵に索引を足す（ショットの写真を探すたびに表を全部なめないように） */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_shotKey` ON `photo` (`shotKey`)")
            }
        }

        /** 8 → 9：取り込みの仕事に、SD に残したファイルの数と形式を足す（J-2。前の仕事は 0 件のまま） */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE import_job ADD COLUMN leftCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE import_job ADD COLUMN leftLabel TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * 9 → 10：写真に、カメラの時計の日時（時差なし）を足す（E-3。端末の時刻帯が変わっても束ねが変わらないように）。
         * 正しい値は Exif の読み直しで入る（ExifReaderVersion を 7 に上げたので、全部の静止画を 1 回読み直す。そのとき、
         * Exif に撮影日時がない写真の撮影日時を空にする。G-16）。読み直し終えるまでのあいだもショットがほどけないよう、
         * Exif を読んだ行（機種のある行）は、今までの束ねと同じ求め方（時差がなければ今の端末の時刻帯）で埋めておく
         */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photo ADD COLUMN takenClock INTEGER")
                val zone = ZoneId.systemDefault()
                val rows = ArrayList<Pair<Long, Long>>()
                db.query("SELECT id, takenAt, takenOffsetMinutes FROM photo WHERE mediaKind = 'Image' AND cameraKey IS NOT NULL AND takenAt IS NOT NULL").use { c ->
                    while (c.moveToNext()) {
                        val offset = if (c.isNull(2)) null else c.getInt(2)
                        rows += c.getLong(0) to ShotLinking.clockOf(c.getLong(1), offset, zone)
                    }
                }
                db.compileStatement("UPDATE photo SET takenClock = ? WHERE id = ?").use { st ->
                    for ((id, clock) in rows) {
                        st.bindLong(1, clock)
                        st.bindLong(2, id)
                        st.executeUpdateDelete()
                        st.clearBindings()
                    }
                }
            }
        }

        /**
         * 10 → 11：表は変えない。前の版で更新日時で埋めた動画の撮影日時を空に戻すため、全部の登録アルバムを 1 回索引し直す
         * （動画の撮影日時は MediaStore の値だけで決まるので、索引の差分で直る。G-17。2026-12-08 に利用者が決めた）
         */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("UPDATE album SET indexedGeneration = 0")
            }
        }

        /** 11 → 12：機種の表示名（camera_name）を足す（ライブラリのカメラのタブの見出し。2026-12-10） */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `camera_name` (`cameraKey` TEXT NOT NULL, `name` TEXT NOT NULL, PRIMARY KEY(`cameraKey`))")
            }
        }

        /** 12 → 13：取り込みの行（import_item）に、入れるアルバムと機種を足す（機種ごとに分けて入れる。SPEC 4.2） */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE import_item ADD COLUMN destAlbumId INTEGER")
                db.execSQL("ALTER TABLE import_item ADD COLUMN cameraKey TEXT")
            }
        }

        /** すべての移行（build と移行のテストで同じものを使う） */
        val MIGRATIONS: Array<Migration> get() = arrayOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11,
            MIGRATION_11_12, MIGRATION_12_13,
        )
    }
}

/** enum は名前の文字列で持つ（並べ替えても値が変わらない） */
class Converters {
    @TypeConverter fun fileKind(v: FileKind): String = v.name
    @TypeConverter fun fileKind(v: String): FileKind = FileKind.valueOf(v)
    @TypeConverter fun mediaKind(v: MediaKind): String = v.name
    @TypeConverter fun mediaKind(v: String): MediaKind = MediaKind.valueOf(v)
    @TypeConverter fun sortMode(v: SortMode): String = v.name
    @TypeConverter fun sortMode(v: String): SortMode = SortMode.valueOf(v)
    @TypeConverter fun jobStatus(v: ImportJobStatus): String = v.name
    @TypeConverter fun jobStatus(v: String): ImportJobStatus = ImportJobStatus.valueOf(v)
    @TypeConverter fun itemStatus(v: ImportItemStatus): String = v.name
    @TypeConverter fun itemStatus(v: String): ImportItemStatus = ImportItemStatus.valueOf(v)
}
