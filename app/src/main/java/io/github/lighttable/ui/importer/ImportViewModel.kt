package io.github.lighttable.ui.importer

import io.github.lighttable.ui.components.GeoPickError
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.lighttable.AppContainer
import io.github.lighttable.data.db.AlbumSummary
import io.github.lighttable.data.db.TagEntity
import io.github.lighttable.data.repo.RawJpgMode
import io.github.lighttable.data.repo.TagRepository
import io.github.lighttable.geo.LocationMatcher
import io.github.lighttable.geo.TimelineLoader
import io.github.lighttable.importer.ConflictPolicy
import io.github.lighttable.importer.ImportCatalog
import io.github.lighttable.importer.ImportDest
import io.github.lighttable.importer.ImportJudge.Shot
import io.github.lighttable.importer.ImportJudge.ShotStatus
import io.github.lighttable.importer.ImportPlanner
import io.github.lighttable.importer.ImportSpace
import io.github.lighttable.importer.SourceState
import io.github.lighttable.importer.sd.SdCard
import io.github.lighttable.importer.sd.SdFile
import io.github.lighttable.ui.format.shotLocalTime
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 画面で選べる項目の状態 */
data class ImportChoices(
    /** 選んだ写真（代表のファイルの URI） */
    val selected: Set<Uri> = emptySet(),
    val newOnly: Boolean = false,
    val mode: RawJpgMode = RawJpgMode.Both,
    /** 取り込み先。null はまだ決まっていない */
    val destAlbumId: Long? = null,
    /** ユーザーが取り込み先を選んだか（選んでいなければ、機種から自動で入れる） */
    val destChosen: Boolean = false,
    val tagIds: Set<Long> = emptySet(),
    /**
     * 絞っている機種（カードに 2 つ以上の機種があるとき。SPEC 4.2）。null なら絞らず、全部の写真を並べる（初めはこれ。2026-12-31 に利用者が決めた）。
     * 選んだ写真は機種を切り替えても覚えておき、取り込むのは表示している写真の分だけ
     */
    val camera: String? = null,
    /** 全部の機種を並べているとき、1 つのアルバム（destAlbumId）にまとめて入れるか。false なら機種ごとに分けて入れる（2026-12-31 に利用者が決めた） */
    val oneAlbum: Boolean = false,
    /** この画面で選んだ、機種ごとの取り込み先（null は機種の分からない写真）。選んでいない機種は、前回の取り込み先を使う */
    val cameraDests: Map<String?, Long> = emptyMap(),
    /**
     * どの取り込み元（カードの UUID など。ImportSource.id）で選んだものか。null はまだ決まっていない。
     * 別のカードになったら、選んだものを初めに戻す（2026-12-03 に利用者が決めた。choicesForSource）
     */
    val source: String? = null,
)

/** 位置ログ（タイムライン）の状態（SPEC 8）。位置ログは画面を閉じれば捨てる */
sealed interface GeoState {
    data object Off : GeoState
    data object Loading : GeoState
    /** name は選んだファイルの名前（欄に出す） */
    data class Ready(val matcher: LocationMatcher, val name: String) : GeoState
}

/** 日付のまとまり */
data class ImportSection(val date: LocalDate, val shots: List<Shot<SdFile>>)

/**
 * 写真（代表のファイル）の撮った所の日時。Exif の時計の日時があればそれ、なければ撮影日時（読めなければファイルの更新日時）を
 * 端末の時刻帯で読む。写真一覧・ビューアと同じ出し方（shotLocalTime。G-4）にそろえる（2026-12-08 に利用者が決めた。G-18）
 */
fun ImportCatalog.shotLocalTime(file: SdFile, zone: ZoneId = ZoneId.systemDefault()): LocalDateTime? =
    shotLocalTime(takenAt[file], takenClock[file], null, zone)

/** 撮影日ごとの区切り。撮影日は撮った所の日付（G-18）。新しい日から並べ、日の中は一覧の並び（撮影日時の新しい順）のまま */
fun importSections(cat: ImportCatalog, newOnly: Boolean, zone: ZoneId = ZoneId.systemDefault()): List<ImportSection> =
    cat.shots
        .filter { !newOnly || it.status == ShotStatus.New }
        .groupBy { cat.shotLocalTime(it.primary, zone)!!.toLocalDate() }
        .map { (d, s) -> ImportSection(d, s) }
        .sortedByDescending { it.date }

