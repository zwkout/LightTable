package io.github.lighttable.ui.components

import android.net.Uri
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.data.media.MediaRow
import io.github.lighttable.data.media.MediaStoreSource
import io.github.lighttable.exif.FileKind
import io.github.lighttable.image.CachedThumb
import io.github.lighttable.image.MediaThumbnail
import io.github.lighttable.importer.sd.SdFile

/**
 * 写真をサムネイルとして描くときの、Coil に渡すもの。
 * - 静止画（JPEG・HEIF・RAW）：キャッシュした 512px のサムネイル（RAW は埋め込みのプレビューから。CLAUDE.md 方針 6）
 * - 動画：MediaStore のサムネイル
 * version は更新日時、size は大きさ（バイト）。どちらかが変わったら作り直す（E-12）
 */
fun thumbModel(uri: Uri, kind: FileKind, version: Long, size: Long): Any = when (kind) {
    FileKind.VIDEO -> MediaThumbnail(uri, version)
    else -> CachedThumb(uri, kind, version, size)
}

/** サムネイルの記憶キャッシュのキー。ビューアは原寸を読むまで、このキーのサムネイルを代わりに出す */
fun thumbCacheKey(model: Any): String = "thumb:$model"

/** 索引の写真のサムネイル */
fun PhotoEntity.thumbSource(): ThumbSource =
    ThumbSource.Image(thumbModel(MediaStoreSource.contentUri(mediaKind, mediaStoreId), fileKind, dateModified, sizeBytes), aspect)

/** 取り込み元（SD）の写真のサムネイル。並べる所はどこも正方形に切り取るので、比率は 1 */
fun SdFile.thumbSource(): ThumbSource = ThumbSource.Image(thumbModel(uri, kind, lastModified, sizeBytes), 1f)

/** MediaStore の行（まだ登録していないフォルダ）のサムネイル */
fun MediaRow.thumbSource(): ThumbSource {
    val rotated = orientation == 90 || orientation == 270
    val aspect = if (width > 0 && height > 0) (if (rotated) height.toFloat() / width else width.toFloat() / height) else 3f / 2f
    val kind = if (mediaKind == MediaKind.Video) FileKind.VIDEO else FileKind.of(fileName, mimeType)
    return ThumbSource.Image(thumbModel(MediaStoreSource.contentUri(mediaKind, id), kind, dateModified, sizeBytes), aspect)
}
