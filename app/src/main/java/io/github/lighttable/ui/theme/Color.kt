package io.github.lighttable.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** 色のトークン（design/DESIGN.md 2.1）。画面では直接 Color(...) を書かず、ここから取る */
@Immutable
data class LtColors(
    /** 画面の地 */
    val background: Color,
    /** SD 通知カード */
    val surface: Color,
    /** 未選択チップ、セグメントの地、写真の余白（比率そのまま表示） */
    val surfaceVariant: Color,
    /** 入力欄・タグチップの枠 */
    val outline: Color,
    /** リストの区切り、下部バーの上線 */
    val divider: Color,
    /** 本文、選択中チップの地 */
    val ink: Color,
    /** 補助テキスト、メタ情報 */
    val inkMuted: Color,
    /** 主ボタン、選択枠、チェック、テキストボタン */
    val accent: Color,
    /** アクセントの上に乗せる文字 */
    val onAccent: Color,
    /** 無効の主ボタン */
    val disabled: Color,
    /** 写真の上に乗せるラベル（動画の再生時間など） */
    val scrimLabel: Color,
    /** 取込済の印（緑の丸に白いチェック）。選択の印（accent）と見分ける、状態の色 */
    val importedMark: Color,
    /** インポートで選んだサムネイルを白く薄くする重ね */
    val selectedOverlay: Color,
    /** 未選択の丸の中を少し暗くする */
    val selectHint: Color,
    /** 読み込み中の四角（surfaceVariant）に描くロゴ（ビューアで、代わりに出す絵がないとき。MASTER 4.1） */
    val placeholderMark: Color,
    /** インポートの全画面表示の地（DESIGN.md 4.2） */
    val viewerBackground: Color,
    /** 黒地の読み込み中の四角（白地の surfaceVariant にあたる） */
    val viewerPlaceholder: Color,
    /** その四角に描くロゴ（白地の placeholderMark にあたる） */
    val viewerPlaceholderMark: Color,
    /** 全画面表示の上の文字・アイコン */
    val onViewer: Color,
    /** 全画面表示の補助の文字（位置表示、撮影情報、「取込済」） */
    val onViewerMuted: Color,
    /** 写真の上の小さな印の地（RAW+JPG の重なりの印）。ラベル（scrimLabel）より薄くして、目立たせない */
    val photoMark: Color,
    /** 全画面表示の、未選択の選択トグルの中 */
    val viewerToggleIdle: Color,
    /** 全画面表示の撮影情報の線（写真との境目、4 マスの区切り） */
    val viewerOutline: Color,
    /** 編集の「保存」の文字（DESIGN.md 2.1。赤のアクセントは主ボタン用なので使わない） */
    val confirm: Color,
    /** 下からのシートのつまみ（DESIGN.md 3） */
    val sheetHandle: Color,
    /** 編集で、切り抜き枠の外を覆う色（地 surface を 72%） */
    val cropShade: Color,
    /** 編集の切り抜き枠の線・四隅のつまみ・三分割の線（線ごとに薄さを変えて使う） */
    val cropFrame: Color,
    /** 戻るとき、縮んだ今の画面の後ろで前の画面にかける暗さ（いちばん濃いとき 30%。新しい X に合わせた） */
    val backScrim: Color,
)

/** アクセント色の候補（DESIGN.md 2.1）。テーマで差し替えられる */
enum class LtAccent(val color: Color) {
    Vermilion(Color(0xFFD93A1E)),
    Blue(Color(0xFF2F5BEA)),
    Ink(Color(0xFF161616)),
    Green(Color(0xFF1F7A5A)),
}

fun lightLtColors(accent: Color = LtAccent.Vermilion.color) = LtColors(
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFF5F5F3),
    surfaceVariant = Color(0xFFF2F2EF),
    outline = Color(0xFFE2E2DE),
    divider = Color(0xFFECECE8),
    ink = Color(0xFF161616),
    inkMuted = Color(0xFF5F5F5B),
    accent = accent,
    onAccent = Color(0xFFFFFFFF),
    disabled = Color(0xFFBDBDB8),
    scrimLabel = Color(0x8C000000),
    importedMark = Color(0xFF2BA84A),
    selectedOverlay = Color(0x59FFFFFF),
    selectHint = Color(0x26000000),
    placeholderMark = Color(0xFFD9D9D4),
    viewerBackground = Color(0xFF000000),
    viewerPlaceholder = Color(0xFF1C1C1A),
    viewerPlaceholderMark = Color(0xFF33332F),
    onViewer = Color(0xFFFFFFFF),
    onViewerMuted = Color(0xFFA8A8A3),
    photoMark = Color(0x59000000),
    viewerToggleIdle = Color(0x14FFFFFF),
    viewerOutline = Color(0x33FFFFFF),
    confirm = Color(0xFF2F5BEA),
    sheetHandle = Color(0xFFCFCBC3),
    cropShade = Color(0xB8F5F5F3),
    cropFrame = Color(0xFFFFFFFF),
    backScrim = Color(0x4D000000),
)
