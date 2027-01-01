package io.github.lighttable.ui.album

import kotlinx.coroutines.isActive
import io.github.lighttable.ui.components.GeoPickError
import io.github.lighttable.R
import androidx.annotation.StringRes
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.lighttable.AppContainer
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.AlbumSummary
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.data.db.TagEntity
import io.github.lighttable.data.media.ImageFolders
import io.github.lighttable.data.media.MediaStoreSource
import io.github.lighttable.exif.FileKind
import io.github.lighttable.geo.GeoTask
import io.github.lighttable.geo.GeoTasks
import io.github.lighttable.geo.PlaceRange
import io.github.lighttable.geo.TimelineLoader
import io.github.lighttable.data.repo.PhotoQuery
import io.github.lighttable.data.repo.Settings
import io.github.lighttable.data.repo.TagRepository
import io.github.lighttable.importer.ConflictPolicy
import io.github.lighttable.importer.ProgressThrottle
import io.github.lighttable.manage.PhotoMover
import io.github.lighttable.manage.QuietNotice
import io.github.lighttable.manage.TaskNotifications
import io.github.lighttable.ui.components.GeoSheetState
import io.github.lighttable.ui.format.shotLocalTime
import io.github.lighttable.ui.navigation.SourceKind
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 撮影日のまとまり（撮影日時が分からない写真は date = null で最後。見出しは付けない。MASTER 10 章「—」で埋めない） */
data class PhotoSection(val date: LocalDate?, val photos: List<PhotoEntity>)

/**
 * 写真を撮影日ごとに分ける。新しい日から並べ、撮影日時の分からない写真は最後に 1 つにまとめる。
 * 撮影日は撮った所の日付（shotLocalTime。ビューアの撮影日時と同じ。G-4）。日の中の並びは、渡した順のまま（一覧・ギャラリー・ビューアで同じ並びにする）
 */
fun photoSections(photos: List<PhotoEntity>, zone: ZoneId = ZoneId.systemDefault()): List<PhotoSection> =
    photos.groupBy { p -> p.shotLocalTime(zone)?.toLocalDate() }
        .map { (d, list) -> PhotoSection(d, list) }
        .sortedWith(compareByDescending<PhotoSection> { it.date != null }.thenByDescending { it.date })

/**
 * ギャラリーと、ギャラリーから開いたビューアの並び。日は一覧と同じく新しい日から、日の中は撮影順（古い順）にして、
 * 写真の左上の時刻で 1 日の流れが読めるようにする（2026-11-28 に利用者が決めた）。[photos] は一覧と同じ新しい順で渡す
 */
fun gallerySections(photos: List<PhotoEntity>, zone: ZoneId = ZoneId.systemDefault()): List<PhotoSection> =
    photoSections(photos, zone).map { it.copy(photos = it.photos.asReversed()) }

/**
 * ギャラリーに並べる写真。写真集なので静止画だけ（動画は並べない）。ギャラリー・ギャラリーから開いたビューア・
 * ギャラリーの「すべて選択」が同じ写真を数えるよう、ここだけで決める（棚卸し G-9）
 */
fun galleryPhotos(photos: List<PhotoEntity>): List<PhotoEntity> = photos.filter { it.mediaKind == MediaKind.Image }

/** 選んだ写真（表紙）の入っているアルバム。選んでいなければ null */
internal fun selectedAlbums(selection: Set<Long>?, photos: List<PhotoEntity>): Set<Long>? =
    if (selection.isNullOrEmpty()) null else photos.filter { it.id in selection }.mapTo(HashSet()) { it.albumId }

/**
 * 移す先の候補：選んだ写真がすべて 1 つのアルバムに入っていれば、そのアルバムを除く（SPEC 4.3.5）。
 * DCIM・Pictures の外に登録したアルバムには移せないので出さない（K-4。取り込み先と同じ判定）
 */
internal fun moveTargets(albums: List<AlbumSummary>, selected: Set<Long>): List<AlbumSummary> =
    albums.filter { a -> ImageFolders.accepts(a.relativePath) && !(selected.size == 1 && a.id in selected) }

/** 写真 1 枚（ショット）に位置を付けるときの、書くファイルと位置 */
data class GeoTarget(val files: List<PhotoEntity>, val lat: Double, val lon: Double)

