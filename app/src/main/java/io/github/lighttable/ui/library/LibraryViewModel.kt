package io.github.lighttable.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.lighttable.AppContainer
import io.github.lighttable.data.db.AlbumSummary
import io.github.lighttable.data.db.CameraDestinationEntity
import io.github.lighttable.data.db.CameraSummary
import io.github.lighttable.data.db.TagSummary
import io.github.lighttable.data.media.IndexState
import io.github.lighttable.data.repo.CameraSort
import io.github.lighttable.data.repo.RawJpgMode
import io.github.lighttable.data.repo.TagRepository
import io.github.lighttable.importer.ImportCatalog
import io.github.lighttable.importer.ImportDest
import io.github.lighttable.importer.ImportJudge.ShotStatus
import io.github.lighttable.importer.SourceState
import io.github.lighttable.ui.components.ThumbSource
import io.github.lighttable.ui.components.thumbSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** ライブラリのアルバムの行 */
data class AlbumRow(val summary: AlbumSummary, val thumbs: List<ThumbSource>)

/** タグの行。albums はそのタグの写真が含まれるアルバムの名前 */
data class TagRow(val summary: TagSummary, val albums: List<String>, val thumbs: List<ThumbSource>)

/** カメラの行 */
data class CameraRow(val summary: CameraSummary, val thumbs: List<ThumbSource>)

/**
 * SD の通知カードの中身。camera と newShots は、カードを読み終えるまで null。新規の枚数は、機種ごとの前回の取り込み先と比べて数える。
 * newest は新規の写真のうち、いちばん新しい 3 枚（カードの左に重ねて出す。1 枚もなければ空）。ファイルの一覧が取れたら、読み終える前に出す。
 * moreCameras はカードにある、ほかの機種の数（1 以上なら「〈機種〉 ほか」、英語は「〈機種〉 +1」）。failed は読み取りに失敗したとき（枚数の代わりに「読み直す」を出す）
 */
data class SdSummary(
    val label: String,
    val camera: String? = null,
    val newShots: Int? = null,
    val moreCameras: Int = 0,
    val failed: Boolean = false,
    val newest: List<ThumbSource> = emptyList(),
)

/** SD の通知カードを数え直すきっかけ（LibraryViewModel.sdInputs） */
private data class SdInputs(
    val mode: RawJpgMode,
    val destinations: List<CameraDestinationEntity>,
    val albums: List<Pair<Long, Int>>,
    val resumes: Int,
)

/** SD の状態か、数え直すきっかけ（inputs）が変わるたびに、通知カードの中身を作り直す。前の計算が終わる前に変われば、前のものは捨てる */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun <S, I> sdSummaries(state: Flow<S>, inputs: Flow<I>, summarize: suspend (S, I) -> SdSummary?): Flow<SdSummary?> =
    combine(state, inputs, ::Pair).mapLatest { (s, i) -> summarize(s, i) }

/**
 * SD の通知カードの枚数。cat は機種ごとの前回の取り込み先と比べた一覧。
 * その取り込み方で入れるファイルがそろっていれば取込済（インポートの画面と同じ）
 */
internal fun sdSummaryOf(label: String, cat: ImportCatalog, mode: RawJpgMode): SdSummary {
    val shots = cat.withMode(mode).shots.filter { it.status == ShotStatus.New }
    // shots は撮影日時の新しい順（ImportCatalogBuilder）
    val newest = shots.take(SD_NEWEST).map { it.primary.thumbSource() }
    return SdSummary(label, cat.cameraKey, shots.size, moreCameras = (cat.cameras.size - 1).coerceAtLeast(0), newest = newest)
}

/**
 * 通知カードを作り直す、SD の状態。撮影情報は少しずつ増えるので、読み終えるまでは撮影情報を外して 1 つの状態にまとめる
 * （読むたびに数え直さず、先に出した写真も途中で入れ替わらないように）
 */
internal fun sdCardStates(state: Flow<SourceState>): Flow<SourceState> =
    state.map { if (it is SourceState.Ready && !it.metaDone) it.copy(meta = emptyMap()) else it }.distinctUntilChanged()

/** SD の通知カードに重ねて出す写真の数 */
private const val SD_NEWEST = 3

class LibraryViewModel(private val c: AppContainer) : ViewModel() {

