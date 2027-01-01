package io.github.lighttable.ui.navigation

import androidx.annotation.Keep
import kotlinx.serialization.Serializable

// 画面のルート（型付き）。docs/archive/PLAN.md「画面とナビゲーション」

/**
 * 写真一覧・ビューアの「何の写真か」。
 * Navigation はルートの enum を名前で探すので、配布用ビルドの縮小で名前が変わらないように残す（変わると写真一覧を開くと落ちる）
 */
@Keep
@Serializable
enum class SourceKind {
    Album, Tag, Camera,

    /** 地図のしるしにまとめた写真（SPEC 8.7）。id は範囲（PlaceBounds.encode の "s,w,n,e"） */
    Place,
}

/** ホーム：アルバム／タグ／カメラ／地図のタブ */
@Serializable
data object LibraryRoute

/** 初回起動：権限の説明 */
@Serializable
data object OnboardingRoute

/** 「フォルダを表示」：端末内のフォルダを登録する */
@Serializable
data object FolderPickerRoute

/** インポート */
@Serializable
data object ImportRoute

/** 取り込みの進捗・完了。SD に残ったファイルの数と形式は、仕事の記録から読む（J-2） */
@Serializable
data class ImportProgressRoute(val jobId: Long)

/** 写真一覧（グリッド／ギャラリー）。id はアルバム・タグの id、カメラの機種キー、または場所（PlaceRange.encode） */
@Serializable
data class PhotoListRoute(val kind: SourceKind, val id: String)

/** タグを付ける写真を選ぶ（まだ写真のないタグの「写真を選ぶ」から） */
@Serializable
data class TagPhotosRoute(val tagId: Long)

/** 1 枚表示のビューア。並びは写真一覧と同じ。photoId の写真から開く */
@Serializable
data class ViewerRoute(
    val kind: SourceKind,
    val id: String,
    val photoId: Long = 0,
    /** ギャラリーから開いたとき。ギャラリーと同じく静止画だけを並べる */
    val stillsOnly: Boolean = false,
)

/** 設定 */
@Serializable
data object SettingsRoute

/** 機種ごとの取り込み先（設定の 1 つ下） */
@Serializable
data object CameraDestinationsRoute

/** SD カード接続時の通知（設定の 1 つ下） */
@Serializable
data object SdCardsRoute

/** ライセンスの一覧 */
@Serializable
data object LicensesRoute

/** ライセンス文。file は assets/licenses の中のファイル名 */
@Serializable
data class LicenseTextRoute(val title: String, val file: String)

/** デバッグ用の部品カタログ（PNG と見比べる） */
@Serializable
data object CatalogRoute

/**
 * 編集（SPEC 4.3.3）。photoId はビューアで見ていた写真（組の代表）。
 * aspect と previewKey は、ビューアに出ていた絵の比率と記憶キャッシュのキー（編集の絵を読むまで、それを出して動きをつなぐ）
 */
@Serializable
data class EditRoute(val photoId: Long, val aspect: Float = 0f, val previewKey: String? = null)