class ImportViewModel(
    private val c: AppContainer,
    /** 選んだものを残す（ほかのアプリへ行っているあいだにプロセスが終わっても戻す。F-9） */
    private val savedState: SavedStateHandle = SavedStateHandle(),
    /** 取り込み先の空き容量（バイト。ImportSpace.available）。読めなければ null。メインスレッドの外で呼ぶ */
    private val readFreeSpace: () -> Long? = { null },
) : ViewModel() {

    val source: StateFlow<SourceState> = c.importSession.state

    private val _freeSpace = MutableStateFlow<Long?>(null)

    /** 取り込み先の空き容量（バイト）。読むまでと、読めないときは null（比べない） */
    val freeSpace: StateFlow<Long?> = _freeSpace

    private val _choices = MutableStateFlow(SavedChoices.read(savedState, ImportChoices(mode = c.settings.current.rawJpgMode)))
    val choices: StateFlow<ImportChoices> = _choices

    val albums: StateFlow<List<AlbumSummary>> = c.albums.observeSummaries().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val tags: StateFlow<List<TagEntity>> = c.tags.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 機種ごとの前回の取り込み先（取り込めるアルバムだけ。DestinationRepository.get） */
    val remembered: StateFlow<Map<String?, Long>> = combine(
        c.destinations.observeAll(),
        c.albums.observeSummaries().map { list -> list.map { it.id } }.distinctUntilChanged(),
    ) { saved, _ -> c.destinations.importable(saved) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** カード全体の、取込済の判定までした一覧。取り込み先が変わると作り直す（選択などが変わっただけでは作り直さない） */
    private val fullCatalog: StateFlow<ImportCatalog?> = combine(
        source.filterIsInstance<SourceState.Ready>(),
        _choices,
        remembered,
    ) { ready, ch, saved -> ready to importDest(ch, saved, ready.cameraKeys) }
        .distinctUntilChanged()
        // 作っているあいだに変わったら、作り終えてから最後の状態で作り直す（mapLatest で前のものを捨てると、
        // 撮影情報が増えるたびに捨て続けて、写真の多いカードでは読み終えるまで機種のチップが出ない）
        .conflate()
        .map { (ready, dest) -> c.importCatalog.build(ready, dest) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * 画面に出す一覧。カードに 2 つ以上の機種があって、機種で絞っていれば、その機種の写真だけ（cameraKey はその機種。絞っていなければ全部の写真で、cameraKey は null）。
     * 取込済は、いまの取り込み方で入れるファイルがそろっているかで決める（RAW のみで DNG を入れた写真は取込済）。
     * 一覧・枚数・取り込みは、すべてこれを使う
     */
    val catalog: StateFlow<ImportCatalog?> = combine(
        fullCatalog,
        _choices.map { it.camera }.distinctUntilChanged(),
        _choices.map { it.mode }.distinctUntilChanged(),
    ) { cat, camera, mode ->
        cat?.forCamera(resolvedCamera(camera, cat.cameras))?.withMode(mode)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** タグのシートに出す、選んだ写真の撮影日の近くで使ったタグ（なければ最近使ったタグ。SPEC 4.3） */
    @OptIn(ExperimentalCoroutinesApi::class)
    val nearTags: StateFlow<Set<Long>> = combine(catalog, _choices) { cat, ch ->
        cat?.shots.orEmpty().filter { it.primary.uri in ch.selected }.mapNotNull { cat?.takenAt?.get(it.primary) }
    }.distinctUntilChanged()
        .flatMapLatest { c.tags.observeSuggested(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val _progress = MutableStateFlow(SavedProgress.read(savedState))

    /**
     * 取り込みを始めたあと、インポートの画面の中に出す進捗（null は出していない）。
     * 進捗を別の画面として上に積まないので、戻るジェスチャーは標準の予測型で、下のライブラリが指に付いて見える
     * （インポートの中身は見えない。2026-12-03 に利用者が決めた。SPEC 4.2）
     */
    val progress: StateFlow<Started?> = _progress

    fun showProgress(started: Started) = setProgress(started)

    /** 中止で取り消し終えたら、進捗を消して、押す前の選んだもののインポートの画面に戻る */
    fun clearProgress() = setProgress(null)

    private fun setProgress(p: Started?) {
        _progress.value = p
        SavedProgress.write(savedState, p)
    }

    private val _starting = MutableStateFlow(false)

    /** 取り込みを始めているか（start() の途中）。そのあいだは「インポート」を押せない（F-8） */
    val starting: StateFlow<Boolean> = _starting

    private val _geo = MutableStateFlow<GeoState>(GeoState.Off)
    val geo: StateFlow<GeoState> = _geo

    /** 「接続したら通知」のカード（UUID） */
    val notifyCards: StateFlow<Set<String>> = c.sdNotifier.cards

    /** 初めの選んだもの（カードを替えたときに戻す） */
    private fun initialChoices() = ImportChoices(mode = c.settings.current.rawJpgMode)

    init {
        // インポートを開いたら、SD の接続の通知はもう要らない
        c.sdNotifier.dismissAll()
        // 別のカード（取り込み元）になったら、選んだものを初めに戻す。同じカードの挿し直しなら残す（2026-12-03 に利用者が決めた）。
        // 一覧を作るより先に戻す（一覧は裏で作るので、作り終えて取り込み先を入れるときには戻っている）
        viewModelScope.launch {
            source.filterIsInstance<SourceState.Ready>().map { it.source.id }.distinctUntilChanged().collect { id ->
                _choices.update { choicesForSource(it, id, initialChoices()) }
            }
        }
        viewModelScope.launch { _choices.collect { SavedChoices.write(savedState, it) } }
        // 機種が分かったら（切り替えたら）、その機種の前回の取り込み先を入れる（ユーザーが選んだあとは触らない）。
        // 機種を切り替えて、その機種の取り込み先を覚えていなければ、欄を空にして選んでもらう
        viewModelScope.launch {
            // 別のカードで同じ機種のときも入れ直すよう、取り込み元ごとに見る
            catalog.map { Triple(it?.source?.id, it?.cameraKey, it?.cameras?.size ?: 0) }.distinctUntilChanged().collect { (_, key, cameras) ->
                val ch = _choices.value
                val change = autoDestination(key, cameras, ch.destChosen, ch.destAlbumId) { ch.cameraDests[it] ?: c.destinations.get(it) } ?: return@collect
                _choices.update { it.copy(destAlbumId = change.albumId) }
            }
        }
    }

    fun sections(cat: ImportCatalog, newOnly: Boolean, zone: ZoneId = ZoneId.systemDefault()): List<ImportSection> = importSections(cat, newOnly, zone)

    /** 今の選択での計画（件数・容量・形式の表示と、取り込みに使う） */
    fun plan(cat: ImportCatalog, ch: ImportChoices, policy: ConflictPolicy = ConflictPolicy.KeepBoth): ImportPlanner.Plan<SdFile> =
        importPlan(cat, selectedShots(cat, ch), ch.mode, policy)

    fun selectedShots(cat: ImportCatalog, ch: ImportChoices): List<Shot<SdFile>> = selectedShots(cat, ch.selected)

    /** 同じ名前の確認に出す枚数（いまの取り込み方で入れるファイルの重なり。計画と同じ条件。F-7） */
    fun conflicts(cat: ImportCatalog, ch: ImportChoices): Int = ImportPlanner.conflicts(selectedShots(cat, ch), ch.mode) { it.name }

    /** 空き容量を読み直す */
    fun refreshFreeSpace() {
        viewModelScope.launch { _freeSpace.value = withContext(Dispatchers.IO) { readFreeSpace() } }
    }

    /** 計画のコピーに空き容量が足りなければ、画面に出す値（必要な容量と空き）。足りていれば null */
    fun shortage(plan: ImportPlanner.Plan<SdFile>, free: Long? = _freeSpace.value): ImportSpace.Shortage? =
        ImportSpace.shortage(ImportSpace.copyBytes(plan) { it.sizeBytes }, free)

    // 選択

    fun toggle(shot: Shot<SdFile>) {
        if (shot.status != ShotStatus.New) return
        _choices.update { ch -> ch.copy(selected = ch.selected.toggled(shot.primary.uri)) }
    }

    fun toggleSection(section: ImportSection) {
        val keys = section.shots.filter { it.status == ShotStatus.New }.map { it.primary.uri }
        _choices.update { ch ->
            val all = keys.all { it in ch.selected }
            ch.copy(selected = if (all) ch.selected - keys.toSet() else ch.selected + keys)
        }
    }

    /** なぞって選んだ結果 */
    fun setSelected(uris: Set<Uri>) = _choices.update { it.copy(selected = uris) }

    /** 表示している機種の新規を、すべて選ぶ。すでに全部選んであれば、すべて外す（フィルターの行の「すべて選択／選択解除」） */
    fun toggleAllNew(cat: ImportCatalog) = _choices.update { ch ->
        ch.copy(selected = toggledAll(ch.selected, cat.shots.filter { it.status == ShotStatus.New }.map { it.primary.uri }))
    }

    fun setNewOnly(v: Boolean) = _choices.update { it.copy(newOnly = v) }

    /** 表示する機種を切り替える */
    fun setCamera(camera: String) = _choices.update { withCamera(it, camera, remembered.value) }

    /** 機種の選択を外して、カードの全部の写真を並べる。取り込み先は機種ごとに戻す（1 つにまとめるアルバムは空になるため。autoDestination） */
    fun showAllCameras() = _choices.update { it.copy(camera = null, oneAlbum = false, destAlbumId = null, destChosen = false) }

    fun setMode(mode: RawJpgMode) = _choices.update { it.copy(mode = mode) }

    fun setDestination(albumId: Long) = _choices.update { withDestination(it, catalog.value, albumId) }

    /** 全部の機種を並べているときの入れ方：1 つのアルバムにまとめるか、機種ごとに分けるか */
    fun setOneAlbum(v: Boolean) = _choices.update { it.copy(oneAlbum = v) }

    /** 取り込み先のシートを閉じた。「1 つのフォルダ」にしただけで、フォルダを選ばずに閉じたら、機種ごとに戻す（2027-01-01 に利用者の指摘で直した） */
    fun closeDestination() = _choices.update { if (it.oneAlbum && it.destAlbumId == null) it.copy(oneAlbum = false) else it }

    /** 全部の機種を並べているときの、1 つの機種（null は機種の分からない写真）の取り込み先 */
    fun setCameraDestination(camera: String?, albumId: Long) = _choices.update { it.copy(cameraDests = it.cameraDests + (camera to albumId)) }

    /** 新しいフォルダを作って、1 つの機種の取り込み先にする。名前が使えなければ false */
    suspend fun createCameraFolder(camera: String?, name: String): Boolean {
        val id = c.albums.createFolder(name) ?: return false
        setCameraDestination(camera, id)
        return true
    }

    /** 新しいフォルダを作って取り込み先にする。名前が使えなければ false */
    suspend fun createFolder(name: String): Boolean {
        val id = c.albums.createFolder(name) ?: return false
        setDestination(id)
        return true
    }

    fun toggleTag(tagId: Long) = _choices.update { ch -> ch.copy(tagIds = ch.tagIds.toggled(tagId)) }

    /** 新しいタグを作って選ぶ。同じ名前があればそれを選ぶ */
    suspend fun createTag(name: String) {
        val id = when (val r = c.tags.create(name)) {
            is TagRepository.CreateResult.Created -> r.id
            is TagRepository.CreateResult.Exists -> r.id
            TagRepository.CreateResult.Blank -> return
        }
        _choices.update { it.copy(tagIds = it.tagIds + id) }
    }

    // 位置（SPEC 8）

    private var geoJob: Job? = null

    /** 選んだファイルが使えなかったわけ。画面が位置情報のシートを開き直して出す。閉じるか選び直したら [clearGeoError] で消す */
    val geoError = MutableStateFlow<GeoPickError?>(null)

    fun clearGeoError() {
        geoError.value = null
    }

    /**
     * タイムラインのファイルを読む。SD の写真の期間の点だけを持つ。使えなければ [geoError] に出す（読めたが写真の時期の記録がないときを分ける。K-7）。
     * 画面のスコープではなく ViewModel のスコープで読む（進捗の画面へ移っても読み続け、「読み込み中」のまま残らないように。F-2）
     */
    fun loadTimeline(uri: Uri) {
        geoError.value = null
        val times = catalog.value?.takenAt?.values?.takeIf { it.isNotEmpty() }
        if (times == null) {
            geoError.value = GeoPickError.Unreadable
            return
        }
        geoJob?.cancel()
        _geo.value = GeoState.Loading
        geoJob = viewModelScope.launch {
            val loaded = c.timelines.load(uri, times.min(), times.max())
            _geo.value = (loaded as? TimelineLoader.Result.Ready)?.let { GeoState.Ready(it.matcher, c.timelines.displayName(uri)) } ?: GeoState.Off
            geoError.value = when (loaded) {
                is TimelineLoader.Result.Ready -> null
                TimelineLoader.Result.OutOfPeriod -> GeoPickError.OutOfPeriod
                TimelineLoader.Result.Unreadable -> GeoPickError.Unreadable
            }
        }
    }

    fun clearGeo() {
        geoJob?.cancel()
        _geo.value = GeoState.Off
    }

    /** 選んだ写真ごとの位置（照合できたものだけ） */
    fun positions(cat: ImportCatalog, ch: ImportChoices, geo: GeoState = _geo.value): Map<Shot<SdFile>, LocationMatcher.Match> {
        val matcher = (geo as? GeoState.Ready)?.matcher ?: return emptyMap()
        return selectedShots(cat, ch).mapNotNull { shot -> cat.takenAt[shot.primary]?.let(matcher::locate)?.let { shot to it } }.toMap()
    }

    // 取り元

    fun onPicked(card: SdCard, tree: Uri): Boolean = c.importSession.onPicked(card, tree)

    fun useFolder(tree: Uri) = c.importSession.useFolder(tree)

    /** 読めなかった取り込み元を、もう一度読む */
    fun retry() = c.importSession.refresh()

    /** 一覧を出したまま、取り込み元を読み直す（画面に戻ったとき） */
    fun recheckSource() = c.importSession.recheck()

    fun pickIntent(card: SdCard) = c.sdAccess.pickIntent(card)

    /** 接続中の SD カード。読むフォルダを選び直すときに使う */
    val card: SdCard? get() = c.importSession.card

    fun setNotify(cardId: String, enabled: Boolean) = c.sdNotifier.setEnabled(cardId, enabled)

    /**
     * 取り込みを始める。始めた仕事を返す（SD に残るファイルの数と形式は、仕事に書く。J-2）。
     * 空き容量が足りなければ始めない（null）。ほかの取り込みが待っているか動いていれば、新しく作らずにその仕事を返す（進捗の画面へ進む）
     */
    suspend fun start(policy: ConflictPolicy): Started? {
        val cat = catalog.value ?: return null
        val ch = _choices.value
        if (!canStart(source.value, cat, importDest(ch, remembered.value, (source.value as? SourceState.Ready)?.cameraKeys.orEmpty()), _geo.value, _starting.value, selectedCameras(cat, ch.selected), hasUnread(cat, ch.selected))) return null
        _starting.value = true
        try {
            return startNow(cat, ch, policy)
        } finally {
            _starting.value = false
        }
    }

    private suspend fun startNow(cat: ImportCatalog, ch: ImportChoices, policy: ConflictPolicy): Started? {
        val plan = plan(cat, ch, policy)
        // いちばん多く入れるアルバム（1 つにまとめるときは、そのアルバム）
        val dest = plan.copies.mapNotNull { it.albumId }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: return null
        // 押した時点の空きで確かめる（表示は画面に戻ったときの値のため）
        val free = withContext(Dispatchers.IO) { readFreeSpace() }
        _freeSpace.value = free
        if (shortage(plan, free) != null) return null
        val positions = positions(cat, ch).flatMap { (shot, m) -> shot.files.map { it to (m.lat to m.lon) } }.toMap()
        return Started(c.importRunner.start(cat, plan, dest, ch.tagIds, positions).jobId)
    }

    /** 始めた仕事（進捗の画面に出す）。SD に残るファイルの数と形式は、仕事の記録から読む（ImportJobEntity.leftCount。J-2） */
    data class Started(val jobId: Long)

    private fun <T> Set<T>.toggled(v: T): Set<T> = if (v in this) this - v else this + v
}

/**
 * 取り込み元が sourceId になったときの選んだもの。同じカードの挿し直しなら今のまま。別のカードなら initial に戻す
 * （取り込み先は、そのカードの機種の前回の取り込み先があとから入る）。まだどのカードのものでもなければ、そのカードのものにする
 * （2026-12-03 に利用者が決めた）
 */
internal fun choicesForSource(current: ImportChoices, sourceId: String, initial: ImportChoices): ImportChoices = when (current.source) {
    sourceId -> current
    null -> current.copy(source = sourceId)
    else -> initial.copy(source = sourceId)
}

/** 絞る機種。選んである機種がカードになければ（まだ見つかっていない、写真を消した）、絞らずに全部の写真を並べる（null） */
internal fun resolvedCamera(chosen: String?, cameras: Collection<String>): String? = chosen?.takeIf { it in cameras }

/**
 * 機種を切り替えたあとの選び方。取り込み先は、その機種で覚えているもの（この画面で選んだもの、なければ前回の取り込み先）に入れ直す。
 * 一覧を作り直してから入れる（autoDestination）と、それまでの 1〜2 コマだけ取り込み先が決まっていない表示になるので、ここで一緒に入れる
 * （2027-01-01 に利用者の指摘で直した）
 */
internal fun withCamera(ch: ImportChoices, camera: String, remembered: Map<String?, Long>): ImportChoices =
    ch.copy(camera = camera, destAlbumId = ch.cameraDests[camera] ?: remembered[camera], destChosen = false)

/**
 * 取り込み先を選んだあとの選び方。機種で絞っているときは、その機種の取り込み先としても覚えておく（ほかの機種や、全部の機種の表示へ移って戻っても残るように）。
 * 全部の機種を並べているときと、機種がまだ分かりきらないうちは、全部をそのアルバムにまとめる
 * （あとからほかの機種が見つかっても、選んだアルバムが機種ごとの取り込み先に替わらないように）
 */
internal fun withDestination(ch: ImportChoices, cat: ImportCatalog?, albumId: Long): ImportChoices {
    val chosen = ch.copy(destAlbumId = albumId, destChosen = true)
    val camera = cat?.chosenCamera
    return when {
        camera != null -> chosen.copy(cameraDests = ch.cameraDests + (camera to albumId))
        cat == null || cat.allCameras || !cat.metaDone -> chosen.copy(oneAlbum = true)
        else -> chosen
    }
}

/** 取り込み先の欄を入れ直すときの値（null は欄を空にする） */
internal data class DestChange(val albumId: Long?)

/**
 * 機種が分かったとき（切り替えたとき）に入れる取り込み先。入れ直さないなら null（SPEC 4.2）。
 * 機種の前回の取り込み先を入れる。ユーザーが選んだあとと、機種が分からないときは触らない。
 * 機種を切り替えて、その機種の取り込み先を覚えていなければ、欄を空にして選んでもらう（機種が 1 つなら、そのまま）。
 * 2 つ以上の機種を全部並べているとき（cameraKey が null）も空にする（直前の機種の取り込み先に、ほかの機種の写真が混ざって入らないように）
 */
internal suspend fun autoDestination(
    cameraKey: String?,
    cameras: Int,
    destChosen: Boolean,
    current: Long?,
    remembered: suspend (String) -> Long?,
): DestChange? {
    if (destChosen) return null
    if (cameraKey == null) return if (cameras > 1 && current != null) DestChange(null) else null
    val dest = remembered(cameraKey) ?: if (cameras > 1) null else return null
    return if (dest != current) DestChange(dest) else null
}

/**
 * いまの選び方での取り込み先。2 つ以上の機種（cameras。カードで見つかった機種）を全部並べていて、1 つにまとめないなら機種ごと
 * （この画面で選んだもの、なければ前回の取り込み先）。1 つにまとめるにしても、フォルダを選ぶまでは機種ごとのまま
 */
internal fun importDest(ch: ImportChoices, remembered: Map<String?, Long>, cameras: Set<String>): ImportDest =
    if (cameras.size > 1 && resolvedCamera(ch.camera, cameras) == null && !(ch.oneAlbum && ch.destAlbumId != null)) ImportDest.PerCamera(remembered + ch.cameraDests) else ImportDest.One(ch.destAlbumId)

/** 選んだ写真の機種（null は機種の分からない写真） */
internal fun selectedCameras(cat: ImportCatalog, selected: Set<Uri>): Set<String?> = selectedShots(cat, selected).mapTo(LinkedHashSet()) { cat.shotCameras[it.primary] }

/** 選んだ写真に、撮影情報をまだ読んでいないものがあるか（機種が分からず、入れるアルバムを決められない） */
internal fun hasUnread(cat: ImportCatalog, selected: Set<Uri>): Boolean = cat.unread.isNotEmpty() && selectedShots(cat, selected).any { it.primary in cat.unread }

/** 取り込みの計画。同じ名前は入れるアルバムの中で比べるので、アルバムごとに計画を立てて合わせる。コピーの順は一覧の並びのまま */
internal fun importPlan(cat: ImportCatalog, shots: List<Shot<SdFile>>, mode: RawJpgMode, policy: ConflictPolicy): ImportPlanner.Plan<SdFile> {
    val plans = shots.groupBy { cat.dest.albumFor(cat.shotCameras[it.primary]) }.map { (album, group) ->
        val plan = ImportPlanner.plan(group, mode, policy, cat.existingNames[album].orEmpty()) { it.name }
        plan.copy(copies = plan.copies.map { it.copy(albumId = album) })
    }
    plans.singleOrNull()?.let { return it }
    val order = shots.flatMap { it.files }.withIndex().associate { (i, f) -> f to i }
    return ImportPlanner.Plan(plans.flatMap { it.copies }.sortedBy { order[it.file] }, plans.flatMap { it.leftOnCard })
}

/** 選んだ写真のうち、取り込む写真（表示している一覧にある新規だけ。ほかの機種で選んだ分と、取込済になった分は除く） */
internal fun selectedShots(cat: ImportCatalog, selected: Set<Uri>): List<Shot<SdFile>> =
    cat.shots.filter { it.primary.uri in selected && it.status == ShotStatus.New }

/** 出している進捗（ImportViewModel.progress）を SavedStateHandle に入れる・戻す（プロセスが終わっても進捗の画面のまま戻す） */
internal object SavedProgress {
    private const val JOB = "import.progress.job"

    fun write(h: SavedStateHandle, p: ImportViewModel.Started?) {
        h[JOB] = p?.jobId
    }

    fun read(h: SavedStateHandle): ImportViewModel.Started? = h.get<Long>(JOB)?.let { ImportViewModel.Started(it) }
}

/**
 * 選んだもの（ImportChoices）を SavedStateHandle に入れる・戻す（F-9。C-11 と同じ種類）。
 * フォルダやタイムラインの選択画面へ行っているあいだにプロセスが終わっても、選んだ写真・取り込み先・タグ・機種が残る
 */
internal object SavedChoices {
    private const val SELECTED = "import.selected"
    private const val NEW_ONLY = "import.newOnly"
    private const val MODE = "import.mode"
    private const val DEST = "import.dest"
    private const val DEST_CHOSEN = "import.destChosen"
    private const val TAGS = "import.tags"
    private const val CAMERA = "import.camera"
    private const val ONE_ALBUM = "import.oneAlbum"
    private const val CAMERA_DEST_KEYS = "import.cameraDest.cameras"
    private const val CAMERA_DEST_ALBUMS = "import.cameraDest.albums"
    private const val SOURCE = "import.source"

    /**
     * 残す大きさの上限（バイト）。保存の大きさの上限（約 1 MB。ほかの画面の分と合わせて）を超えて
     * TransactionTooLargeException で落ちないよう、余裕をみて 200 KB にする（F-18）
     */
    const val MAX_BYTES = 200_000

    /** 選んだ写真のほか（取り込み先・タグなど）に見込む大きさ */
    private const val OTHER_BYTES = 4_096

    /** URI 1 本の、文字の分のほかの大きさ（型の名前など。典型的な SAF の URI 121 字で、実際は 1 本あたり約 316 バイト） */
    private const val URI_OVERHEAD = 96

    /** 選んだ写真の URI を残したときの大きさの見積もり（バイト。実際より小さくならないように見積もる） */
    fun selectedBytes(selected: Collection<Uri>): Int = selected.sumOf { it.toString().length * 2 + URI_OVERHEAD }

    fun write(h: SavedStateHandle, ch: ImportChoices) {
        // 数千枚を選んだときは、選んだ写真だけ残さない（ほかの選んだものは残す）
        if (selectedBytes(ch.selected) <= MAX_BYTES - OTHER_BYTES) h[SELECTED] = ArrayList(ch.selected) else h.remove<Any>(SELECTED)
        h[NEW_ONLY] = ch.newOnly
        h[MODE] = ch.mode.name
        h[DEST] = ch.destAlbumId
        h[DEST_CHOSEN] = ch.destChosen
        h[TAGS] = ch.tagIds.toLongArray()
        h[CAMERA] = ch.camera
        h[ONE_ALBUM] = ch.oneAlbum
        // 機種の分からない写真（null）は、空の文字で残す
        h[CAMERA_DEST_KEYS] = ArrayList(ch.cameraDests.keys.map { it.orEmpty() })
        h[CAMERA_DEST_ALBUMS] = ch.cameraDests.values.toLongArray()
        h[SOURCE] = ch.source
    }

    /** 何も残っていなければ initial。値が壊れていれば、その項目だけ initial の値 */
    fun read(h: SavedStateHandle, initial: ImportChoices): ImportChoices {
        if (!h.contains(MODE)) return initial
        return ImportChoices(
            selected = h.get<ArrayList<Uri>>(SELECTED)?.toSet() ?: initial.selected,
            newOnly = h[NEW_ONLY] ?: initial.newOnly,
            mode = h.get<String>(MODE)?.let { m -> RawJpgMode.entries.firstOrNull { it.name == m } } ?: initial.mode,
            destAlbumId = h[DEST],
            destChosen = h[DEST_CHOSEN] ?: initial.destChosen,
            tagIds = h.get<LongArray>(TAGS)?.toSet() ?: initial.tagIds,
            camera = h[CAMERA],
            oneAlbum = h[ONE_ALBUM] ?: initial.oneAlbum,
            cameraDests = h.get<ArrayList<String>>(CAMERA_DEST_KEYS).orEmpty().map { it.ifEmpty { null } }.zip(h.get<LongArray>(CAMERA_DEST_ALBUMS)?.toList().orEmpty()).toMap(),
            source = h[SOURCE],
        )
    }
}

/**
 * 「インポート」を押せるか（選んだ写真・空き容量のほかの条件）。
 * - 取り込み元が読めていて（Ready）、一覧がその取り込み元から作ったものであること。カードを抜いたあとや、
 *   別のカードを挿した直後の前のカードの一覧で始めると、ファイルを読めずにすべて失敗するため（F-6）。
 *   カードの中身が変わって読み直したあとも、作り直すまでは押せない（抜いたファイルを含む古い一覧で始めないように。F-20）
 * - 一覧が、選んだ写真の機種（cameras）について、いまの取り込み先で取込済と同じ名前を判定したものであること。取り込み先を選び直した直後は、作り直すまで押せない
 *   （前の取り込み先の判定のまま取り込むと、すでにある写真も新規として二重にコピーされるため。F-1）
 * - 位置ログを読んでいるあいだは押せない（位置を付けずに取り込んでしまうため。F-2）
 * - 選んだ写真の撮影情報を読むまでは押せない（ほかの機種の写真を、違うアルバムに入れてしまわないように）
 * - 始めているあいだ（空き容量を読み、仕事を作るまで）は押せない（2 回押して、進捗の画面が 2 枚積まれないように。F-8）
 */
internal fun canStart(
    source: SourceState,
    cat: ImportCatalog?,
    dest: ImportDest,
    geo: GeoState,
    starting: Boolean = false,
    /** 選んだ写真の機種。機種ごとに分けて入れるときは、どの機種の取り込み先も決まっていること */
    cameras: Set<String?> = setOf(null),
    unread: Boolean = false,
): Boolean =
    !starting && !unread && source is SourceState.Ready && cat != null && cat.source == source.source && cat.revision == source.revision &&
        cameras.all { dest.albumFor(it) != null && dest.albumFor(it) == cat.dest.albumFor(it) } && geo !is GeoState.Loading

/** keys（新規の写真）をすべて選んだ結果。すでに全部選んであれば、その分だけを外す（ほかの機種で選んだ分は残す） */
internal fun <K> toggledAll(selected: Set<K>, keys: Collection<K>): Set<K> =
    if (keys.isNotEmpty() && selected.containsAll(keys)) selected - keys.toSet() else selected + keys
