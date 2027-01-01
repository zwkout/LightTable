package io.github.lighttable.importer

import android.content.ContentResolver
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.data.repo.RawJpgMode
import io.github.lighttable.exif.FileKind
import io.github.lighttable.exif.RawPairing
import io.github.lighttable.importer.ImportJudge.FileInfo
import io.github.lighttable.importer.ImportJudge.Shot
import io.github.lighttable.importer.sd.ImportSource
import io.github.lighttable.importer.sd.SdAccess
import io.github.lighttable.importer.sd.SdCard
import io.github.lighttable.importer.sd.SdFile
import io.github.lighttable.importer.sd.SdMeta
import io.github.lighttable.importer.sd.SdMetaStore
import io.github.lighttable.importer.sd.SourceScanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 取り込み元の読み取りの状態 */
sealed interface SourceState {
    /** SD がない */
    data object None : SourceState

    /** SD はあるが、まだフォルダを選んでもらっていない（選んだフォルダが読めなくなったときも） */
    data class NeedsAccess(val card: SdCard) : SourceState

    /** ファイルを集めている */
    data class Scanning(val source: ImportSource, val found: Int) : SourceState

    /** 読み取りに失敗した（カードを抜いた、読めないなど）。空の一覧とは分けて、読み直してもらう */
    data class Failed(val source: ImportSource) : SourceState

    /** ファイルが揃った。撮影情報（meta）はあとから順に増える */
    data class Ready(
        val source: ImportSource,
        val files: List<SdFile>,
        val meta: Map<Uri, SdMeta>,
        /** 撮影情報を読む対象の数（読み終えたら meta.size と同じ） */
        val metaTotal: Int,
        /** 読み直すたびに増やす。中身が同じでも、取込済の印を付け直すために一覧を作り直させる（StateFlow は同じ値を流さない） */
        val revision: Long = 0,
    ) : SourceState {
        val metaDone: Boolean get() = meta.size >= metaTotal

        /** ここまでに見つかった機種 */
        val cameraKeys: Set<String> by lazy { meta.values.mapNotNullTo(HashSet()) { it.cameraKey } }
    }
}

/** 接続中の SD カードの UUID。SD がないとき、任意のフォルダを読んでいるときは null */
val SourceState.cardId: String?
    get() = when (this) {
        SourceState.None -> null
        is SourceState.NeedsAccess -> card.uuid
        is SourceState.Scanning -> source.id.takeIf { source.isCard }
        is SourceState.Failed -> source.id.takeIf { source.isCard }
        is SourceState.Ready -> source.id.takeIf { source.isCard }
    }

/** 読んでいる（読もうとした）取り込み元。SD がない・フォルダを選ぶ前は null */
private val SourceState.source: ImportSource?
    get() = when (this) {
        SourceState.None, is SourceState.NeedsAccess -> null
        is SourceState.Scanning -> source
        is SourceState.Failed -> source
        is SourceState.Ready -> source
    }

/**
 * SD（または任意のフォルダ）の中身を読んで持っておく。インポート画面と、ライブラリの SD 通知カードで共有する。
 * カードを挿すと、権限があれば裏で読み始める。SD 側のファイルは読むだけ。
 */
