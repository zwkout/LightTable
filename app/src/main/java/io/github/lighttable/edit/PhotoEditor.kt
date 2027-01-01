package io.github.lighttable.edit

import android.app.ActivityManager
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import io.github.lighttable.data.db.EditRecipeEntity
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.data.media.MediaIndexer
import io.github.lighttable.data.media.MediaPermission
import io.github.lighttable.data.media.MediaStoreSource
import io.github.lighttable.data.repo.registerFolder
import io.github.lighttable.exif.FileKind
import io.github.lighttable.exif.RawPairing
import io.github.lighttable.image.RawPicture
import io.github.lighttable.image.decodeRawUpright
import io.github.lighttable.image.rawPicture
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.time.ZoneId
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 写真の編集の書き出し（SPEC 4.3.3）。元のファイルは書き換えない。
 * 1. 元のファイルから、切り抜きに要る範囲だけを読む（BitmapRegionDecoder）。RAW は画面と同じ絵（埋め込みのプレビュー、
 *    小さすぎれば RAW そのもの。[rawPicture]。C-3）
 * 2. 回転・切り抜きを 1 回で描き、JPEG（品質 100）にする。画素数は元のまま。メモリが足りないときだけ 1/2 ずつ縮めて読む
 * 3. Exif を元から写し、向きを正立に、画素数を書き出しの値にする
 * 4. 元と同じフォルダに `元の名前_edit.JPG` として入れる。もう一度編集したときは、前の書き出しを置き換える
 *    （アプリが作ったファイルだけ。置き換えられなければ `_edit2` … を作る）。
 *    元が DCIM・Pictures の外なら、Pictures の同じ名前のフォルダに入れ、そのフォルダを登録する（EditDestination。C-6）
 * 5. 編集の設定を残し、索引を更新する。書き出しは元の写真と組になり、表紙になる（RawPairing）
 */
