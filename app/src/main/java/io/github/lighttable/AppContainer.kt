package io.github.lighttable

import android.content.Context
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.media.IndexScheduler
import io.github.lighttable.data.media.MediaIndexer
import io.github.lighttable.data.media.MediaPermission
import io.github.lighttable.data.media.MediaStoreSource
import io.github.lighttable.data.media.ShotLinker
import io.github.lighttable.data.repo.AlbumRepository
import io.github.lighttable.data.repo.CameraRepository
import io.github.lighttable.data.repo.DestinationRepository
import io.github.lighttable.data.repo.PhotoRepository
import io.github.lighttable.data.repo.SettingsRepository
import io.github.lighttable.data.repo.TagRepository
import io.github.lighttable.edit.PhotoEditor
import io.github.lighttable.exif.ExifReader
import io.github.lighttable.geo.GeoJournal
import io.github.lighttable.geo.GeoResume
import io.github.lighttable.geo.GeoTasks
import io.github.lighttable.geo.GeoWriter
import io.github.lighttable.geo.PlaceNamer
import io.github.lighttable.geo.TimelineLoader
import io.github.lighttable.importer.ImportCatalogBuilder
import io.github.lighttable.importer.ImportProcess
import io.github.lighttable.importer.ImportRunner
import io.github.lighttable.importer.ImportSession
import io.github.lighttable.importer.ImportTagsLater
import io.github.lighttable.importer.MediaStoreCopier
import io.github.lighttable.importer.sd.SdAccess
import io.github.lighttable.importer.sd.SdConnectNotifier
import io.github.lighttable.importer.sd.SdMetaStore
import io.github.lighttable.importer.sd.SdScanner
import io.github.lighttable.importer.sd.SdVolumeWatcher
import io.github.lighttable.manage.PhotoMover
import io.github.lighttable.manage.TaskNotifications
import io.github.lighttable.widget.WidgetStore
import io.github.lighttable.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/** アプリ全体で 1 つだけ持つ部品（DB、リポジトリなど）をここで作る */
class AppContainer(context: Context) {
    /** アプリが生きている間ずっと動く処理（索引の更新など） */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 画面が見えているか（MainActivity の onStart〜onStop）。見えているあいだは SD の接続を通知しない */
    @Volatile var appVisible = false

    val packageName: String = context.packageName

    val db: LtDatabase = LtDatabase.build(context)
    val mediaSource = MediaStoreSource(context)
    val settings = SettingsRepository(context)
    /** 別のフォルダにある同じショットの写真を束ねる（SPEC 3.4）。索引とアルバムの登録で分け合う（同時に走らないように） */
    val shotLinker = ShotLinker(db)
    val indexer = MediaIndexer(db, mediaSource, ExifReader(context.contentResolver) { MediaPermission.canReadLocation(context) }, settings.locationReadMark, shotLinker, access = { MediaPermission.access(context) })
    /** 写真の許可が一部のあいだに取り込んで、まだ付けられていないタグ（SPEC 4.2） */
    private val importTagsLater = ImportTagsLater(File(context.noBackupFilesDir, "import-tags-later.txt"))
    /**
     * 索引の更新のあと、許可が一部のあいだに取り込んだ写真にタグを付け、
     * ロゴを出しているウィジェットを選び直す（写真の許可が戻った、空のアルバムに取り込んだ。SPEC 4.5）
     */
    val indexScheduler = IndexScheduler(context, indexer, appScope) {
        importProcess().addLeftTags()
        WidgetUpdater.refreshLogos(context)
    }

    val albums = AlbumRepository(db, mediaSource, indexScheduler, shotLinker)
    val photos = PhotoRepository(db, shotLinker)
    val tags = TagRepository(db)
    val cameras = CameraRepository(db)
    val destinations = DestinationRepository(db)
    val sdCards = SdVolumeWatcher(context)
    val sdAccess = SdAccess(context)
    val sdNotifier = SdConnectNotifier(context)
    val importSession = ImportSession(appScope, sdAccess, SdScanner(context.contentResolver), sdCards.cards, SdMetaStore(File(context.cacheDir, "sd-meta")))
    val importCatalog = ImportCatalogBuilder(db, context.contentResolver)
    val importRunner: ImportRunner = ImportRunner(context, db) { importProcess().revert(it) }
    private val resolver = context.contentResolver

    /** 取り込みの仕事の中身。ワーカー（ImportWorker）と、ワーカーが動いていない仕事の中止（ImportRunner.cancel）で使う */
    fun importProcess() = ImportProcess(
        db = db,
        copier = MediaStoreCopier(resolver, packageName),
        indexer = indexer,
        tags = tags,
        destinations = destinations,
        onFinished = { importSession.refresh() },
        cancelledByUser = { importRunner.cancelledByUser(it) },
        tagsLater = importTagsLater,
    )

    val editor = PhotoEditor(context, db, indexer)
    val mover = PhotoMover(context, db, indexer, exports = editor::exportsElsewhere)
    val timelines = TimelineLoader(context.contentResolver)
    /** 位置を書く前の元の退避は、端末ごとのもの（写真の URI）なので、バックアップに入らない所に置く（棚卸し E-1） */
    val geoWriter = GeoWriter(context.contentResolver, GeoJournal(File(context.noBackupFilesDir, "geo-journal")))
    val placeNamer = PlaceNamer(context)
    /** アルバムに移す・位置を付けるの進み具合の通知（G-2・E-1） */
    val taskNotifications = TaskNotifications(context, appScope)
    /** 位置を書く前面の仕事（E-1） */
    val geoTasks = GeoTasks(context)

    /** 書く許可がなくて位置を書けなかった写真（E-19）。ライブラリのお知らせから続ける */
    val geoResume = GeoResume(File(context.noBackupFilesDir, "geo-resume.txt"))
    val widgets = WidgetStore(context)
}