class ImportSession(
    private val scope: CoroutineScope,
    private val access: SdAccess,
    private val scanner: SourceScanner,
    /** 接続中の SD カード（SdVolumeWatcher.cards） */
    sdCards: Flow<List<SdCard>>,
    /** 一度読んだ撮影情報を、アプリを終了しても覚えておく所。null なら覚えない（テスト） */
    private val metaStore: SdMetaStore? = null,
    /** 登録済みのカードが読めるかを、挿したときに確かめる回数（READ_RETRY_MS おき） */
    private val readTries: Int = READ_TRIES,
) {
    private val _state = MutableStateFlow<SourceState>(SourceState.None)
    val state: StateFlow<SourceState> = _state.asStateFlow()
    private var job: Job? = null
    /** job の入れ替えと状態の書き込みをそろえる（取り消した読み取りが、あとから古い状態を書かないように） */
    private val lock = Any()
    /** デバッグで選んだ任意のフォルダ。SD がなくても使う */
    private var folderSource: ImportSource? = null

    /**
     * 最後に出した一覧（Ready）。カードを抜いて状態を None にしても残し、同じ取り込み元を読み直すとき（同じカードの挿し直し）に、
     * 変わっていないファイルの撮影情報を使い回す（F-25）
     */
    private var lastReady: SourceState.Ready? = null

    /** 接続中の SD カード（読むフォルダを選び直すときに使う）。なければ null */
    @Volatile
    var card: SdCard? = null
        private set

    init {
        scope.launch {
            sdCards.map { it.firstOrNull() }.distinctUntilChanged().collect { card -> onCard(card) }
        }
    }

    private fun onCard(card: SdCard?) {
        this.card = card
        val current = _state.value.source
        when {
            card == null && folderSource != null -> Unit
            card == null -> stop(SourceState.None)
            current?.id == card.uuid -> Unit
            else -> access.sourceFor(card)?.let { start(it, waitFor = card) } ?: stop(SourceState.NeedsAccess(card))
        }
    }

    /** 読み取りをやめて、状態を置き換える */
    private fun stop(next: SourceState) = synchronized(lock) {
        job?.cancel()
        _state.value = next
    }

    /** フォルダ選びの結果。違うカードのフォルダなら false */
    fun onPicked(card: SdCard, tree: Uri): Boolean {
        val source = access.remember(card, tree) ?: return false
        start(source)
        return true
    }

    /** デバッグビルド：任意のフォルダを取り込み元にする */
    fun useFolder(tree: Uri) {
        val source = access.rememberFolder(tree)
        folderSource = source
        start(source)
    }

    /**
     * 読み直す（取り込みのあと・中止で取り消したあとに、取込済の印を付け直すため。読めなかったときの「読み直す」も）。
     * 一覧が出ていれば、出したまま読み直し、変わっていないファイルの撮影情報を使い回す。中身が同じでも一覧は出し直す。
     * 撮影情報を捨てて最初から読むと、読み終えるまで日付の区切りがファイルの更新日時でずれる
     */
    fun refresh() = synchronized(lock) {
        when (val s = _state.value) {
            is SourceState.Ready -> start(s.source, previous = s, force = true)
            is SourceState.Failed -> start(s.source)
            else -> Unit
        }
    }

    /**
     * 一覧を出したまま、裏で読み直す（インポートやライブラリの画面に戻ったとき。ほかのアプリで SD の写真を消したり足したりしていることがある）。
     * 読み込み中の表示には戻さず、中身が変わっていたときだけ一覧を差し替える。撮影情報は、変わっていないファイルの分を使い回す。
     * 読み取りの途中（最初の走査や撮影情報の読み取り）なら何もしない。
     * フォルダ選びの画面のままなら、覚えているフォルダが読めるようになっていないかを確かめ、読めれば一覧に戻す（K-19）
     */
    fun recheck() = synchronized(lock) {
        if (job?.isActive == true) return@synchronized
        when (val s = _state.value) {
            is SourceState.Ready -> start(s.source, previous = s)
            is SourceState.NeedsAccess -> retryAccess(s.card)
            else -> Unit
        }
    }

    /** 覚えているフォルダが読めれば、読み始める。読めなければ、フォルダ選びの画面のまま */
    private fun retryAccess(card: SdCard) {
        job = scope.launch(Dispatchers.IO) {
            val source = access.sourceFor(card)?.takeIf(access::canRead) ?: return@launch
            synchronized(lock) { if (isActive) start(source) }
        }
    }

    /**
     * previous があれば、静かに読み直す（recheck・refresh）。force なら、中身が同じでも一覧を出し直す（refresh）。
     * previous がなくても、前に同じ取り込み元の一覧を出していれば（同じカードの挿し直し）、読み込み中の表示から始めて、
     * 変わっていないファイルの撮影情報はそのまま使う。読み直すと、読み終えるまで並びが更新日時で変わり、
     * 一覧のスクロールの位置が別の写真を指してしまうため（F-25）。
     * waitFor があれば（カードを挿したとき）、読めるようになるまで少し待ってから走査し、読めないままならフォルダを選んでもらう（K-19）
     */
    private fun start(
        source: ImportSource,
        previous: SourceState.Ready? = null,
        force: Boolean = false,
        waitFor: SdCard? = null,
    ) = synchronized(lock) {
        job?.cancel()
        val quiet = previous != null
        val base = previous ?: lastReady?.takeIf { it.source.id == source.id }
        job = scope.launch(Dispatchers.IO) {
            // 走査と撮影情報の読み取りは止められない処理なので、取り消されたあと（カードを抜いたあとなど）は状態を書かない。
            // 書くと、抜いたあとも読み込み中のカードに戻ってしまう
            val publish: (SourceState) -> Unit = { s ->
                synchronized(lock) {
                    if (isActive) {
                        _state.value = s
                        if (s is SourceState.Ready) lastReady = s
                    }
                }
            }
            if (!quiet) publish(SourceState.Scanning(source, 0))
            if (waitFor != null && !awaitReadable(source)) {
                publish(SourceState.NeedsAccess(waitFor))
                return@launch
            }
            // 読めなかったときは、0 枚の一覧（Ready）ではなく Failed にする（SPEC 11 章「SD が読めないときの表示」）
            val files = runCatching { scanner.scan(source.tree) { if (!quiet) publish(SourceState.Scanning(source, it)) } }
                .onFailure { Log.w(TAG, "SD の走査に失敗", it) }
                .getOrElse {
                    publish(SourceState.Failed(source))
                    return@launch
                }
            ensureActive()
            if (previous != null && files == previous.files && !force) return@launch
            val revision = (base?.revision ?: 0) + 1
            val targets = metaTargets(files)
            // 読み直しでは、前と同じファイル（場所・大きさ・更新日時が同じ）の撮影情報をそのまま使う
            val known = base?.files.orEmpty().associateBy { it.uri }
            val meta = HashMap<Uri, SdMeta>()
            if (base != null) {
                // 挿し直したとき（previous なし）は、何も読めなかった分を読み直す。カードを抜いてから知らせが届くまでに読もうとした写真は、
                // 読めずに空になっていて、使い回すと機種も日時も分からないままになる
                targets.forEach { f ->
                    if (known[f.uri] == f) base.meta[f.uri]?.takeIf { quiet || it != SdMeta.EMPTY }?.let { meta[f.uri] = it }
                }
            } else {
                // 起動して初めて読むカードは、前に覚えた撮影情報を使い、増えた写真だけを読む
                val stored = metaStore?.load(source.id).orEmpty()
                targets.forEach { f -> stored[SdMetaStore.Key(f.uri.toString(), f.sizeBytes, f.lastModified)]?.let { meta[f.uri] = it } }
            }
            publish(SourceState.Ready(source, files, HashMap(meta), targets.size, revision))
            // 新しい写真から読む（一覧の上に並ぶ写真と、最近使った機種が先に分かるように）
            val todo = targets.filter { it.uri !in meta }.sortedByDescending { it.lastModified }
            // 途中でアプリが終わっても読んだ分が残るように、読み終えたときのほか、区切りごとにも覚える
            val remember = { metaStore?.save(source.id, targets.mapNotNull { f -> meta[f.uri]?.let { f to it } }.toMap()) }
            todo.forEachIndexed { i, f ->
                ensureActive()
                meta[f.uri] = scanner.readMeta(f)
                if (i % META_BATCH == META_BATCH - 1 || i == todo.lastIndex) {
                    publish(SourceState.Ready(source, files, HashMap(meta), targets.size, revision))
                }
                if (i == todo.lastIndex || i % META_SAVE == META_SAVE - 1) {
                    ensureActive()
                    remember()
                }
            }
        }
    }

    /**
     * 読めるようになるまで、短い間隔で確かめる。readTries 回とも読めなければ false。
     * 時間でなく回数で区切るのは、端末が重いと 1 回の問い合わせに数秒かかり、確かめ直さないまま時間切れになるため。
     * カードを挿した知らせは、端末の側（SAF の提供元）の用意が済む前に届くことがあり、1 回で決めると、登録が残っていてもフォルダ選びに戻る
     */
    private suspend fun awaitReadable(source: ImportSource): Boolean {
        repeat(readTries) { i ->
            if (i > 0) delay(READ_RETRY_MS)
            if (access.canRead(source)) return true
        }
        return false
    }

    /** 撮影情報を読むファイル：組の代表（JPG など）、RAW だけの写真、動画。組の RAW は代表の値を使う */
    private fun metaTargets(files: List<SdFile>): List<SdFile> {
        val pairs = RawPairing.pair(files.map { RawPairing.Item(it.uri, it.name, it.kind, it.folder) })
        return files.filter { pairs.getValue(it.uri).isPrimary }
    }

    private companion object {
        const val TAG = "LtImport"
        const val META_BATCH = 20
        /** 読んだ撮影情報を覚える区切り（枚数） */
        const val META_SAVE = 200
        /** 200 ミリ秒おきに 25 回で、約 5 秒 */
        const val READ_TRIES = 25
        const val READ_RETRY_MS = 200L
    }
}

