package io.github.lighttable.data.repo

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.lighttable.data.media.MediaIndexer
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** RAW+JPG の取り込み方（SPEC 4.2） */
enum class RawJpgMode { Both, JpgOnly, RawOnly }

/** カメラのタブの並び順 */
enum class CameraSort { Newest, Count }

/** 設定の値。端末ごとの好みなので SharedPreferences に置く（DataStore は足さない） */
data class Settings(
    /**
     * 写真一覧の列数の、標準からの段の差（SPEC 4.3・4.10）。列数は窓の大きさで決まる標準にこれを足す（GridColumns）。
     * スマホは標準 3 列なので、-1〜+3 が 2〜6 列
     */
    val gridStep: Int = 0,
    /** 比率そのまま（true）／正方形（false） */
    val fitThumbnails: Boolean = true,
    /** インポートの RAW+JPG の既定 */
    val rawJpgMode: RawJpgMode = RawJpgMode.Both,
    /** カメラのタブの並び順（アルバムとタグは手動＝登録順） */
    val cameraSort: CameraSort = CameraSort.Newest,
    /** 取り込みのときに通知の許可を一度求めたか（断られても、二度は求めない。SPEC 4.2）。端末ごとの印で、バックアップには含めない */
    val notificationsAsked: Boolean = false,
    /** 写真の位置を読む許可を一度求めたか（編集の保存か地図のタブを開いたとき。断られても、二度は求めない。SPEC 4.3.3・8.7）。端末ごとの印 */
    val mediaLocationAsked: Boolean = false,
    /**
     * 写真の許可を一度断られたか（許可を求めたあとに、Android が理由の説明を勧めたことがある）。2 回断られると Android はもうダイアログを出さないので、
     * 次の起動でも「許可する」から端末の設定へ案内する（MediaPermission.deniedForGood。J-6）。すべて許可されたら消す。端末ごとの印
     */
    val mediaReadDenied: Boolean = false,
)

class SettingsRepository(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** その端末でしか意味のない印（許可を求めたか）。バックアップと引き継ぎには含めない（res/xml/data_extraction_rules.xml） */
    private val device: SharedPreferences = context.getSharedPreferences("device", Context.MODE_PRIVATE)

    init {
        // 前の版は、通知の印を settings に置いていた。端末ごとの置き場へ移す
        if (prefs.contains(KEY_NOTIFICATIONS_ASKED)) {
            device.edit().putBoolean(KEY_NOTIFICATIONS_ASKED, prefs.getBoolean(KEY_NOTIFICATIONS_ASKED, false)).apply()
            prefs.edit().remove(KEY_NOTIFICATIONS_ASKED).apply()
        }
        // 前の版は、列数そのもの（2〜6。標準 3）を覚えていた。大画面では標準の列数が変わるので、標準からの段の差に直す（SPEC 4.10）
        if (prefs.contains(KEY_COLUMNS_OLD)) {
            if (!prefs.contains(KEY_GRID_STEP)) prefs.edit().putInt(KEY_GRID_STEP, stepFromColumns(prefs.getInt(KEY_COLUMNS_OLD, OLD_DEFAULT_COLUMNS))).apply()
            prefs.edit().remove(KEY_COLUMNS_OLD).apply()
        }
    }

    val current: Settings get() = read()

    /** 前に Exif を読んだとき、写真の位置を読めたか。端末ごとの印（許可は端末ごとなので、バックアップには含めない） */
    val locationReadMark: MediaIndexer.LocationReadMark = object : MediaIndexer.LocationReadMark {
        override var readable: Boolean
            get() = device.getBoolean(KEY_MEDIA_LOCATION_READ, false)
            set(value) = device.edit { putBoolean(KEY_MEDIA_LOCATION_READ, value) }
    }

    fun observe(): Flow<Settings> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(read()) }
        trySend(read())
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun update(transform: (Settings) -> Settings) {
        val s = transform(read())
        prefs.edit()
            .putInt(KEY_GRID_STEP, s.gridStep.coerceIn(-MAX_STEP, MAX_STEP))
            .putBoolean(KEY_FIT, s.fitThumbnails)
            .putString(KEY_RAW_JPG, s.rawJpgMode.name)
            .putString(KEY_CAMERA_SORT, s.cameraSort.name)
            .apply()
        device.edit()
            .putBoolean(KEY_NOTIFICATIONS_ASKED, s.notificationsAsked)
            .putBoolean(KEY_MEDIA_LOCATION_ASKED, s.mediaLocationAsked)
            .putBoolean(KEY_MEDIA_READ_DENIED, s.mediaReadDenied)
            .apply()
    }

    private fun read() = Settings(
        gridStep = prefs.getInt(KEY_GRID_STEP, 0).coerceIn(-MAX_STEP, MAX_STEP),
        fitThumbnails = prefs.getBoolean(KEY_FIT, true),
        rawJpgMode = prefs.getString(KEY_RAW_JPG, null)?.let { runCatching { RawJpgMode.valueOf(it) }.getOrNull() } ?: RawJpgMode.Both,
        cameraSort = prefs.getString(KEY_CAMERA_SORT, null)?.let { runCatching { CameraSort.valueOf(it) }.getOrNull() } ?: CameraSort.Newest,
        notificationsAsked = device.getBoolean(KEY_NOTIFICATIONS_ASKED, false),
        mediaLocationAsked = device.getBoolean(KEY_MEDIA_LOCATION_ASKED, false),
        mediaReadDenied = device.getBoolean(KEY_MEDIA_READ_DENIED, false),
    )

    companion object {
        /** 覚える段の差の上限（どの窓でも列数の範囲は GridColumns.range で決まる。ここは不正な値をはじくだけ） */
        const val MAX_STEP = 16

        /** 前の版の列数を、標準（3 列）からの段の差に直す。前の版は 2〜6 列だった */
        fun stepFromColumns(columns: Int): Int = columns.coerceIn(2, 6) - OLD_DEFAULT_COLUMNS

        private const val OLD_DEFAULT_COLUMNS = 3
        private const val KEY_COLUMNS_OLD = "grid_columns"
        private const val KEY_GRID_STEP = "grid_step"
        private const val KEY_FIT = "fit_thumbnails"
        private const val KEY_RAW_JPG = "raw_jpg_mode"
        private const val KEY_CAMERA_SORT = "camera_sort"
        private const val KEY_NOTIFICATIONS_ASKED = "notifications_asked"
        private const val KEY_MEDIA_LOCATION_ASKED = "media_location_asked"
        private const val KEY_MEDIA_LOCATION_READ = "media_location_read"
        private const val KEY_MEDIA_READ_DENIED = "media_read_denied"
    }
}
