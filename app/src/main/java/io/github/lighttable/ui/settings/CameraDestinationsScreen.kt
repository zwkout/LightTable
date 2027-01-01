package io.github.lighttable.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.lighttable.AppContainer
import io.github.lighttable.R
import io.github.lighttable.data.db.AlbumSummary
import io.github.lighttable.ui.appContainer
import io.github.lighttable.ui.components.CollapsingHeaderColumn
import io.github.lighttable.ui.components.LtSubHeader
import io.github.lighttable.ui.components.SETTINGS_PHOTOS
import io.github.lighttable.ui.components.SettingsGroupTitle
import io.github.lighttable.ui.components.SettingsTile
import io.github.lighttable.ui.components.SettingsTilePhotoRow
import io.github.lighttable.ui.components.ThumbSource
import io.github.lighttable.ui.components.thumbSource
import io.github.lighttable.ui.importer.DestinationSheet
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.rememberLazyListState
import io.github.lighttable.ui.components.canScroll

/** 機種と、覚えている取り込み先。album が null は、取り込み先のフォルダの登録を外したとき。photos はそのアルバムの新しい写真（新しい順） */
data class CameraDestination(val cameraKey: String, val album: AlbumSummary?, val photos: List<ThumbSource> = emptyList())

class CameraDestinationsViewModel(private val c: AppContainer) : ViewModel() {
    val albums: StateFlow<List<AlbumSummary>> = c.albums.observeSummaries().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val destinations: StateFlow<List<CameraDestination>> =
        combine(c.destinations.observeAll(), c.albums.observeSummaries()) { saved, albums ->
            val byId = albums.associateBy { it.id }
            saved.map { CameraDestination(it.cameraKey, byId[it.albumId]) }
        }.flatMapLatest { list ->
            if (list.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(
                    list.map { d ->
                        val album = d.album ?: return@map flowOf(d)
                        c.albums.observeHead(album.id, SETTINGS_PHOTOS).map { head -> d.copy(photos = head.map { it.thumbSource() }) }
                    },
                ) { it.toList() }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setDestination(cameraKey: String, albumId: Long) {
        viewModelScope.launch { c.destinations.remember(cameraKey, albumId) }
    }

    suspend fun createFolder(cameraKey: String, name: String): Boolean {
        val id = c.albums.createFolder(name) ?: return false
        c.destinations.remember(cameraKey, id)
        return true
    }
}

/**
 * 機種ごとの取り込み先（設定の 1 つ下）。取り込んだことのある機種を小さい見出しにし、その下の面に、
 * 覚えている取り込み先のアルバム（新しい写真 3 枚・名前・パス）を載せる（2026-12-31 に利用者が決めた）。
 * 機種が増えても設定の画面が伸びないよう、設定には 1 行だけ置いて、一覧はここに出す（2026-11-17）。
 * 行を押すと、インポートと同じ取り込み先のシートで変える。
 */
@Composable
fun CameraDestinationsScreen(onBack: () -> Unit) {
    val container = appContainer()
    val vm = viewModel { CameraDestinationsViewModel(container) }
    val destinations by vm.destinations.collectAsStateWithLifecycle()
    val albums by vm.albums.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<CameraDestination?>(null) }
    val choose = stringResource(R.string.import_destination_choose)

    // 行が少なく一覧がスクロールできないときは、ヘッダーを畳まない（I-17）
    val list = rememberLazyListState()
    CollapsingHeaderColumn(Modifier.fillMaxSize().statusBarsPadding(), canScroll = { list.canScroll() }, header = { LtSubHeader(stringResource(R.string.settings_destinations), onBack = onBack) }) {
        // 大画面では中身を幅 640 までにして中央に置く（SPEC 4.10）
        LazyColumn(Modifier.weight(1f).navigationBarsPadding(), state = list, contentPadding = settingsListPadding(titled = true)) {
            itemsIndexed(destinations, key = { _, d -> "camera:" + d.cameraKey }) { i, d ->
                Column {
                    SettingsGroupTitle(d.cameraKey, first = i == 0)
                    SettingsTilePhotoRow(
                        d.album?.title ?: choose,
                        d.album?.relativePath?.trimEnd('/'),
                        d.photos,
                        R.drawable.ic_folder,
                        SettingsTile.Single,
                        onClick = { editing = d },
                    )
                }
            }
        }
    }

    editing?.let { d ->
        DestinationSheet(
            albums = albums,
            // 選ぶと、閉じる動きのあいだに印が新しい行へ移る（インポートと同じ）
            selected = (destinations.firstOrNull { it.cameraKey == d.cameraKey } ?: d).album?.id,
            onPick = { id -> vm.setDestination(d.cameraKey, id) },
            onCreate = { name -> vm.createFolder(d.cameraKey, name) },
            onDismiss = { editing = null },
        )
    }
}
