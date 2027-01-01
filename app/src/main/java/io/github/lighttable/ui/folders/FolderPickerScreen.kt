package io.github.lighttable.ui.folders

import io.github.lighttable.ui.theme.LtTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.lighttable.AppContainer
import io.github.lighttable.R
import io.github.lighttable.data.media.DeviceFolder
import io.github.lighttable.exif.FileKind
import io.github.lighttable.exif.RawPairing
import io.github.lighttable.ui.appContainer
import io.github.lighttable.ui.components.CheckableThumbStripRow
import io.github.lighttable.ui.components.CollapsingHeaderColumn
import io.github.lighttable.ui.components.LtSubHeader
import io.github.lighttable.ui.components.PickDoneBar
import io.github.lighttable.ui.components.STRIP_SIZE
import io.github.lighttable.ui.components.ThumbSource
import io.github.lighttable.ui.components.thumbSource
import io.github.lighttable.ui.format.folderLocation
import io.github.lighttable.ui.format.folderTitle
import io.github.lighttable.ui.format.formatCount
import io.github.lighttable.ui.format.photoCount
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.rememberLazyListState
import io.github.lighttable.ui.components.canScroll

data class FolderItem(val folder: DeviceFolder, val thumbs: List<ThumbSource>)

data class FolderPickerState(
    /** null は読み込み中 */
    val folders: List<FolderItem>? = null,
    /** 選んだフォルダ。行に出ない登録（取り込み先のシートで作った、まだ空のアルバム）も入れたままにする（決定で登録を外さないように） */
    val selected: Set<String> = emptySet(),
) {
    /** 選んだ数。行に出ているフォルダのうち選んだものだけを数える（チェックの数と合わせる。J-8） */
    val shownSelected: Int get() = folders.orEmpty().count { it.folder.relativePath in selected }
}

class FolderPickerViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(FolderPickerState())
    val state: StateFlow<FolderPickerState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val folders = c.albums.deviceFolders()
            val registered = c.albums.registeredPaths()
            _state.value = FolderPickerState(folders.map { FolderItem(it, emptyList()) }, registered)
            // サムネイルはあとから順に読む（一覧を先に出す）
            folders.forEach { f ->
                // RAW+JPG は代表（JPG）だけを出す
                val head = c.albums.folderHead(f.relativePath, STRIP_SIZE * 2)
                val pairs = RawPairing.pair(head.map { RawPairing.Item(it.id, it.fileName, FileKind.of(it.fileName, it.mimeType)) })
                val thumbs = head.filter { pairs.getValue(it.id).isPrimary }.take(STRIP_SIZE).map { it.thumbSource() }
                _state.update { s -> s.copy(folders = s.folders?.map { if (it.folder == f) it.copy(thumbs = thumbs) else it }) }
            }
        }
    }

    fun toggle(path: String) = _state.update { s ->
        s.copy(selected = if (path in s.selected) s.selected - path else s.selected + path)
    }

    suspend fun apply() {
        val s = _state.value
        c.albums.applySelection(s.folders.orEmpty().map { it.folder }, s.selected)
    }
}

/**
 * 「フォルダを表示」：端末内の写真フォルダから、LightTable に表示するものを選ぶ（デザインはないのでトークンと部品で作る）。
 * フォルダは作らない・動かさない。外しても、ファイルは消えない。説明の文は置かない（CLAUDE.md の方針）。
 */
@Composable
fun FolderPickerScreen(onBack: () -> Unit, onDone: () -> Unit) {
    val container = appContainer()
    val vm = viewModel { FolderPickerViewModel(container) }
    val state by vm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val folders = state.folders

    // 行が少なく一覧がスクロールできないときは、ヘッダーを畳まない（I-17）
    val list = rememberLazyListState()
    CollapsingHeaderColumn(Modifier.fillMaxSize().statusBarsPadding(), canScroll = { list.canScroll() }, header = { LtSubHeader(stringResource(R.string.folders_title), onBack = onBack) }) {
        // 大画面では中身を幅 640 までにして中央に置く（SPEC 4.10）
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(horizontal = LtTheme.window.readingInset)) {
            items(folders.orEmpty(), key = { it.folder.relativePath }) { item ->
                val path = item.folder.relativePath
                val checked = path in state.selected
                CheckableThumbStripRow(
                    title = folderTitle(item.folder.folderName),
                    count = photoCount(item.folder.count),
                    meta = folderLocation(path),
                    thumbs = item.thumbs,
                    checked = checked,
                    onToggle = { vm.toggle(path) },
                    metaIcon = R.drawable.ic_folder_meta,
                    stateText = stringResource(if (checked) R.string.cd_folder_selected else R.string.cd_folder_not_selected),
                )
            }
        }
        PickDoneBar(
            pluralStringResource(R.plurals.folders_selected, state.shownSelected, formatCount(state.shownSelected)),
            stringResource(R.string.folders_apply),
            onDone = { scope.launch { vm.apply(); onDone() } },
            enabled = folders != null,
        )
    }
}
