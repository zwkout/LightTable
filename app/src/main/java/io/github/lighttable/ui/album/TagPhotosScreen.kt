package io.github.lighttable.ui.album

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.lighttable.AppContainer
import io.github.lighttable.R
import io.github.lighttable.data.db.AlbumSummary
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.data.repo.PhotoQuery
import io.github.lighttable.ui.appContainer
import io.github.lighttable.ui.components.CollapsingHeaderColumn
import io.github.lighttable.ui.components.DaySelectHeader
import io.github.lighttable.ui.components.DragSelectStart
import io.github.lighttable.ui.components.FastScroller
import io.github.lighttable.ui.components.FitThumb
import io.github.lighttable.ui.components.LtFilterChip
import io.github.lighttable.ui.components.LtSubHeader
import io.github.lighttable.ui.components.PickDoneBar
import io.github.lighttable.ui.components.RingScrollRoom
import io.github.lighttable.ui.components.canScroll
import io.github.lighttable.ui.components.dayKey
import io.github.lighttable.ui.components.dragSelect
import io.github.lighttable.ui.components.pairBadgeLabel
import io.github.lighttable.ui.components.pinnedDayRoom
import io.github.lighttable.ui.components.rememberDayHeadings
import io.github.lighttable.ui.components.thumbSource
import io.github.lighttable.ui.components.withPinnedDay
import io.github.lighttable.ui.format.folderTitle
import io.github.lighttable.ui.format.formatCount
import io.github.lighttable.ui.format.formatDuration
import io.github.lighttable.ui.format.rememberPhotoLabel
import io.github.lighttable.ui.theme.GridColumns
import io.github.lighttable.ui.theme.LtTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class TagPhotosViewModel(private val c: AppContainer, private val tagId: Long) : ViewModel() {
    /** 絞り込むアルバム。null はすべて */
    val album = MutableStateFlow<Long?>(null)
    val albums: StateFlow<List<AlbumSummary>> = c.albums.observeSummaries().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val photos: StateFlow<List<PhotoEntity>?> = album
        .flatMapLatest { id -> if (id == null) c.photos.observeEverything() else c.photos.observe(PhotoQuery.Album(id)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 選んだ写真。アルバムを切り替えても残す */
    val selected = MutableStateFlow<Set<Long>>(emptySet())

    /** タグを付けている途中か（「完了」を続けて押しても 1 回だけ） */
    val saving = MutableStateFlow(false)

    fun toggle(id: Long) = selected.update { if (id in it) it - id else it + id }

    fun toggleDay(ids: List<Long>) = selected.update { if (it.containsAll(ids)) it - ids.toSet() else it + ids }

    /** 選んだ写真にタグを付け、付け終えたら onDone */
    fun apply(onDone: () -> Unit) {
        val ids = selected.value
        if (ids.isEmpty() || !saving.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            c.tags.add(tagId, ids)
            // タグの一覧に写真が入ってから戻る（戻った画面に「0 枚」が一瞬見えないように）
            withTimeoutOrNull(SHOWN_TIMEOUT) { c.photos.observe(PhotoQuery.Tag(tagId)).first { it.isNotEmpty() } }
            onDone()
        }
    }
}

/**
 * タグを付ける写真を選ぶ（まだ写真のないタグの「写真を選ぶ」から。2026-12-29 に利用者が決めた。SPEC 4.3）。
 * 並びと選び方はインポートと同じ：日付ごとの正方形のグリッド、タップで選ぶ、横になぞると範囲、日付の行でその日をまとめて。
 * 上のチップでアルバムを絞り込む（アルバムが 2 つ以上あるとき。選んだ写真は切り替えても残る）。
 * 下のバーの「完了」でタグを付けて、タグの一覧に戻る
 */
@Composable
fun TagPhotosScreen(tagId: Long, onBack: () -> Unit, onDone: () -> Unit) {
    val container = appContainer()
    val vm = viewModel { TagPhotosViewModel(container, tagId) }
    val album by vm.album.collectAsStateWithLifecycle()
    val albums by vm.albums.collectAsStateWithLifecycle()
    val photos by vm.photos.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val saving by vm.saving.collectAsStateWithLifecycle()
    val sections = remember(photos) { photoSections(photos.orEmpty()) }
    val headings = rememberDayHeadings(remember(sections) { sections.map { it.date } })
    val order = remember(sections) { sections.flatMap { s -> s.photos.map { it.id } } }
    val photoLabel = rememberPhotoLabel()
    val grid = rememberLazyGridState()
    val chips = albums.size > 1
    // 早送りのつまみの横に出す日付（その位置の見出し）
    val starts = remember(sections, headings, chips) {
        var index = if (chips) 1 else 0
        sections.map { s -> (index to s.date?.let { headings.getValue(it).full }).also { index += 1 + s.photos.size } }
    }
    CollapsingHeaderColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        canScroll = { grid.canScroll() },
        header = { LtSubHeader(stringResource(R.string.tag_pick_photos), onBack = onBack) },
    ) {
        BoxWithConstraints(Modifier.weight(1f)) {
            LazyVerticalGrid(
                GridCells.Fixed(GridColumns.forImport(LtTheme.window, maxWidth, LtTheme.dimens.gridCellMax)),
                Modifier.fillMaxSize().dragSelect(
                    grid, DragSelectStart.Horizontal,
                    itemOf = { it as? Long }, order = order, selected = selected, onSelection = { vm.selected.value = it },
                ).pinnedDayRoom(),
                state = grid,
                contentPadding = PaddingValues().withPinnedDay(),
                horizontalArrangement = Arrangement.spacedBy(LtTheme.dimens.importGridGap),
                verticalArrangement = Arrangement.spacedBy(LtTheme.dimens.importGridGap),
            ) {
                if (chips) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "albums") {
                        RingScrollRoom {
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = CHIPS_VERTICAL).horizontalScroll(rememberScrollState()).padding(horizontal = CHIPS_SIDE),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                LtFilterChip(stringResource(R.string.tag_pick_all), album == null, { vm.album.value = null })
                                albums.forEach { a -> LtFilterChip(folderTitle(a.title), album == a.id, { vm.album.value = a.id }) }
                            }
                        }
                    }
                }
                sections.forEach { s ->
                    stickyHeader(key = dayKey(s.date)) {
                        // 撮影日の分からない写真（最後のまとまり）は見出しを出さず、行だけを改める（写真一覧と同じ）
                        val date = s.date ?: return@stickyHeader
                        val ids = remember(s) { s.photos.map { it.id } }
                        DaySelectHeader(headings.getValue(date), allSelected = selected.containsAll(ids), onToggle = { vm.toggleDay(ids) })
                    }
                    items(s.photos, key = { it.id }) { p ->
                        FitThumb(
                            source = p.thumbSource(),
                            fit = false,
                            onClick = { vm.toggle(p.id) },
                            label = photoLabel(p),
                            selected = p.id in selected,
                            stack = if (p.pairKey != null) pairBadgeLabel(p.fileName) else null,
                            videoDuration = p.durationMs?.takeIf { p.mediaKind == MediaKind.Video }?.let { formatDuration(it) },
                        )
                    }
                }
            }
            FastScroller(grid, { i -> starts.lastOrNull { it.first <= i }?.second })
        }
        PickDoneBar(
            pluralStringResource(R.plurals.album_selected, selected.size, formatCount(selected.size)),
            stringResource(R.string.widget_pick_done),
            onDone = { vm.apply(onDone) },
            enabled = selected.isNotEmpty() && !saving,
            shortCountText = pluralStringResource(R.plurals.selected_short, selected.size, formatCount(selected.size)),
        )
    }
}

/** タグの一覧に写真が入るのを待つ限り */
private const val SHOWN_TIMEOUT = 500L

/** アルバムのチップの行の上下の空きと、左右の空き（インポートの絞り込みの行と同じ） */
private val CHIPS_VERTICAL = 4.dp
private val CHIPS_SIDE = 12.dp