/** 取り込み元の写真を、取込済の判定までした一覧 */
data class ImportCatalog(
    val source: ImportSource,
    val shots: List<Shot<SdFile>>,
    /** 写真（代表のファイル）ごとの撮影日時。読めなければファイルの更新日時 */
    val takenAt: Map<SdFile, Long>,
    val durations: Map<SdFile, Long>,
    /**
     * 機種。カードの全体ではいちばん多い機種、画面に出す一覧（ImportViewModel.catalog）では絞っている機種
     * （2 つ以上の機種を全部並べていれば null）。Exif がなければ null
     */
    val cameraKey: String?,
    /** 取り込み先のアルバムごとの、すでにあるファイル名（同じ名前の判定に使う） */
    val existingNames: Map<Long, Set<String>>,
    val metaDone: Boolean,
    /** カードにある機種（最近使った順＝いちばん新しい写真の順）。2 つ以上なら、インポートで機種を切り替える（SPEC 4.2） */
    val cameras: List<String> = emptyList(),
    /** 写真（代表のファイル）ごとの機種。分からなければ入っていない */
    val shotCameras: Map<SdFile, String> = emptyMap(),
    /** 取込済・同じ名前を判定した取り込み先。いまの取り込み先と違えば、作り直すまで取り込まない（F-1） */
    val dest: ImportDest = ImportDest.One(null),
    /** 作ったときの取り込み元の読み直しの番号（SourceState.Ready.revision）。違えば、作り直すまで取り込まない（F-20） */
    val revision: Long = 0,
    /** 写真（代表のファイル）ごとの、Exif の時計の日時（SdMeta.takenClock）。読めなければ入っていない（G-18） */
    val takenClock: Map<SdFile, Long> = emptyMap(),
    /** 撮影情報をまだ読んでいない写真（代表のファイル）。機種が分からないので、機種で絞った一覧には出さず、取り込みも待つ */
    val unread: Set<SdFile> = emptySet(),
) {
    /** 絞っている機種。機種が 1 つのカードと、全部の機種を並べているときは null（画面に出す一覧で使う） */
    val chosenCamera: String? get() = cameraKey.takeIf { cameras.size > 1 }

    /** 2 つ以上の機種の写真を、全部並べているか（画面に出す一覧で使う） */
    val allCameras: Boolean get() = cameras.size > 1 && cameraKey == null

    /** 取り込み方（RAW+JPG の扱い）に合わせて、写真の取込済を決め直した一覧（ImportPlanner.withMode。SPEC 4.2） */
    fun withMode(mode: RawJpgMode): ImportCatalog = copy(shots = shots.map { ImportPlanner.withMode(it, mode) { f -> f.name } })

    /**
     * 機種で絞った一覧。機種の分からない写真（Exif のない動画など）は、どの機種にも出す
     * （取り込めば取込済になるので、二重には取り込まれない）。撮影情報をまだ読んでいない写真は、読んでから出す。機種が 1 つ以下なら、そのまま。
     * 機種が 2 つ以上で camera が null（機種を選んでいない）なら、全部の写真を並べ、cameraKey を null にする（2026-12-31 に利用者が決めた）
     */
    fun forCamera(camera: String?): ImportCatalog = when {
        cameras.size < 2 -> this
        camera == null -> copy(cameraKey = null)
        else -> copy(shots = shots.filter { s -> shotCameras[s.primary].let { it == camera || (it == null && s.primary !in unread) } }, cameraKey = camera)
    }
}

