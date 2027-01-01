package io.github.lighttable.ui.theme

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 角丸のトークン（DESIGN.md 2.3） */
@Immutable
data class LtShapes(
    /** SD 通知カード 16 */
    val card: Shape = RoundedCornerShape(16.dp),
    /** 面でまとめた設定の行。まとまりの外側の角は card と同じ 16、行と行の間の角は 4（MASTER 3.5） */
    val tileFirst: Shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 4.dp, bottomEnd = 4.dp),
    val tileMiddle: Shape = RoundedCornerShape(4.dp),
    val tileLast: Shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 16.dp, bottomEnd = 16.dp),
    /** カード内のアイコン台 12 */
    val iconTile: Shape = RoundedCornerShape(12.dp),
    /** 取り込み先の欄 14 */
    val field: Shape = RoundedCornerShape(14.dp),
    /** ボタン・チップ・セグメント（ピル型） */
    val pill: Shape = RoundedCornerShape(percent = 50),
    /** ライブラリのサムネイル列 3 */
    val thumb: Shape = RoundedCornerShape(3.dp),
    /** 取り込み中のベタ焼きの 1 マス 2 */
    val frame: Shape = RoundedCornerShape(2.dp),
    /** SD 通知カードの、重ねた新しい写真 5 */
    val pile: Shape = RoundedCornerShape(5.dp),
    /** サムネイル上のラベル 4 */
    val badge: Shape = RoundedCornerShape(4.dp),
    /**
     * 下からのシートの上の角 24（DESIGN.md 3）。M3 のシートとダイアログの角（extraLarge）に写す。
     * シートは上の 2 つの角だけに使われ、ダイアログも 24 になる
     */
    val sheet: CornerBasedShape = RoundedCornerShape(24.dp),
)