    private fun <T> Flow<T>.state(initial: T): StateFlow<T> = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    /** null は読み込み中。行の作り方は LibraryRows.kt（ウィジェットの設定と共用） */
    val albums: StateFlow<List<AlbumRow>?> = c.albumRows().state(null)

    val tags: StateFlow<List<TagRow>?> = c.tagRows().state(null)

    val cameras: StateFlow<List<CameraRow>?> = c.cameraRows().state(null)

    /** 利用者が付けた機種の表示名（機種 → 表示名）。カメラのタブの見出しに使う */
    val cameraNames: StateFlow<Map<String, String>> = c.cameras.observeNames().state(c.cameras.lastNames)

    val cameraSort: StateFlow<CameraSort> = c.settings.observe().map { it.cameraSort }.state(c.settings.current.cameraSort)

    /** 画面に戻った回数。戻るたびに SD の通知カードを数え直す（ほかのアプリで取り込んだ写真を消したときなど。J-3） */
    private val resumes = MutableStateFlow(0)

    /**
     * SD の通知カードを数え直すきっかけ。SD の状態のほか、取り込み方の設定、機種ごとの取り込み先、登録アルバムとその枚数
     * （登録・解除、取り込んだ写真をゴミ箱に移したとき）、画面に戻ったとき。インポートの画面の数と食い違わないように（J-3）
     */
    private val sdInputs: Flow<SdInputs> = combine(
        c.settings.observe().map { it.rawJpgMode }.distinctUntilChanged(),
        c.destinations.observeAll(),
        c.albums.observeSummaries().map { list -> list.map { it.id to it.count } }.distinctUntilChanged(),
        resumes,
        ::SdInputs,
    )

    val sdSummary: StateFlow<SdSummary?> = sdSummaries(sdCardStates(c.importSession.state), sdInputs) { s, inputs ->
        when (s) {
            SourceState.None -> null
            is SourceState.NeedsAccess -> SdSummary(s.card.label)
            is SourceState.Scanning -> SdSummary(s.source.label)
            is SourceState.Failed -> SdSummary(s.source.label, failed = true)
            // 撮影情報を読み終えるまでは、写真だけを先に出す（新しい順はファイルの更新日時、取込済は取り込みの記録で決める。2026-12-31 に利用者が決めた）
            is SourceState.Ready -> if (!s.metaDone) {
                SdSummary(s.source.label, newest = sdSummaryOf(s.source.label, c.importCatalog.build(s, null), inputs.mode).newest)
            } else {
                // 取り込み先と取り込み方は、インポートの画面を開いたときと同じ：機種ごとの前回の取り込み先と、設定の既定（K-18）
                val dest = ImportDest.PerCamera(c.destinations.importable(inputs.destinations))
                val one = s.cameraKeys.singleOrNull()
                sdSummaryOf(s.source.label, c.importCatalog.build(s, if (one != null) ImportDest.One(dest.albumFor(one)) else dest), inputs.mode)
            }
        }
    }.state(null)

    val indexState: StateFlow<IndexState> = c.indexScheduler.state

    fun onResume() {
        resumes.value++
        c.sdCards.refresh()
        // SD の通知カードの枚数も、ほかのアプリで消したり足したりした分を反映する
        c.importSession.recheck()
        c.indexScheduler.request()
    }

    /** SD が読めなかったとき、もう一度読む */
    fun retrySd() = c.importSession.refresh()

    fun setCameraSort(sort: CameraSort) = c.settings.update { it.copy(cameraSort = sort) }

    // アルバム・タグ・カメラの操作

    fun renameCamera(cameraKey: String, name: String) = viewModelScope.launch { c.cameras.rename(cameraKey, name) }

    fun renameAlbum(albumId: Long, name: String) = viewModelScope.launch { c.albums.rename(albumId, name) }

    fun unregisterAlbum(albumId: Long) = viewModelScope.launch { c.albums.unregister(albumId) }

    suspend fun createTag(name: String): TagRepository.CreateResult = c.tags.create(name)

    suspend fun renameTag(tagId: Long, name: String): Boolean = c.tags.rename(tagId, name)

    fun deleteTag(tagId: Long) = viewModelScope.launch { c.tags.delete(tagId) }
}