/**
 * 写真 1 枚に書くファイルと位置。versions はショットの版ごとの組のファイル（表紙の順。shotGroups）、locate はタイムラインで照合した位置。
 * ショットのどれかの版にすでに位置があれば（位置を入れた現像の書き出しなど）、タイムラインではなく、その位置を残りの版に書く
 * （同じショットに違う位置を入れない。2026-12-08 に利用者が決めた。棚卸し E-6）。版どうしで位置が違えば、表紙の順
 * （作られた日時の新しい順。組の中はファイルの並び）で最初に位置を持つファイルの位置。どの版にも位置がなければ locate の位置。
 * 書くのは、今あるファイルのうち位置を書ける形（JPEG・RAW）で、まだ位置のないもの。書くものがなければ null
 */
internal fun geoTarget(versions: List<List<PhotoEntity>>, locate: () -> Pair<Double, Double>?): GeoTarget? {
    val present = versions.flatten().filter { it.missingSince == null }
    val files = geoFiles(versions)
    if (files.isEmpty()) return null
    val (lat, lon) = present.firstNotNullOfOrNull { p -> p.latitude?.let { la -> p.longitude?.let { lo -> la to lo } } } ?: locate() ?: return null
    return GeoTarget(files, lat, lon)
}

/** 写真 1 枚（ショット）のうち、位置を書けるファイル（JPEG と RAW の、まだ位置のないもの） */
private fun geoFiles(versions: List<List<PhotoEntity>>): List<PhotoEntity> =
    versions.flatten().filter { it.missingSince == null && (it.fileKind == FileKind.JPEG || it.fileKind == FileKind.RAW) && !it.located }

private val PhotoEntity.located: Boolean get() = latitude != null && longitude != null

/** 選んだ写真のすべてに、もう位置があるか（書き足すファイルもない） */
internal fun allLocated(photos: List<List<List<PhotoEntity>>>): Boolean =
    photos.isNotEmpty() && photos.all { v -> geoFiles(v).isEmpty() && v.flatten().any { it.missingSince == null && it.located } }

/** 書くものがなく、そのわけが、写真の時期の記録がないことか（位置を書けるファイルがあるのに、1 枚も合わない。K-7） */
internal fun outOfPeriod(photos: List<List<List<PhotoEntity>>>, targets: List<GeoTarget>): Boolean =
    targets.isEmpty() && photos.any { geoFiles(it).isNotEmpty() }

/** 一覧の下に出す知らせ（ErrorNotice） */
enum class ListNotice(@param:StringRes val text: Int) {
    /** 移せなかった写真がある */
    MoveFailed(R.string.move_failed),

    /** 選んだ写真のすべてに、もう位置がある（K-11） */
    AlreadyLocated(R.string.geo_already),
}

