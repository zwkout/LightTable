package io.github.lighttable.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.lighttable.R

// 書体（DESIGN.md 2.2）。太さごとに別のファイルを持つ。
// 前は可変フォント 1 ファイルから太さを作っていたが、Xiaomi（HyperOS）は端末全体の書体の太さを可変フォントに
// 上書きし、アプリが指定した太さが効かない。Noto Sans JP は既定の太さが 100 なので、すべて極細で出ていた（2026-11-20）。
// 静的なファイルは、元の可変フォントから fontTools の instancer で 400・500・700（等幅は 400・500）を切り出した

/** 本文・UI */
val NotoSansJp = FontFamily(
    Font(R.font.noto_sans_jp, FontWeight.Normal),
    Font(R.font.noto_sans_jp_medium, FontWeight.Medium),
    Font(R.font.noto_sans_jp_bold, FontWeight.Bold),
)

/** 数値・Exif・ファイル名 */
val JetBrainsMono = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
)

/** 見出しだけ：ギャラリーとウィジェット、ライブラリの行の名前、日付の見出し、ビューアの日時（2026-12-27 に利用者が広げた）、インポートの全画面表示の日時（2026-12-31） */
val ShipporiMincho = FontFamily(
    Font(R.font.shippori_mincho_medium, FontWeight.Medium),
    Font(R.font.shippori_mincho_bold, FontWeight.Bold),
)

// 行の高さは、デザイン（HTML の line-height: normal）に近い値にそろえる
private val sansLine = 1.45.em
private val monoLine = 1.32.em
private val minchoLine = 1.1.em

private fun sans(size: Int, weight: FontWeight, spacing: Double = 0.0) = TextStyle(
    fontFamily = NotoSansJp, fontSize = size.sp, fontWeight = weight, lineHeight = sansLine, letterSpacing = spacing.em,
)

private fun mono(size: Int, spacing: Double = 0.0, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = JetBrainsMono, fontSize = size.sp, fontWeight = weight, lineHeight = monoLine, letterSpacing = spacing.em,
)

private fun mincho(size: Int, weight: FontWeight, spacing: Double = 0.0) = TextStyle(
    fontFamily = ShipporiMincho, fontSize = size.sp, fontWeight = weight, lineHeight = minchoLine, letterSpacing = spacing.em,
)

/** 文字のトークン。名前は役割で付ける（サイズでは付けない） */
@Immutable
data class LtTypography(
    /** ロゴ「LightTable」 20/700 */
    val logo: TextStyle = sans(20, FontWeight.Bold, -0.02),
    /** 画面タイトル 18/700 */
    val screenTitle: TextStyle = sans(18, FontWeight.Bold),
    /** リストの名前 16/500 */
    val listTitle: TextStyle = sans(16, FontWeight.Medium),
    /**
     * ライブラリの行の名前（アルバム・タグ・カメラ。同じ行の部品を使う「フォルダを表示」・ウィジェットの「写真を選ぶ」も） 明朝 18/700。
     * 写真の列の上に 1 行で置く見出しなので、行の高さは本文に近い 1.3
     */
    val rowTitle: TextStyle = mincho(18, FontWeight.Bold).copy(lineHeight = 1.3.em),
    /** 「16 枚を選択」 16/700 */
    val emphasis: TextStyle = sans(16, FontWeight.Bold),
    /** カードの見出し、ダイアログの題名 15/700 */
    val sectionTitle: TextStyle = sans(15, FontWeight.Bold),
    /** 日付の見出しの月日（写真一覧・インポート） 明朝 20/500 */
    val dayTitle: TextStyle = mincho(20, FontWeight.Medium),
    /** 日付の見出しの曜日 12/400 */
    val dayWeekday: TextStyle = sans(12, FontWeight.Normal),
    /** 選択中のタブ 15/700 */
    val tabSelected: TextStyle = sans(15, FontWeight.Bold),
    /** 未選択のタブ 15/500 */
    val tabUnselected: TextStyle = sans(15, FontWeight.Medium),
    /** 本文 15/400 */
    val body: TextStyle = sans(15, FontWeight.Normal),
    /** 取り込み先の値など 14/500 */
    val value: TextStyle = sans(14, FontWeight.Medium),
    /** 主ボタン（大） 15/700 */
    val buttonLarge: TextStyle = sans(15, FontWeight.Bold),
    /** 主ボタン（小） 14/700 */
    val buttonSmall: TextStyle = sans(14, FontWeight.Bold),
    /** チップ・セグメント・文字ボタン 13/500 */
    val label: TextStyle = sans(13, FontWeight.Medium),
    /** タグチップ 13/400 */
    val chip: TextStyle = sans(13, FontWeight.Normal),
    /** アクセント色の文字ボタン 13/700 */
    val textAction: TextStyle = sans(13, FontWeight.Bold),
    /**
     * 入力欄のエラー文と、浮いた欄の名前 12/400（M3 の bodySmall に写す。2026-12-05 に利用者が決めた。前は 11 の caption。I-19）。
     * 補足の文言には使わない
     */
    val fieldSupport: TextStyle = sans(12, FontWeight.Normal),
    /** サムネイル上のラベル（「取込済」） 10/500 */
    val badge: TextStyle = sans(10, FontWeight.Medium),
    /** メタ情報（枚数・パス・Exif） 等幅 12 */
    val meta: TextStyle = mono(12),
    /** ビューアとインポートの全画面表示の撮影情報（焦点距離・絞り・シャッター速度・ISO） 等幅 13/500 */
    val exposure: TextStyle = mono(13, weight = FontWeight.Medium),
    /** キャプション（ギャラリー、取り込み先のパス） 等幅 11 */
    val metaSmall: TextStyle = mono(11),
    /** 編集の角度の数値（「+2.5°」） 等幅 13 */
    val angleValue: TextStyle = mono(13),
    /** 取り込みの進捗の数（「12 / 36」） 等幅 28 */
    val progressCount: TextStyle = mono(28),
    /** 地名の取れない場所の写真一覧の見出し（緯度・経度。SPEC 8.7） 等幅 16 */
    val titleMono: TextStyle = mono(16),
    /**
     * 位置を付けるシートの手順の番号 等幅 15/500（I-30）。同梱の等幅は 400 と 500 だけなので、700 を求めて合成の太字にしない。
     * 行の高さは見出し（sectionTitle）と同じ
     */
    val stepNumber: TextStyle = sans(15, FontWeight.Medium).copy(fontFamily = JetBrainsMono),
    /** サムネイル上の等幅ラベル（動画の再生時間） 等幅 10 */
    val metaTiny: TextStyle = mono(10),
    /** ギャラリーの題名 明朝 52/700 */
    val galleryTitle: TextStyle = mincho(52, FontWeight.Bold, 0.04),
    /** ギャラリーの日付区切り 明朝 30/500 */
    val galleryDate: TextStyle = mincho(30, FontWeight.Medium),
    /** ギャラリーの写真の左上の撮影時刻 明朝 14/500 */
    val galleryTime: TextStyle = mincho(14, FontWeight.Medium),
    /** ビューアとインポートの全画面表示の撮影日 明朝 18/500 */
    val viewerDate: TextStyle = mincho(18, FontWeight.Medium),
    /** ビューアとインポートの全画面表示の撮影時刻 明朝 13/500 */
    val viewerTime: TextStyle = mincho(13, FontWeight.Medium),
)