/** 寸法のトークン（DESIGN.md 2.3、3 章） */
@Immutable
data class LtDimens(
    /** タップ領域の最小 */
    val touchTarget: Dp = 44.dp,
    /** リストの左右の余白 */
    val listGutter: Dp = 20.dp,
    /** カード・バーの左右の余白 */
    val cardGutter: Dp = 16.dp,
    /** アイコンの標準サイズ */
    val icon: Dp = 22.dp,
    /** 主ボタン（大）の高さ */
    val buttonLarge: Dp = 52.dp,
    /** 主ボタン（小）の高さ */
    val buttonSmall: Dp = 44.dp,
    /** フィルターチップの見た目の高さ */
    val filterChip: Dp = 34.dp,
    /** タグチップの見た目の高さ */
    val tagChip: Dp = 32.dp,
    /** 文字ボタンを押したときに出る影（ピル）の高さ。押せる範囲は touchTarget のまま（MASTER 4.1） */
    val pressPill: Dp = 32.dp,
    /** フォーカスの枠の太さ（MASTER 4.1） */
    val focusRing: Dp = 2.dp,
    /** メニュー（LtDropdownMenu）の幅の下限。短い日本語の文言でも横長に見えるように（MASTER 3.5） */
    val menuMinWidth: Dp = 160.dp,
    /** ビューアの読み込み中の四角に描くロゴの大きさ（MASTER 4.1） */
    val loadingMark: Dp = 48.dp,
    /** セグメントの高さ */
    val segment: Dp = 44.dp,
    /** ライブラリのサムネイル列の高さ。どの行も同じ（stripFit） */
    val thumbStripHeight: Dp = 116.dp,
    /** ライブラリのサムネイル列の間隔 */
    val thumbStripGap: Dp = 3.dp,
    /** 取り込み中のベタ焼きの間隔 */
    val contactSheetGap: Dp = 3.dp,
    /** インポートのグリッドの間隔 */
    val importGridGap: Dp = 2.dp,
    /** 写真一覧（比率そのまま）の間隔 */
    val gridGapFit: Dp = 3.dp,
    /** 写真一覧（正方形）の間隔 */
    val gridGapSquare: Dp = 2.dp,
    /** ギャラリーの左右の余白 */
    val galleryGutter: Dp = 28.dp,
    /** ギャラリーの写真と写真の間 */
    val galleryGap: Dp = 64.dp,
    /** ギャラリーの 2 枚並びの後 */
    val galleryGapAfterPair: Dp = 80.dp,
    /** ギャラリーの 2 枚並びの間 */
    val galleryPairGap: Dp = 14.dp,
    /** ギャラリーの冒頭の上の余白 */
    val galleryTop: Dp = 48.dp,
    /** ギャラリーの冒頭・日付の区切りの下の余白 */
    val galleryHeadBottom: Dp = 56.dp,
    /** ギャラリーの写真とキャプションの間 */
    val galleryCaptionGap: Dp = 10.dp,
    /** 地図のしるしの写真（正方形）の一辺（SPEC 8.7） */
    val mapMarker: Dp = 48.dp,
    /** 地図のしるしの白の縁 */
    val mapMarkerBorder: Dp = 2.dp,
    /**
     * 地図のしるしの中心どうしの、いちばん近い間隔（しるし 48 ＋ 空き 8）。
     * まとまりの中心から上下左右この距離に入る写真を 1 つのしるしにまとめるので、しるしどうしは重ならない
     */
    val mapMarkerSpacing: Dp = 56.dp,
    /** 地図を開いたとき、写真がぜんぶ入る範囲のまわりに空ける余白（しるしが端で切れないように） */
    val mapFitPadding: Dp = 48.dp,
    /**
     * 大画面として扱う窓の短い辺（SPEC 4.10）。並べ方（LtWindow）と画面の向き（ScreenRotation）は、どちらも
     * LtWindow.isLarge で、窓の外枠の短い辺をこの値と比べる（I-26・I-32）
     */
    val largeWindowMin: Dp = 600.dp,
    /** 左右の余白を広く（gutterExpanded）する窓の幅 */
    val expandedWindowMin: Dp = 840.dp,
    /** 大画面の左右の余白（窓の幅 600〜839） */
    val gutterMedium: Dp = 24.dp,
    /** 大画面の左右の余白（窓の幅 840 以上） */
    val gutterExpanded: Dp = 32.dp,
    /** 大画面の文章とリストの幅の上限（中央の列） */
    val readingMaxWidth: Dp = 640.dp,
    /** 大画面の下の操作バーで、ボタンを寄せる幅（バーの線と地は全幅） */
    val actionBarMaxWidth: Dp = 560.dp,
    /** 大画面のライブラリの列の幅の下限（行の部品をこの幅以上の列に並べる） */
    val libraryColumnMin: Dp = 360.dp,
    /** 大画面の写真一覧で、1 枚の大きさの上限。これを超えない最少の列数を標準にする（1 枚が約 140。GridColumns） */
    val gridCellMax: Dp = 160.dp,
    /** 横向きのビューアの右の列の幅（スマホ。カメラの穴とナビゲーションバーの分は別。SPEC 4.9） */
    val viewerPanel: Dp = 280.dp,
    /** 大画面の横長の窓で、ビューアの右の列の幅（SPEC 4.10） */
    val viewerPanelLarge: Dp = 320.dp,
    /** 大画面の横長の窓で、編集の右の列（角度・比率・回転・リセット・保存）の幅（SPEC 4.10） */
    val editPanelLarge: Dp = 320.dp,
    /** 大画面の横長の窓で、インポートの右の列（取り込み先・タグ・枚数・インポート）の幅（SPEC 4.10） */
    val importPanelLarge: Dp = 360.dp,
    /** 大画面の横長の窓で、ウィジェットの設定の右に並べる「写真を選ぶ」の幅（SPEC 4.10） */
    val widgetPickerLarge: Dp = 560.dp,
    /** ビューアのフィルムストリップを 1 列で流すときの、1 枚の一辺（縦長の窓） */
    val filmstripThumb: Dp = 64.dp,
    /** フィルムストリップの写真の間 */
    val filmstripGap: Dp = 3.dp,
    /** フィルムストリップの今の写真の枠（ink の線）の太さ */
    val filmstripFrame: Dp = 2.dp,
    /** 縦長の窓でフィルムストリップを出す、窓の高さの下限（折りたたみの内側など、高さが足りない窓には出さない） */
    val filmstripMinHeight: Dp = 900.dp,
    /** ビューアの写真を長押しでほかのアプリへドラッグするときの、持ち上げた絵の長い辺 */
    val dragShadow: Dp = 160.dp,
    /** ビューアの動画の中央の再生の丸の直径と、中のアイコン（H-10） */
    val viewerPlay: Dp = 64.dp,
    val viewerPlayIcon: Dp = 28.dp,
    /** ビューアで RAW を読むのに時間がかかるときの、写真の中央の細い進捗バーの幅（SPEC 4.8。H-10） */
    val loadingBarWidth: Dp = 48.dp,
    /** 区切り線・縁取りの太さ */
    val hairline: Dp = 1.dp,
    /** リストの行（設定の行・シートの行・位置のシートの手順の行）の高さの下限（I-10） */
    val listRow: Dp = 56.dp,
    /** 面でまとめた設定の行の高さの下限 */
    val tileRow: Dp = 60.dp,
    /** 面でまとめた設定の行のうち、左に写真（44）を置く行の高さの下限。写真の上下は、面の内側の左右と同じ 16 */
    val tilePhotoRow: Dp = 76.dp,
    /** 面でまとめた設定の、行と行の間 */
    val tileGap: Dp = 2.dp,
    /** カード（SD 通知カード・お知らせのカード）の内側の余白（MASTER 3.6。I-24） */
    val cardPadding: Dp = 14.dp,
    /** 下の操作バーのアイコン（DESIGN.md 3。ビューア・選択中の操作バー、編集の回転。I-24） */
    val actionIcon: Dp = 24.dp,
    /** 細い進捗バーの太さ（ライブラリの索引、ビューアの RAW の読み込み、欄のチップ。I-27） */
    val progressBar: Dp = 2.dp,
    /** 文字に添える小さいアイコン（案内の i など） */
    val iconSmall: Dp = 18.dp,
    /** ウィジェットの設定の見本の高さと、2×2 のタイルの大きさ（DESIGN.md 4.5・4.6） */
    val widgetPreviewHeight: Dp = 236.dp,
    val widgetPreviewTile: Dp = 182.dp,
    /** 見本の台の右上の鉛筆の丸の直径、中心を台の角から内へ寄せる量、中のアイコン（SPEC 4.5） */
    val widgetEditBadge: Dp = 32.dp,
    val widgetEditBadgeInset: Dp = 4.dp,
    val widgetEditBadgeIcon: Dp = 16.dp,
)