/** SD の一覧と DB（取り込みの記録、取り込み先の既存ファイル）から ImportCatalog を作る */
class ImportCatalogBuilder(private val db: LtDatabase, private val resolver: ContentResolver) {

    suspend fun build(ready: SourceState.Ready, destAlbumId: Long?): ImportCatalog = build(ready, ImportDest.One(destAlbumId))

    suspend fun build(ready: SourceState.Ready, dest: ImportDest): ImportCatalog = withContext(Dispatchers.Default) {
        val files = ready.files
        val pairs = RawPairing.pair(files.map { RawPairing.Item(it, it.name, it.kind, it.folder) })
        // 組の全員に、代表の撮影日時を使う（RAW の Exif を読まずに済ませる）
        val shotTime = HashMap<SdFile, Long>()
        files.forEach { f ->
            val primary = pairs.getValue(f).members.first { pairs.getValue(it).isPrimary }
            shotTime[f] = ready.meta[primary.uri]?.takenAt ?: primary.lastModified
        }
        // 取り込みの記録は、取り込んだ写真がまだあるものだけ使う（ほかのアプリで消したら、もう一度取り込める）
        val history = withContext(Dispatchers.IO) {
            val all = files.map { it.name }.distinct().chunked(500).flatMap { db.imports().historyFor(it) }
            val alive = existing(all.mapNotNull { it.destMediaStoreId })
            all.filter { h -> h.destMediaStoreId.let { it == null || alive == null || it in alive } }
        }.map { FileInfo(it.fileName, it.sizeBytes, it.takenAt, folder = it.sourcePath.substringBeforeLast('/', "")) }
        // 撮影日時は読めたものだけで比べる（読む前は名前とサイズだけ）。記録が更新日時を持っていることもあるので、それも渡す
        val primaryOf = files.associateWith { f -> pairs.getValue(f).members.first { pairs.getValue(it).isPrimary } }
        val info = { f: SdFile -> primaryOf.getValue(f).let { p -> FileInfo(f.name, f.sizeBytes, ready.meta[p.uri]?.takenAt, p.lastModified, f.folder) } }
        // 取り込み先は機種ごとに違うことがあるので、ファイルごとに、その機種の取り込み先と照らす（組の全員に、代表の機種を使う）
        val albumOf = files.associateWith { f -> dest.albumFor(ready.meta[primaryOf.getValue(f).uri]?.cameraKey) }
        val present = albumOf.values.filterNotNull().distinct().associateWith { withContext(Dispatchers.IO) { db.photos().presentInAlbum(it) } }
        val known = albumOf.values.distinct().associateWith { album ->
            ImportJudge.Known(history, present[album].orEmpty().map { FileInfo(it.fileName, it.sizeBytes, exifTakenAt(it)) })
        }
        val shots = ImportJudge.judge(files, info) { known.getValue(albumOf[it]) }
            .sortedByDescending { shotTime[it.primary] }
        val shotCameras = shots.mapNotNull { s -> ready.meta[s.primary.uri]?.cameraKey?.let { s.primary to it } }.toMap()
        // 最近使った順（2026-12-31 に利用者が決めた。前は写真の多い順）。新しい写真から読むので、読み込み中に見つかった機種は右に増えていく
        val cameras = shots.mapNotNull { shotCameras[it.primary] }.distinct()
        val camera = shotCameras.values.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        ImportCatalog(
            source = ready.source,
            shots = shots,
            takenAt = shots.associate { it.primary to shotTime.getValue(it.primary) },
            durations = files.filter { it.kind == FileKind.VIDEO }.mapNotNull { f -> ready.meta[f.uri]?.durationMs?.let { f to it } }.toMap(),
            cameraKey = camera,
            existingNames = present.mapValues { (_, photos) -> photos.map { it.fileName }.toSet() },
            metaDone = ready.metaDone,
            cameras = cameras,
            shotCameras = shotCameras,
            dest = dest,
            revision = ready.revision,
            takenClock = shots.mapNotNull { s -> ready.meta[s.primary.uri]?.takenClock?.let { s.primary to it } }.toMap(),
            unread = shots.map { it.primary }.filterTo(HashSet()) { it.uri !in ready.meta },
        )
    }

    /**
     * 取り込み先のファイルの、Exif から読んだ撮影日時。まだ読んでいない・読めなかったときは null（名前とサイズだけで比べる）。
     * MediaStore の撮影日時はずれることがあるので使わない。圧縮なしの RAW はどれも同じ大きさなので、番号が一周すると、
     * 名前とサイズだけでは別の写真を取込済とみなしてしまう（K-1）
     */
    private fun exifTakenAt(p: PhotoEntity): Long? = p.takenAt.takeIf { p.exifVersion > 0 && p.takenClock != null }

    /** MediaStore にまだある（ごみ箱にも入っていない）ID。読めなければ null（すべてあるものとする） */
    private fun existing(ids: List<Long>): Set<Long>? {
        if (ids.isEmpty()) return emptySet()
        return runCatching {
            val out = HashSet<Long>()
            ids.distinct().chunked(500).forEach { chunk ->
                resolver.query(
                    MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL),
                    arrayOf(MediaStore.MediaColumns._ID),
                    "${MediaStore.MediaColumns._ID} IN (${chunk.joinToString(",")})",
                    null, null,
                )?.use { c -> while (c.moveToNext()) out += c.getLong(0) } ?: return null
            }
            out
        }.getOrNull()
    }
}