class PhotoEditor(
    private val context: Context,
    private val db: LtDatabase,
    private val indexer: MediaIndexer,
    private val now: () -> Long = System::currentTimeMillis,
    /** 書き出しの DateTime を書くタイムゾーン（C-5） */
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val resolver: ContentResolver get() = context.contentResolver

    /**
     * 編集する写真。
     * @param shown ビューアで見ている写真（組の代表）
     * @param source 書き出しの元。編集の書き出しを見ているときは、その元の写真
     * @param replace もう一度編集するときに置き換える書き出し
     * @param recipe 前回の編集の設定
     */
    data class Target(val shown: PhotoEntity, val source: PhotoEntity, val replace: PhotoEntity?, val recipe: EditRecipeEntity?)

    suspend fun target(photoId: Long): Target? = withContext(Dispatchers.IO) {
        val shown = db.photos().get(photoId) ?: return@withContext null
        if (shown.mediaKind != MediaKind.Image) return@withContext null
        if (RawPairing.editNumber(shown.fileName) != null) {
            val recipe = db.editRecipes().get(shown.mediaStoreId)
            val source = recipe?.let { sourceOf(shown, it) }
            if (recipe != null && source != null) return@withContext Target(shown, source, shown, recipe)
        } else {
            // DCIM・Pictures の外の写真は、書き出しが別のアルバムにあり、元のアルバムでは元の写真が出る。
            // 元の写真から開いても、前回の設定で開いて同じ書き出しを置き換える（C-6）
            exportElsewhere(shown)?.let { (export, recipe) -> return@withContext Target(shown, shown, export, recipe) }
        }
        // 前回の設定がない書き出し（ほかの端末で作ったものなど）は、その書き出しを元にして新しく書き出す
        Target(shown, shown, null, null)
    }

    /**
     * 書き出し edit の元の写真。同じフォルダの組か、元が DCIM・Pictures の外なら、元のフォルダの書き出し先（Pictures の同じ名前のフォルダ）に
     * edit があるときの元（C-6）。見つからなければ null
     */
    private suspend fun sourceOf(edit: PhotoEntity, recipe: EditRecipeEntity): PhotoEntity? {
        edit.pairKey?.let { k ->
            db.photos().pairMembers(k).firstOrNull { it.mediaStoreId == recipe.sourceMediaStoreId && it.missingSince == null }?.let { return it }
        }
        val source = db.photos().byMediaStoreIds(listOf(recipe.sourceMediaStoreId)).firstOrNull { it.missingSince == null } ?: return null
        if (source.albumId == edit.albumId || !EditNaming.pairsWith(edit.fileName, source.fileName)) return null
        val from = db.albums().get(source.albumId) ?: return null
        val to = db.albums().get(edit.albumId) ?: return null
        return source.takeIf { EditDestination.folderFor(from.relativePath).equals(to.relativePath, ignoreCase = true) }
    }

    /**
     * 元の写真 source が DCIM・Pictures の外にあるとき、Pictures の同じ名前のフォルダにある、いちばん新しく保存した書き出しとその設定（C-6）。
     * なければ null
     */
    private suspend fun exportElsewhere(source: PhotoEntity): Pair<PhotoEntity, EditRecipeEntity>? =
        exportsOf(source).maxByOrNull { it.second.savedAt }

    /** 元の写真 source が DCIM・Pictures の外にあるとき、Pictures の同じ名前のフォルダにある、source から作った書き出しとその設定 */
    private suspend fun exportsOf(source: PhotoEntity): List<Pair<PhotoEntity, EditRecipeEntity>> {
        val from = db.albums().get(source.albumId) ?: return emptyList()
        val folder = EditDestination.folderFor(from.relativePath)
        if (folder.equals(from.relativePath, ignoreCase = true)) return emptyList()
        val recipes = db.editRecipes().touching(listOf(source.mediaStoreId)).filter { it.sourceMediaStoreId == source.mediaStoreId }
        if (recipes.isEmpty()) return emptyList()
        val exports = db.photos().byMediaStoreIds(recipes.map { it.editMediaStoreId }).filter { it.missingSince == null }
        return recipes.mapNotNull { r ->
            exports.firstOrNull { it.mediaStoreId == r.editMediaStoreId && EditNaming.pairsWith(it.fileName, source.fileName) && db.albums().get(it.albumId)?.relativePath.equals(folder, ignoreCase = true) }
                ?.let { it to r }
        }
    }

    /**
     * DCIM・Pictures の外のアルバムの写真 photo（組の代表）の、Pictures の同じ名前のフォルダにある編集の書き出し。新しく保存した順。
     * ビューアの版に出す（2026-12-03。C-6）。外のアルバムでなければ空
     */
    suspend fun exportsElsewhere(photo: PhotoEntity): List<PhotoEntity> = withContext(Dispatchers.IO) {
        val members = photo.pairKey?.let { k -> db.photos().pairMembers(k) } ?: listOf(photo)
        // 登録を解除したアルバムの書き出しは出さない（ショットと同じ）
        members.flatMap { exportsOf(it) }.distinctBy { it.first.id }.filter { db.albums().get(it.first.albumId)?.isRegistered == true }
            .sortedByDescending { it.second.savedAt }.map { it.first }
    }

    /**
     * 写真 photo（組の代表）のファイル。削除・移すの対象。組（RAW+JPG と編集の書き出し）の今あるファイルに、DCIM・Pictures の外のアルバムでは
     * Pictures の同じ名前のフォルダにある編集の書き出しを足す。DCIM のアルバムで書き出しが組に入るのと同じ扱い（2026-12-03 に利用者が決めた。
     * SPEC 4.3.2・4.3.5）
     */
    suspend fun files(photo: PhotoEntity): List<PhotoEntity> = withContext(Dispatchers.IO) {
        val members = (photo.pairKey?.let { k -> db.photos().pairMembers(k) } ?: listOf(photo)).filter { it.missingSince == null }.ifEmpty { listOf(photo) }
        members + exportsElsewhere(photo).filter { e -> members.none { it.id == e.id } }
    }

    /**
     * 共有で渡す写真。DCIM・Pictures の外のアルバムで Pictures に編集の書き出しがあれば、いちばん新しく保存した書き出し
     * （DCIM のアルバムで組の代表＝編集済みを渡すのと同じ。2026-12-03 に利用者が決めた。SPEC 4.3.4）。なければ photo
     */
    suspend fun shareTarget(photo: PhotoEntity): PhotoEntity = exportsElsewhere(photo).firstOrNull() ?: photo

    /** 編集の書き出し exportPhotoId の元の写真を、candidates（ビューアの一覧）から探す。組のほかのファイルが元でもよい */
    suspend fun sourceOfExport(exportPhotoId: Long, candidates: List<PhotoEntity>): PhotoEntity? = withContext(Dispatchers.IO) {
        val export = db.photos().get(exportPhotoId) ?: return@withContext null
        val source = db.editRecipes().get(export.mediaStoreId)?.sourceMediaStoreId ?: return@withContext null
        candidates.firstOrNull { it.mediaStoreId == source }
            ?: db.photos().byMediaStoreIds(listOf(source)).firstOrNull()?.pairKey?.let { k -> candidates.firstOrNull { it.pairKey == k } }
    }

    /** 書き出して、表示する写真（組の代表）の id を返す */
    suspend fun save(target: Target, state: EditState): Long = withContext(Dispatchers.IO) {
        val album = db.albums().get(target.source.albumId) ?: throw IOException("アルバムが見つからない")
        val sourceUri = MediaStoreSource.contentUri(target.source.mediaKind, target.source.mediaStoreId)
        val tmp = File.createTempFile("edit", ".jpg", context.cacheDir)
        try {
            val (w, h) = render(sourceUri, target.source.fileKind, state, tmp)
            copyExif(sourceUri, tmp, w, h, sourceSavedAt = db.editRecipes().get(target.source.mediaStoreId)?.savedAt)
            // DCIM・Pictures の外のフォルダには書き出せないので、Pictures の同じ名前のフォルダに書き出す（C-6）
            val folder = EditDestination.folderFor(album.relativePath)
            val id = write(tmp, target, folder)
            // ここから先は、書き出しができたあと。失敗しても保存の失敗にしない（もう一度保存すると _edit2 が増えてしまう。C-1）
            // 書き出し先のフォルダを登録しないと、索引に載らず書き出しが見えない。登録に失敗しても、編集の設定は残す
            if (!folder.equals(album.relativePath, ignoreCase = true)) {
                try {
                    // 大文字と小文字だけが違うフォルダがすでにあれば、MediaStore はそこに入れる。実際に入った綴りで登録する（C-17）
                    registerFolder(db, folderOf(id) ?: folder, now(), spellingFromDevice = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "書き出し先のフォルダを登録できない：$folder", e)
                }
            }
            try {
                afterWrite(id, target, state)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "書き出したあとの索引の更新に失敗", e)
            }
            val row = db.photos().byMediaStoreIds(listOf(id)).firstOrNull() ?: return@withContext target.shown.id
            if (row.isPairPrimary) row.id else row.pairKey?.let { k -> db.photos().pairMembers(k).firstOrNull { it.isPairPrimary && it.missingSince == null }?.id } ?: row.id
        } finally {
            tmp.delete()
        }
    }

    /**
     * 索引を更新し、編集の設定を残す。設定は索引の更新のあとに書く：更新で新しい書き出しが、名前・大きさの同じ消えた前の行
     * （登録を解除して置き直した写真の前の書き出しなど）に付け直されると、前の行の設定がこの書き出しに移ってくるので、
     * いま保存した設定で上書きする（C-18）。索引の更新に失敗しても、設定は残してから失敗を伝える（C-1）
     */
    private suspend fun afterWrite(id: Long, target: Target, state: EditState) {
        val failed = try {
            indexer.sync()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e
        }
        db.editRecipes().put(
            EditRecipeEntity(
                editMediaStoreId = id,
                sourceMediaStoreId = target.source.mediaStoreId,
                quarterTurns = state.quarterTurns,
                angle = state.angle,
                cropLeft = state.crop.left,
                cropTop = state.crop.top,
                cropRight = state.crop.right,
                cropBottom = state.crop.bottom,
                ratio = state.ratio.takeIf { it != EditRatio.Free }?.name,
                savedAt = now(),
            ),
        )
        failed?.let { throw it }
        // 設定ができたので、組を決め直す（索引の更新のときは設定がなく、同じ名前の PNG と JPG のどちらの書き出しか分からない。K-5）
        indexer.repairPairsOf(id)
        // 新しい書き出しの Exif だけを読む（位置のない写真ぜんぶを読み直し終えるまで、保存を待たせない。C-7）。
        // 設定を残す前に裏の索引が読んでいても、保存した時刻を撮影日時にしないよう読み直す（K-6）
        indexer.readExifOf(listOf(id), reread = true)
    }

    /** 回転・切り抜きして JPEG を書く。書いた画素数を返す */
    private fun render(uri: Uri, kind: FileKind, state: EditState, out: File): Pair<Int, Int> {
        // RAW は画面と同じ絵から（プレビューが小さすぎれば RAW そのもの。向きは RAW の IFD0。C-3）
        val raw = if (kind == FileKind.RAW) rawPicture(resolver, uri) else null
        if (raw is RawPicture.Whole) return renderWhole(uri, raw, state, out)
        val (decoder, stored) = openDecoder(uri, raw as RawPicture.Preview?)
        val exifRotation = stored.rotation
        try {
            val rw = decoder.width
            val rh = decoder.height
            val uprightHeight = if (exifRotation % 180 == 0) rh else rw
            val (ow, oh) = EditGeometry.outputSize(state, uprightHeight)
            val r = EditGeometry.sourceRegion(state, rw, rh, exifRotation, stored.flipped)
            // ビットマップを確保できなければ、1/2 に縮めて読み直す（C-9）
            return halveOnOutOfMemory(EditGeometry.sampleSize(r[2] - r[0], r[3] - r[1], ow, oh, bitmapBudget())) { s ->
                val read = decoder.decodeRegion(Rect(r[0], r[1], r[2], r[3]), BitmapFactory.Options().apply { inSampleSize = s })
                    ?: throw IOException("写真を読めない")
                draw(read, rw, rh, r, ow, oh, s, state, exifRotation, stored.flipped, uprightHeight, out)
            }
        } finally {
            decoder.recycle()
        }
    }

    /**
     * プレビューが小さすぎる RAW は、画面と同じく RAW そのものを読んで書き出す（C-3。CLAUDE.md 方針 6）。
     * 一部だけを読む口がないので、全体を正立させて 1/s に読み、そこから切り抜く
     */
    private fun renderWhole(uri: Uri, picture: RawPicture.Whole, state: EditState, out: File): Pair<Int, Int> {
        val w = picture.width
        val h = picture.height
        val (ow, oh) = EditGeometry.outputSize(state, h)
        return halveOnOutOfMemory(EditGeometry.sampleSize(w, h, ow, oh, bitmapBudget())) { s ->
            draw(decodeRawUpright(resolver, uri, picture, s), w, h, intArrayOf(0, 0, w, h), ow, oh, s, state, 0, false, h, out)
        }
    }

    /**
     * 元のファイル（幅 rw・高さ rh）の範囲 r を 1/s に縮めて読んだ絵 read を、回転・切り抜きして JPEG を書く。書いた画素数を返す。
     * read は描いたら放す
     */
    private fun draw(
        read: Bitmap, rw: Int, rh: Int, r: IntArray, ow: Int, oh: Int, s: Int,
        state: EditState, exifRotation: Int, flipped: Boolean, uprightHeight: Int, out: File,
    ): Pair<Int, Int> {
        var region: Bitmap? = read
        var output: Bitmap? = null
        try {
            val w = max(1, ow / s)
            val h = max(1, oh / s)
            val drawn = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888, true, read.colorSpace ?: android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
            output = drawn
            // 読んだ範囲の点 → 元のファイルの点（中心が原点）→ （反転していれば）左右を反転 → 回す → 枠の左上が原点 → 縮めた大きさへ
            val t = EditGeometry.cropTransform(
                state, EditGeometry.totalRotation(state, exifRotation), flipped,
                originX = r[0] - rw / 2f, originY = r[1] - rh / 2f,
                srcScale = s.toFloat(), unit = uprightHeight.toFloat(), outScale = 1f / s,
            )
            val m = Matrix().apply {
                setValues(t.values())
                // 端の 1 ピクセルが半透明（JPEG で黒い線）にならないよう、ほんの少しだけ大きく描く
                postScale(1f + 2f / w, 1f + 2f / h, w / 2f, h / 2f)
            }
            Canvas(drawn).drawBitmap(read, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            read.recycle()
            region = null
            out.outputStream().use { if (!drawn.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it)) throw IOException("JPEG に書けない") }
            return w to h
        } finally {
            // 確保できなかったときも、読み直す前に放す
            region?.recycle()
            output?.recycle()
        }
    }

    /**
     * 書き出しに使ってよいビットマップのメモリ（バイト）。端末の空きメモリの 1/4、上限 1GB。
     * ビットマップの画素は Java のヒープの外（Android 8 以降）に取られるので、ヒープの上限ではなく端末の空きで決める。
     * ヒープの上限（エミュレータで約 200MB）で決めると、2400 万画素の写真が 1/2 に縮んでしまった
     */
    private fun bitmapBudget(): Long {
        val info = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        return (info.availMem / 4).coerceAtMost(1L shl 30)
    }

    /** 保存された向き（Exif）。正立させるには、反転していれば先に左右を反転し、rotation（度、時計回り）だけ回す */
    private data class StoredOrientation(val rotation: Int, val flipped: Boolean)

    /**
     * 元のファイルを読む口と、保存された向き。RAW（raw）は、画面と同じ埋め込みのプレビューと RAW の向きを使う
     * （反転は画面でも扱わないので入れない。C-3）
     */
    private fun openDecoder(uri: Uri, raw: RawPicture.Preview?): Pair<BitmapRegionDecoder, StoredOrientation> {
        if (raw != null) {
            val decoder = BitmapRegionDecoder.newInstance(raw.bytes, 0, raw.bytes.size) ?: throw IOException("RAW のプレビューを読めない")
            return decoder to StoredOrientation(raw.rotation, false)
        }
        val pfd = resolver.openFileDescriptor(uri, "r") ?: throw IOException("開けない: $uri")
        return pfd.use {
            val exif = runCatching { ExifInterface(FileInputStream(pfd.fileDescriptor)) }.getOrNull()
            val stored = StoredOrientation(exif?.rotationDegrees ?: 0, exif?.isFlipped ?: false)
            val decoder = resolver.openInputStream(uri)!!.use { BitmapRegionDecoder.newInstance(it) } ?: throw IOException("写真を読めない")
            decoder to stored
        }
    }

    /**
     * 元の写真の Exif。位置を読む許可があれば、位置を隠していない元を開く
     * （許可がないと、ほかのアプリが作った写真は位置が消えて読め、書き出しに位置が写らない）
     */
    private fun readExif(source: Uri): ExifInterface? {
        fun open(uri: Uri) = runCatching { resolver.openFileDescriptor(uri, "r")?.use { ExifInterface(it.fileDescriptor) } }.getOrNull()
        if (MediaPermission.canReadLocation(context)) open(MediaStore.setRequireOriginal(source))?.let { return it }
        return open(source)
    }

    /** Exif を元から写す（DateTime は保存した時刻。ExportExif）。向きは正立、画素数は書き出しの値にする */
    private fun copyExif(source: Uri, file: File, width: Int, height: Int, sourceSavedAt: Long?) {
        val src = readExif(source)
        val dst = ExifInterface(file)
        ExportExif.tags({ tag -> src?.getAttribute(tag) }, now(), zone(), sourceSavedAt).forEach { (tag, value) -> dst.setAttribute(tag, value) }
        dst.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        dst.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, width.toString())
        dst.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, height.toString())
        dst.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, width.toString())
        dst.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, height.toString())
        dst.saveAttributes()
    }

    /** MediaStore のフォルダ relativePath に入れる。もう一度編集したときは前の書き出しを置き換え、できなければ新しい名前で入れる */
    private suspend fun write(tmp: File, target: Target, relativePath: String): Long {
        target.replace?.let { old -> if (replace(MediaStoreSource.contentUri(MediaKind.Image, old.mediaStoreId), tmp)) return old.mediaStoreId }
        val name = EditNaming.next(target.source.fileName, namesIn(relativePath))
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            target.source.takenAt?.let { put(MediaStore.MediaColumns.DATE_TAKEN, it) }
        }
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IOException("登録できない")
        try {
            pairableName(uri, target.source.fileName, name, relativePath)
            resolver.openOutputStream(uri)!!.use { out -> tmp.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            // 書きかけのファイルは残さない（自分が作った行だけを消す）
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return uri.lastPathSegment!!.toLong()
    }

    /**
     * 前の書き出しを tmp の中身に置き換える。置き換えられなければ false（前の書き出しはそのまま）。
     * `"wt"` は開いた時点で中身を消すので、先に前の中身を取っておき、書き写しに失敗したら書き戻す（C-2）。
     * 書き戻せなければ、壊れたファイルを片づける（0 バイトや途中で切れた JPEG を残さない）
     */
    private suspend fun replace(uri: Uri, tmp: File): Boolean {
        val backup = File.createTempFile("edit-old", ".jpg", context.cacheDir)
        try {
            // 前の中身を読めなければ（アプリを入れ直してほかのアプリのファイルになったなど）、置き換えない
            val saved = runCatching { resolver.openInputStream(uri)!!.use { i -> backup.outputStream().use { i.copyTo(it) } } }
            if (saved.isFailure) return false
            var opened = false
            val written = runCatching {
                resolver.openOutputStream(uri, "wt")!!.use { out ->
                    opened = true
                    tmp.inputStream().use { it.copyTo(out) }
                }
            }
            if (written.isSuccess) return true
            Log.w(TAG, "前の書き出しを置き換えられない", written.exceptionOrNull())
            // 開けなかったなら、中身はまだ消えていない
            if (!opened) return false
            val restored = runCatching { resolver.openOutputStream(uri, "wt")!!.use { out -> backup.inputStream().use { it.copyTo(out) } } }
            if (restored.isFailure) {
                Log.w(TAG, "前の書き出しを書き戻せない。壊れたファイルを片づける", restored.exceptionOrNull())
                if (runCatching { resolver.delete(uri, null, null) > 0 }.getOrDefault(false)) {
                    db.editRecipes().deleteAll(listOf(ContentUris.parseId(uri)))
                }
            }
            return false
        } finally {
            backup.delete()
        }
    }

    /**
     * 登録した名前を読み直し、MediaStore が変えていたら（名前を決めたときに見えなかった同じ名前のファイルがあると `L1_edit (1).JPG` になる）、
     * 元の写真と組になる名前（`_edit2` …）に付け直す（C-10）。付け直せなければ、そのままにする
     */
    private fun pairableName(uri: Uri, sourceName: String, requested: String, relativePath: String) {
        val tried = mutableSetOf(requested)
        var actual = displayName(uri) ?: return
        repeat(MAX_RENAMES) {
            if (EditNaming.pairsWith(actual, sourceName)) return
            val next = EditNaming.next(sourceName, namesIn(relativePath) + tried)
            tried += next
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, next) }, null, null)
            actual = displayName(uri) ?: return
        }
        if (!EditNaming.pairsWith(actual, sourceName)) Log.w(TAG, "組になる名前に付け直せない：$actual")
    }

    /** 書き出しが実際に入ったフォルダ（RELATIVE_PATH）。読めなければ null */
    private fun folderOf(id: Long): String? = runCatching {
        resolver.query(MediaStoreSource.contentUri(MediaKind.Image, id), arrayOf(MediaStore.MediaColumns.RELATIVE_PATH), null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    /** 書き込み中も含めて、登録した名前を読む */
    private fun displayName(uri: Uri): String? = runCatching {
        val args = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE) }
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), args, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    /**
     * フォルダにあるファイルの名前（ゴミ箱の中と書き込み中も含める。名前が重ならないように）。
     * 大文字と小文字だけが違う綴りのフォルダも同じフォルダとして見る（MediaStore はそこに入れる。C-17）
     */
    private fun namesIn(relativePath: String): List<String> {
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.RELATIVE_PATH} ${MediaStoreSource.LIKE_EXACT}")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(MediaStoreSource.likeExact(relativePath)))
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        }
        return resolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), args, null)?.use { c ->
            buildList { while (c.moveToNext()) c.getString(0)?.let(::add) }
        }.orEmpty()
    }

    companion object {
        private const val TAG = "LtEdit"

        /** 組になる名前に付け直す回数の上限 */
        private const val MAX_RENAMES = 5

        /**
         * 縮小 sample で block を走らせ、ビットマップを確保できなければ（OutOfMemoryError）、1/2 に縮めて（sample の 2 倍で）もう一度だけ走らせる。
         * それでも確保できなければ、保存の失敗（IOException）にする（C-9）
         */
        internal fun <T> halveOnOutOfMemory(sample: Int, block: (sample: Int) -> T): T =
            try {
                block(sample)
            } catch (e: OutOfMemoryError) {
                Log.w(TAG, "書き出しのメモリが足りない。1/2 に縮めて読み直す（1/$sample）")
                try {
                    block(sample * 2)
                } catch (e2: OutOfMemoryError) {
                    throw IOException("書き出しのメモリが足りない", e2)
                }
            }

        /** JPEG の品質（SPEC 4.3.3。2026-11-03 にユーザーが 100 に決めた） */
        const val JPEG_QUALITY = 100
    }
}