/** 写真一覧（アルバム／タグ／カメラ共通）。kind と id は画面の行き先（ルート）のまま */
class PhotoListViewModel(
    private val c: AppContainer,
    val kind: SourceKind,
    val id: String,
) : ViewModel() {

    private fun <T> Flow<T>.state(initial: T): StateFlow<T> = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    /** グリッドに見えていた範囲（位置）。ビューアから戻ったとき、見ていた写真が外なら動かすのに使う */
    var visibleItems: IntRange = IntRange.EMPTY

    /** グリッドの上に留まった日付の見出しの高さ（px。まだ留まったことがなければ 0）。ビューアから戻ったとき、写真がその裏に入らないようにする */
    var pinnedDayHeight: Int = 0

    /** ギャラリーに見えていた範囲（並びの位置）。使い方はグリッドと同じ */
    var galleryVisibleItems: IntRange = IntRange.EMPTY

    /** 選択中の写真（代表の id）。null は選択モードでない */
    val selection = MutableStateFlow<Set<Long>?>(null)

    /** 機種の分からない写真のカメラ（このときだけ「不明なカメラ」と出す） */
    val unknownCamera: Boolean = kind == SourceKind.Camera && id.isEmpty()

    /** 地図から開いた場所（しるしの写真の範囲）。場所でなければ null */
    private val place: PlaceRange? = if (kind == SourceKind.Place) PlaceRange.decode(id) else null

    /** 場所の真ん中（地名が引けないときの見出し。SPEC 8.7） */
    val placeCenter: Pair<Double, Double>? = place?.bounds?.let { it.centerLat to it.centerLon }

    /** 場所の地名（市区町村）。引いているあいだと、引けなかったときは null */
    private val placeName = MutableStateFlow<String?>(null)

    /** 場所の地名を引き終えたか。引けなかったときは、見出しを緯度・経度にする（引いているあいだは空） */
    val placeResolved = MutableStateFlow(place == null)

    init {
        // 地名は 1 回だけ引く（一覧とビューアを行き来するたびに引き直さない）
        place?.let { p ->
            viewModelScope.launch {
                placeName.value = c.placeNamer.name(p.bounds.centerLat, p.bounds.centerLon)
                placeResolved.value = true
            }
        }
    }

    /**
     * 見出し（アルバムの名前、タグの名前、機種、場所の地名）。読み込み中は null（画面では空にする）。
     * カメラは利用者が付けた表示名（なければ機種名）。ライブラリが先に読んだ名前で、初めから出す。
     * 不明なカメラは null のまま（unknownCamera）
     */
    val title: StateFlow<String?> = when (kind) {
        SourceKind.Album -> c.albums.observe(id.toLong()).map { it?.title }
        SourceKind.Tag -> c.tags.observe(id.toLong()).map { it?.name }
        SourceKind.Camera -> if (id.isEmpty()) flowOf(null) else c.cameras.observeNames().map { it[id] ?: id }
        // 場所は地名（市区町村）。引けなければ null のまま（画面で緯度・経度を出す。placeCenter）
        SourceKind.Place -> placeName
    }.state(if (kind == SourceKind.Camera && id.isNotEmpty()) c.cameras.cachedName(id) else null)

    /** 利用者が付けた機種の表示名（機種 → 表示名）。ギャラリーの冒頭の機種に使う */
    val cameraNames: StateFlow<Map<String, String>> = c.cameras.observeNames().state(c.cameras.lastNames)

    val photos: StateFlow<List<PhotoEntity>?> = c.photos.observe(query()).state(null)

    private var awaiting: Job? = null

    /**
     * 写真のないタグから写真を選びに行くあいだも、一覧を読み続ける。戻ったときに、古い「0 枚」が一瞬見えないように
     * （見えていない画面の一覧は 5 秒で読むのをやめるため）。写真が入ったら終わる
     */
    fun awaitFirstPhotos() {
        if (awaiting?.isActive == true) return
        awaiting = viewModelScope.launch { photos.first { !it.isNullOrEmpty() } }
    }

    val allTags: StateFlow<List<TagEntity>> = c.tags.observeAll().state(emptyList())

    /** タグのシートに出す、選んだ写真の撮影日の近くで使ったタグ（なければ最近使ったタグ。SPEC 4.3） */
    @OptIn(ExperimentalCoroutinesApi::class)
    val nearTags: StateFlow<Set<Long>> = combine(selection, photos) { sel, list ->
        if (sel.isNullOrEmpty()) emptyList() else list.orEmpty().filter { it.id in sel }.mapNotNull { it.takenAt }
    }.distinctUntilChanged()
        .flatMapLatest { c.tags.observeSuggested(it) }
        .state(emptySet())

    /** 選んだ写真のすべてに付いているタグ */
    @OptIn(ExperimentalCoroutinesApi::class)
    val tagsOnSelection: StateFlow<Set<Long>> = selection.flatMapLatest { c.tags.observeOnAll(it.orEmpty()) }.state(emptySet())

    val settings: StateFlow<Settings> = c.settings.observe().state(c.settings.current)

    private fun query(): PhotoQuery = when (kind) {
        SourceKind.Album -> PhotoQuery.Album(id.toLong())
        SourceKind.Tag -> PhotoQuery.Tag(id.toLong())
        SourceKind.Camera -> PhotoQuery.Camera(id.ifEmpty { null })
        SourceKind.Place -> PhotoQuery.Place(place ?: PlaceRange.NOWHERE)
    }

    fun sections(photos: List<PhotoEntity>, zone: ZoneId = ZoneId.systemDefault()): List<PhotoSection> = photoSections(photos, zone)

    fun toggleFit() = c.settings.update { it.copy(fitThumbnails = !it.fitThumbnails) }


    /** ピンチで変えた列数を、窓の大きさで決まる標準の列数 base からの段の差として覚える（SPEC 4.10） */
    fun setColumns(n: Int, base: Int) = c.settings.update { it.copy(gridStep = n - base) }

    // 選択

    /** 選択モードに入る（まだ何も選んでいない） */
    fun enterSelection() = selection.update { it ?: emptySet() }

    fun startSelection(photoId: Long) = selection.update { setOf(photoId) }

    fun toggleSelection(photoId: Long) = selection.update { s ->
        val next = s.orEmpty().let { if (photoId in it) it - photoId else it + photoId }
        next.ifEmpty { null }
    }

    fun clearSelection() = selection.update { null }

    /** 見えている写真をすべて選ぶ（選択モードのまま） */
    fun selectAll(ids: Collection<Long>) = selection.update { ids.toSet() }

    /** 撮影日の見出しのチェック：その日の写真がすべて選ばれていれば外し、そうでなければすべて選ぶ（選択モードのまま） */
    fun toggleDay(ids: List<Long>) = selection.update { s ->
        val sel = s.orEmpty()
        if (ids.all { it in sel }) sel - ids.toSet() else sel + ids
    }

    /**
     * 一覧が変わったら、一覧から外れた写真を選択から外す（選択モードのまま。G-1）。表紙が替わって外れた写真は、
     * 同じショット（組）の新しい表紙に付け替える（今の行を DB から読んで決める。2026-12-07 に利用者が決めた）
     */
    fun pruneSelection(shown: List<PhotoEntity>) {
        val ids = shown.mapTo(HashSet()) { it.id }
        val missing = selection.value.orEmpty().filter { it !in ids }
        if (missing.isEmpty()) return
        viewModelScope.launch {
            val rows = missing.mapNotNull { c.photos.get(it) }.associateBy { it.id }
            // 読んでいるあいだに一覧が変わっていれば、新しい一覧で決める
            val latest = photos.value ?: shown
            selection.update { remapSelection(it, latest, rows) }
        }
    }

    /** なぞって選んだ結果（選択モードのまま。0 枚でも抜けない） */
    fun setSelection(ids: Set<Long>) = selection.update { ids }

    /** 選んだ写真のすべてに付いていれば外し、そうでなければ全部に付ける（組の両方に付く） */
    fun toggleTag(tagId: Long) {
        val ids = selection.value ?: return
        viewModelScope.launch {
            if (tagId in tagsOnSelection.value) c.tags.remove(tagId, ids) else c.tags.add(tagId, ids)
        }
    }

    /** 選んだ写真（組の表紙）。メインのスレッドの外で読む（数百枚でも画面を止めない。G-5） */
    suspend fun selectedPhotos(): List<PhotoEntity> = withContext(Dispatchers.IO) { selection.value.orEmpty().mapNotNull { c.photos.get(it) } }

    /** 共有で渡す写真。外のアルバムで Pictures に編集の書き出しがあれば、その書き出し（SPEC 4.3.4・4.3.5。2026-12-03） */
    suspend fun selectedShareTargets(): List<PhotoEntity> = withContext(Dispatchers.IO) { selectedPhotos().map { c.editor.shareTarget(it) } }

    /**
     * 選んだ写真ごとの、組のファイル（今あるものだけ）。削除と、移すファイルの数に使う。
     * 外のアルバムの写真は Pictures にある編集の書き出しも（SPEC 4.3.5。2026-12-03）
     */
    suspend fun selectedGroups(): List<List<PhotoEntity>> = withContext(Dispatchers.IO) { selectedPhotos().map { c.editor.files(it) } }

    /**
     * 選んだ写真の組のファイルの数（削除・移すを押せるかに使う。G-5）。数えているあいだは null。
     * 選び替えるたびに数え直さないよう、少し待ってから数える。[BULK_MAX_PHOTOS] 枚を超えれば数えない（枚数だけで押せない）
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val selectionFiles: StateFlow<Int?> = selection.transformLatest { ids ->
        emit(null)
        if (ids.isNullOrEmpty() || ids.size > BULK_MAX_PHOTOS) return@transformLatest
        delay(FILE_COUNT_DELAY_MS)
        emit(withContext(Dispatchers.IO) { ids.sumOf { id -> c.photos.get(id)?.let { c.editor.files(it).size } ?: 0 } })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * アルバムに移す先の候補（登録済み）。選んだ写真がすべて入っているアルバムは除く（SPEC 4.3.5）。
     * 選んだ写真のアルバムは手元の一覧から引き、選択が変わるたびに DB を 1 枚ずつ引かない。
     * 画面はシートを開いているあいだだけ購読する（G-7）。
     * null は読み込み中。シートを閉じたら null に戻し、開くたびに読み終えてからシートを出す（I-36。前は、はじめの空の一覧で
     * シートを開き、あとから候補が「＋ 新しいフォルダ」の前に入るので、シートが全画面まで広がり、一覧が末尾まで流れていた）
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val moveTargets: StateFlow<List<AlbumSummary>?> = combine(selection, photos) { sel, list -> selectedAlbums(sel, list.orEmpty()) }
        .distinctUntilChanged()
        .flatMapLatest<Set<Long>?, List<AlbumSummary>?> { albums ->
            if (albums == null) flowOf(emptyList()) else c.albums.observeSummaries().map { moveTargets(it, albums) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 0, replayExpirationMillis = 0), null)

    fun albumHead(albumId: Long): Flow<List<PhotoEntity>> = c.albums.observeHead(albumId, 1)

    /** 移す準備（名前の重なり・確認の要るファイル）。アルバムがなければ null */
    suspend fun prepareMove(albumId: Long): PhotoMover.Prepared? = c.db.albums().get(albumId)?.let { prepareMove(it) }

    /** 移す準備。dest はまだ登録していない新しいフォルダでもよい（[moveFolder]） */
    suspend fun prepareMove(dest: AlbumEntity): PhotoMover.Prepared = c.mover.prepare(selection.value.orEmpty(), dest)

    /** 一覧の下に出す知らせ。閉じるか、次に移す・位置を付けるまで残す */
    val notice = MutableStateFlow<ListNotice?>(null)

    /** 移せなかった写真があることを、この画面に出す。画面をもう閉じていれば出さずに false */
    fun showMoveFailed(): Boolean {
        if (!viewModelScope.isActive) return false
        notice.value = ListNotice.MoveFailed
        return true
    }

    /** 移している最中か（そのあいだは操作バーを押せない。G-2） */
    val moving = MutableStateFlow(false)

    /**
     * 移す。アプリ全体のスコープで走らせ、途中で画面を閉じても最後まで移す（ファイルと DB の場所がずれないように。G-2、C-1 と同じ形）。
     * 終わったら選択モードを終え、[onDone] に移した写真の数を渡す（メインのスレッドで。画面を閉じたあとにも呼ぶ）
     */
    fun move(prepared: PhotoMover.Prepared, policy: ConflictPolicy, onDone: (Int) -> Unit) {
        if (moving.value) return
        moving.value = true
        notice.value = null
        // 進み具合は通知で出す（取り込みと同じ形。許可がなければ出さない。2026-12-07 に利用者が決めた。G-2）。
        // 3 秒以内に終われば、進み具合も完了も出さない（2026-12-08 に利用者が決めた。G-20）
        val task = TaskNotifications.Task.Move
        c.taskNotifications.begin(task)
        val throttle = ProgressThrottle()
        val quiet = QuietNotice(SystemClock.elapsedRealtime())
        c.appScope.launch {
            val latest = AtomicReference(0 to 0)
            // 移す処理のスレッドと時計の両方から呼ぶ
            fun showProgress(done: Int, total: Int) = synchronized(throttle) {
                val now = SystemClock.elapsedRealtime()
                if (quiet.progress(now) && throttle.shouldNotify(done, total, now)) c.taskNotifications.showProgress(task, done, total)
            }
            // 3 秒のあいだ済んだ数が変わらなくても（大きな写真）、3 秒を超えたら進み具合を出す
            val timer = launch {
                delay(QuietNotice.QUIET_MS + 1)
                latest.get().let { (done, total) -> showProgress(done, total) }
            }
            val n = try {
                c.mover.move(prepared, policy) { done, total ->
                    latest.set(done to total)
                    showProgress(done, total)
                }
            } catch (e: Throwable) {
                withContext(NonCancellable) { timer.cancelAndJoin() }
                c.taskNotifications.hideProgress(task)
                throw e
            } finally {
                clearSelection()
                moving.value = false
            }
            // 時計の進み具合を出し終えてから決める（完了のあとに進み具合が残らないように）
            timer.cancelAndJoin()
            if (quiet.finished(SystemClock.elapsedRealtime())) c.taskNotifications.showFinished(task, n) else c.taskNotifications.hideProgress(task)
            withContext(Dispatchers.Main) { onDone(n) }
        }
    }

    /** 移し先の新しいフォルダ（Pictures/名前/）。登録は端末の確認のあと（PhotoMover。K-9）。名前に使えない文字があれば null */
    suspend fun moveFolder(name: String): AlbumEntity? = c.albums.newFolder(name, parent = "Pictures")

    /** ゴミ箱に移したあと。索引を更新して一覧から消し、選択モードを終える。更新は画面を閉じても最後まで走らせる（編集の設定の付け替えが漏れないように） */
    fun afterTrash() {
        clearSelection()
        c.appScope.launch { c.indexer.sync() }
    }

    // 位置を付ける（カメラの一覧の選択中。SPEC 8）

    /**
     * 写真ごとの書くファイル（JPEG と RAW）と位置（[geoTarget]）。foreign は書く前に端末の確認が要るファイル。
     * 書くファイルは、ショット（別のフォルダの現像の書き出しと元の写真。SPEC 3.4）の位置のないファイル。元の写真にも現像にも位置が付く
     */
    data class GeoPlan(val targets: List<GeoTarget>, val photos: Int, val foreign: List<Uri>)

    /** シートの中身。null は閉じている */
    val geoSheet = MutableStateFlow<GeoSheetState?>(null)

    /** 位置を付けた写真の数 */
    val geoWritten = MutableStateFlow(0)
    private var geoJob: Job? = null

    /** 書いている前面の仕事（E-1）。書き終えるか中止したら null */
    private var geoRun: GeoTasks.Run? = null

    fun openGeo() {
        notice.value = null
        geoSheet.update { GeoSheetState.Choose() }
    }

    /** シートを閉じる（照合・書き込みの「中止」も）。書き終えていたら選択モードも終える */
    fun closeGeo() {
        geoJob?.cancel()
        // 書いている途中なら、仕事を中止する（写真ごとの切れ目で止まる。E-2）。画面を閉じただけなら止めない（E-1）
        geoRun?.let { if (geoSheet.value is GeoSheetState.Working) c.geoTasks.cancel(it) }
        geoRun = null
        geoPrep.update { null }
        if (geoSheet.value == GeoSheetState.Done) clearSelection()
        geoSheet.update { null }
    }

    /** 照合の結果 */
    sealed interface GeoPrep {
        data class Ready(val plan: GeoPlan) : GeoPrep

        /** タイムラインを読めない */
        data object Unreadable : GeoPrep

        /** タイムラインに、写真の時期の記録がない（K-7） */
        data object OutOfPeriod : GeoPrep

        /** 選んだ写真のすべてに、もう位置がある（K-11） */
        data object AlreadyLocated : GeoPrep
    }

    /** 照合を終えて、書くものがある知らせ（画面が受けて、書くか端末の確認を出す）。受けたら [geoPrepHandled] で消す */
    val geoPrep = MutableStateFlow<GeoPrep.Ready?>(null)

    /**
     * 端末の確認（createWriteRequest）を待っている書き込み。確認の画面を出しているあいだに画面が作り直されても
     * （回転、大画面の窓の大きさ）、許可のあとで書けるよう vm に持つ（棚卸し E-18）
     */
    var waitingGeo: GeoPlan? = null

    fun geoPrepHandled() = geoPrep.update { null }

    /**
     * タイムラインを読んで、選んだ写真と照合し、終えたら [geoPrep] で知らせる。
     * 照合している間に「中止」（[closeGeo]）を押したら取り消し、知らせない（棚卸し E-2。前は照合が終わると全部に書き始めた）
     */
    fun startGeo(uri: Uri) {
        geoJob?.cancel()
        geoSheet.update { GeoSheetState.Working(0, selection.value?.size ?: 0) }
        geoJob = viewModelScope.launch {
            val prep = prepareGeo(uri)
            ensureActive()
            when (prep) {
                is GeoPrep.Ready -> geoPrep.value = prep
                // ファイルが使えなければ、シートを選ぶところへ戻し、手順の下にわけを出す
                GeoPrep.Unreadable -> backToChoose(GeoPickError.Unreadable)
                GeoPrep.OutOfPeriod -> backToChoose(GeoPickError.OutOfPeriod)
                // もう位置があるときは、ファイルを選び直しても書くものがないので、シートを閉じて一覧に知らせる（選択は残す）
                GeoPrep.AlreadyLocated -> {
                    geoSheet.update { if (it is GeoSheetState.Working) null else it }
                    notice.value = ListNotice.AlreadyLocated
                }
            }
        }
    }

    private fun backToChoose(error: GeoPickError) = geoSheet.update { if (it is GeoSheetState.Working) GeoSheetState.Choose(error) else it }

    private suspend fun prepareGeo(uri: Uri): GeoPrep {
        val photos = selectedPhotos()
        val versions = photos.map { c.photos.shotGroups(it) }
        if (allLocated(versions)) return GeoPrep.AlreadyLocated
        val times = photos.mapNotNull { it.takenAt }
        val loaded = if (times.isEmpty()) TimelineLoader.Result.OutOfPeriod else c.timelines.load(uri, times.min(), times.max())
        if (loaded == TimelineLoader.Result.Unreadable) return GeoPrep.Unreadable
        // 時期の記録がなくても、ショットのほかの版に位置があれば、それを書く（E-6）
        val matcher = (loaded as? TimelineLoader.Result.Ready)?.matcher
        val targets = photos.zip(versions).mapNotNull { (p, v) ->
            geoTarget(v) { p.takenAt?.let { matcher?.locate(it) }?.let { it.lat to it.lon } }
        }
        if (outOfPeriod(versions, targets)) return GeoPrep.OutOfPeriod
        val uris = targets.flatMap { t -> t.files.map { MediaStoreSource.contentUri(it.mediaKind, it.mediaStoreId) } }
        return GeoPrep.Ready(GeoPlan(targets, photos.size, c.geoWriter.foreign(uris, c.packageName)))
    }

    /**
     * 書く。前面の仕事（GeoWorker）にして、画面を閉じても最後まで書く。書いているあいだは進み具合の通知を出す
     * （どこまで位置を付けたか分からなくならないように。2026-12-07 に利用者が決めた。E-1）。
     * シートには仕事の進み具合を出す。「中止」（[closeGeo]）は写真ごとの切れ目で効き、書いた写真までは索引に入れる（棚卸し E-2）。
     * ほかのアプリのファイルの書く許可（createWriteRequest）は、画面で取ってからここを呼ぶ
     */
    fun runGeo(plan: GeoPlan) {
        geoJob?.cancel()
        val task = GeoTask(
            plan.targets.map { t ->
                GeoTask.Item(t.lat, t.lon, t.files.map { f -> GeoTask.File(MediaStoreSource.contentUri(f.mediaKind, f.mediaStoreId).toString(), f.fileName, f.takenAt) })
            },
        )
        geoJob = viewModelScope.launch {
            val run = c.geoTasks.enqueue(task)
            geoRun = run
            c.geoTasks.observe(run).map(GeoRunState::of)
                .onEach { state ->
                    if (state is GeoRunState.Finished) geoWritten.update { state.written }
                    geoSheet.update { geoSheetAfter(it, state) }
                }
                .first { it is GeoRunState.Finished || it == GeoRunState.Stopped }
            geoRun = null
        }
    }

    suspend fun createTag(name: String) {
        val ids = selection.value ?: return
        val tagId = when (val r = c.tags.create(name)) {
            is TagRepository.CreateResult.Created -> r.id
            is TagRepository.CreateResult.Exists -> r.id
            TagRepository.CreateResult.Blank -> return
        }
        c.tags.add(tagId, ids)
    }
}
