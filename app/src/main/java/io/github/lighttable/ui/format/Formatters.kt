package io.github.lighttable.ui.format

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.lighttable.R
import io.github.lighttable.data.db.PhotoEntity
import java.text.NumberFormat
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// 数と容量の書式。端末のロケールに合わせる（「1,284」「816 MB」など）

@Composable
fun formatCount(n: Int): String {
    val locale = LocalConfiguration.current.locales[0]
    return NumberFormat.getIntegerInstance(locale).format(n)
}

/** 「1,284 枚」 */
@Composable
fun photoCount(n: Int): String = pluralStringResource(R.plurals.photo_count, n, formatCount(n))

/** アルバム・フォルダの名前。内部ストレージのいちばん上は、フォルダ名がなく空になるので「内部ストレージ」と出す */
@Composable
fun folderTitle(name: String): String = name.ifEmpty { stringResource(R.string.folders_root) }

/** フォルダの場所（RELATIVE_PATH の末尾の / を除く）。内部ストレージのいちばん上は「/」 */
fun folderLocation(relativePath: String): String = relativePath.trimEnd('/').ifEmpty { "/" }

/** 「816 MB」。SI 単位（1 MB = 1000 KB）。カメラや PC の表示に合わせる */
@Composable
fun formatSize(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

/** 動画の長さ「0:42」「1:02:03」（写真の上の札。インポートと写真一覧） */
fun formatDuration(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** 緯度・経度（地名の取れない場所の見出し。SPEC 8.7）。「35.6812, 139.7671」。小数 4 桁（約 10 m）で、言語によらず同じ書き方 */
@Composable
fun formatCoordinates(lat: Double, lon: Double): String =
    stringResource(R.string.place_coordinates, String.format(java.util.Locale.ROOT, "%.4f", lat), String.format(java.util.Locale.ROOT, "%.4f", lon))

/**
 * 写真の読み上げの名前：「2026.10.26 23:30 L1000123.JPG」。撮影日時がなければファイル名だけ（MASTER 8）。
 * 撮影日時は撮った所の日時（shotLocalTime）。画面に出している撮影日時と同じにする（H-17）
 */
fun photoLabel(fileName: String, shot: LocalDateTime?, format: DateTimeFormatter): String =
    shot?.let { "${format.format(it)} $fileName" } ?: fileName

/** 一覧・ギャラリー・ビューア・フィルムストリップの写真の読み上げの名前を作る関数（書式は 1 回だけ作る） */
@Composable
fun rememberPhotoLabel(zone: ZoneId = ZoneId.systemDefault()): (PhotoEntity) -> String {
    val locale = LocalConfiguration.current.locales[0]
    val pattern = stringResource(R.string.date_pattern_viewer)
    return remember(pattern, locale, zone) {
        val format = DateTimeFormatter.ofPattern(pattern, locale)
        val label: (PhotoEntity) -> String = { p -> photoLabel(p.fileName, p.shotLocalTime(zone), format) }
        label
    }
}
