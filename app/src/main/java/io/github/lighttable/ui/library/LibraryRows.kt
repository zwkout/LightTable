package io.github.lighttable.ui.library

import io.github.lighttable.AppContainer
import io.github.lighttable.data.repo.CameraSort
import io.github.lighttable.ui.components.STRIP_SIZE
import io.github.lighttable.ui.components.thumbSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

// ライブラリの 3 タブの行（名前・枚数・メタ情報・サムネイル列）。ライブラリと、ウィジェットの設定（写真を選ぶ）で同じものを出す

/** アルバムの行（登録の順） */
@OptIn(ExperimentalCoroutinesApi::class)
fun AppContainer.albumRows(): Flow<List<AlbumRow>> = albums.observeSummaries().flatMapLatest { list ->
    if (list.isEmpty()) {
        flowOf(emptyList())
    } else {
        combine(list.map { s -> albums.observeHead(s.id, STRIP_SIZE).map { AlbumRow(s, it.map { p -> p.thumbSource() }) } }) { it.toList() }
    }
}

/** タグの行。2 行目は、そのタグの写真が入っているアルバムの名前 */
@OptIn(ExperimentalCoroutinesApi::class)
fun AppContainer.tagRows(): Flow<List<TagRow>> = tags.observeSummaries().flatMapLatest { list ->
    if (list.isEmpty()) {
        flowOf(emptyList())
    } else {
        combine(
            list.map { s ->
                combine(tags.observeAlbumsOf(s.id), tags.observeHead(s.id, STRIP_SIZE)) { inAlbums, head ->
                    TagRow(s, inAlbums.map { it.title }, head.map { it.thumbSource() })
                }
            },
        ) { it.toList() }
    }
}

/** カメラの行。並びは設定（新しい順／枚数の順）、不明なカメラは最後 */
@OptIn(ExperimentalCoroutinesApi::class)
fun AppContainer.cameraRows(): Flow<List<CameraRow>> = combine(cameras.observeSummaries(), settings.observe().map { it.cameraSort }) { list, sort ->
    val known = list.filter { it.cameraKey != null }
    val sorted = when (sort) {
        CameraSort.Newest -> known.sortedByDescending { it.latestTakenAt ?: 0 }
        CameraSort.Count -> known.sortedByDescending { it.count }
    }
    sorted + list.filter { it.cameraKey == null }
}.flatMapLatest { list ->
    if (list.isEmpty()) {
        flowOf(emptyList())
    } else {
        combine(
            list.map { s ->
                cameras.observeHead(s.cameraKey, STRIP_SIZE).map { head ->
                    CameraRow(s, head.map { it.thumbSource() })
                }
            },
        ) { it.toList() }
    }
}
