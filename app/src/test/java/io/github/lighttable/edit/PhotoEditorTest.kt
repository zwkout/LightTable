package io.github.lighttable.edit

import android.app.ActivityManager
import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import androidx.room.Room
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.db.MediaKind
import io.github.lighttable.data.media.MediaIndexer
import io.github.lighttable.data.media.MediaStoreSource
import io.github.lighttable.exif.ExifReader
import io.github.lighttable.exif.ExifReaderVersion
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 編集の書き出し（PhotoEditor.save）を、作り物の MediaStore と本物の画像の読み書きで確かめる */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoEditorTest {

    private lateinit var media: FakeMediaStore
    private lateinit var db: LtDatabase
    private lateinit var indexer: MediaIndexer
    private lateinit var editor: PhotoEditor
    private lateinit var album: AlbumEntity
    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() = runTest {
        media = Robolectric.setupContentProvider(FakeMediaStore::class.java, MediaStore.AUTHORITY)
        db = Room.inMemoryDatabaseBuilder(app, LtDatabase::class.java).allowMainThreadQueries().build()
        indexer = MediaIndexer(db, media.Source(), ExifReader(app.contentResolver))
        editor = PhotoEditor(app, db, indexer)
        // Robolectric の端末の空きメモリは 0 なので、書き出しが縮まないだけの空きにする
        shadowOf(app.getSystemService(ActivityManager::class.java)).setMemoryInfo(ActivityManager.MemoryInfo().apply { availMem = 1L shl 30 })
        album = db.albums().get(db.albums().insert(AlbumEntity(bucketId = PATH.hashCode().toLong(), relativePath = PATH, createdAt = 0)))!!
    }

    @After
    fun tearDown() {
        db.close()
        media.dir.deleteRecursively()
    }

    /** 左半分が赤、右半分が青の JPEG */
    private fun jpeg(w: Int = 60, h: Int = 40): ByteArray {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) for (x in 0 until w) b.setPixel(x, y, if (x < w / 2) Color.RED else Color.BLUE)
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 100, it) }.toByteArray()
    }

    private suspend fun source(name: String = "L1.JPG", bytes: ByteArray = jpeg(), path: String = PATH): Long {
        val id = media.put(path, name, bytes)
        indexer.sync()
        return db.photos().byMediaStoreIds(listOf(id)).single().id
    }

    /** 右へ 90° 回して保存する（毎回ちがう絵になるように、回す回数を変えられる） */
    private suspend fun saveTurned(photoId: Long, turns: Int = 1): Long {
        val target = editor.target(photoId)!!
        var s = EditGeometry.initial(60f / 40f)
        repeat(4 - turns) { s = EditGeometry.rotateLeft(s) }
        return editor.save(target, s)
    }

    private fun uriOf(mediaStoreId: Long): Uri = MediaStoreSource.contentUri(MediaKind.Image, mediaStoreId)

    private fun editIds() = media.rows.filter { it.value.name.contains("_edit") }.keys.sorted()

    @Test
    fun 保存すると_edit_の書き出しと編集の設定ができる() = runTest {
        val photo = source()
        saveTurned(photo)

        val edit = editIds().single()
        assertEquals("L1_edit.JPG", media.rows[edit]!!.name)
        val bmp = BitmapFactory.decodeFile(media.file(edit).path)
        assertEquals(40, bmp.width)
        assertEquals(60, bmp.height)
        assertNotNull(db.editRecipes().get(edit))
    }

    /** K-5：PNG の編集の書き出しも元と組になって代表になり、もう一度編集すると同じ書き出しを置き換える */
    @Test
    fun PNG_の編集の書き出しも元と組になって代表になる() = runTest {
        val photo = source("Screenshot_1.png")
        val shown = saveTurned(photo)

        val edit = db.photos().byMediaStoreIds(editIds()).single()
        assertEquals("Screenshot_1_edit.jpg", edit.fileName)
        assertEquals("保存のあとに出すのは書き出し", edit.id, shown)
        val png = db.photos().get(photo)!!
        assertNotNull(png.pairKey)
        assertEquals(png.pairKey, edit.pairKey)
        assertEquals(listOf(true, false), listOf(edit.isPairPrimary, png.isPairPrimary))

        saveTurned(shown, turns = 2)
        assertEquals("書き出しは増えない", 1, editIds().size)
    }

    /** K-5：同じ名前の JPG があっても、PNG の書き出しは PNG と組になる（保存してすぐ。次の索引の更新を待たない） */
    @Test
    fun 同じ名前の_JPG_があっても_PNG_の書き出しは_PNG_と組になる() = runTest {
        val jpg = source("A.jpg")
        val png = source("A.png")
        val shown = saveTurned(png)

        val edit = db.photos().byMediaStoreIds(editIds()).single()
        assertEquals(edit.id, shown)
        assertEquals(edit.pairKey, db.photos().get(png)!!.pairKey)
        assertEquals("JPG は隠れない", null to true, db.photos().get(jpg)!!.let { it.pairKey to it.isPairPrimary })
    }

    /** C-2：前の書き出しに書き写す途中で失敗しても、前の書き出しは元の中身のまま残る */
    @Test
    fun 置き換えの途中で失敗しても前の書き出しが壊れない() = runTest {
        val photo = source()
        saveTurned(photo)
        val edit = editIds().single()
        val before = media.file(edit).readBytes()
        val shown = db.photos().byMediaStoreIds(listOf(edit)).single().id

        // 1 回目に開いた書き込みだけ、中身を消してから 100 バイトで失敗させる（空き不足や I/O エラー）
        var opened = 0
        shadowOf(app.contentResolver).registerOutputStreamSupplier(uriOf(edit)) {
            opened++
            val out = media.file(edit).outputStream()
            if (opened == 1) FailingAfter(out, 100) else out
        }
        runCatching { saveTurned(shown, turns = 2) }

        assertArrayEquals("前の書き出しの中身", before, media.file(edit).readBytes())
        assertEquals(PATH, media.rows[edit]?.path)
    }

    /** C-2：書き戻すのにも失敗したら、壊れた前の書き出しを片づけ、新しい書き出しを作る */
    @Test
    fun 書き戻せなければ壊れたファイルを残さない() = runTest {
        val photo = source()
        saveTurned(photo)
        val old = editIds().single()
        val shown = db.photos().byMediaStoreIds(listOf(old)).single().id
        shadowOf(app.contentResolver).registerOutputStreamSupplier(uriOf(old)) { FailingAfter(media.file(old).outputStream(), 100) }

        saveTurned(shown, turns = 2)

        assertEquals(null, media.rows[old])
        assertEquals(null, db.editRecipes().get(old))
        val edit = editIds().single()
        assertEquals(60, BitmapFactory.decodeFile(media.file(edit).path).width)
        assertNotNull(db.editRecipes().get(edit))
    }

    /** C-1：書き出しができたあとの索引の更新で失敗しても、保存は成功にし、編集の設定を残す（もう一度保存して _edit2 を増やさない） */
    @Test
    fun 書き出したあとの索引の更新の失敗は保存の失敗にしない() = runTest {
        val photo = source()
        media.failIndex = true

        val shown = saveTurned(photo)

        assertEquals(photo, shown)
        val edit = editIds().single()
        assertNotNull(db.editRecipes().get(edit))
    }

    /**
     * 保存された向きのまま、四隅が赤・青・緑・黄の JPEG（上の 2 つが赤・青、下の 2 つが緑・黄）に、Exif の向きを付ける
     */
    private fun quadrants(orientation: Int, w: Int = 60, h: Int = 40): ByteArray {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) for (x in 0 until w) b.setPixel(x, y, QUADRANT_COLORS[(if (y < h / 2) 0 else 2) + (if (x < w / 2) 0 else 1)])
        val f = java.io.File.createTempFile("quad", ".jpg").apply { outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 100, it) } }
        ExifInterface(f).apply { setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString()); saveAttributes() }
        return f.readBytes().also { f.delete() }
    }

    /** Exif の決まり（0 行目・0 列目がどこに来るか）どおりに正立させたとき、保存された点 (c, r) が来る位置 */
    private fun upright(orientation: Int, c: Int, r: Int, w: Int, h: Int): Pair<Int, Int> = when (orientation) {
        2 -> (w - 1 - c) to r
        3 -> (w - 1 - c) to (h - 1 - r)
        4 -> c to (h - 1 - r)
        5 -> r to c
        6 -> (h - 1 - r) to c
        7 -> (h - 1 - r) to (w - 1 - c)
        8 -> r to (w - 1 - c)
        else -> c to r
    }

    /** いちばん近い四隅の色 */
    private fun nearest(color: Int) = QUADRANT_COLORS.minBy { q ->
        listOf(Color.red(q) - Color.red(color), Color.green(q) - Color.green(color), Color.blue(q) - Color.blue(color)).sumOf { it * it }
    }

    /** C-4：Exif の向き 1〜8（反転を含む 2・4・5・7 も）で、書き出しが Exif どおりに正立する */
    @Test
    fun 向き_8_通りで書き出しが正立する() = runTest {
        val w = 60
        val h = 40
        val wrong = mutableListOf<Int>()
        for (o in 1..8) {
            val photo = source("O$o.JPG", quadrants(o, w, h))
            val sideways = o >= 5
            editor.save(editor.target(photo)!!, EditGeometry.initial(if (sideways) h.toFloat() / w else w.toFloat() / h))
            val out = BitmapFactory.decodeFile(media.file(media.rows.entries.single { it.value.name == "O${o}_edit.JPG" }.key).path)
            assertEquals(if (sideways) h else w, out.width)
            // 保存された四隅の中ほどの点が、正立させた絵のどこに来るか
            val ok = listOf(w / 4 to h / 4, w * 3 / 4 to h / 4, w / 4 to h * 3 / 4, w * 3 / 4 to h * 3 / 4).withIndex().all { (i, p) ->
                val (x, y) = upright(o, p.first, p.second, w, h)
                nearest(out.getPixel(x, y)) == QUADRANT_COLORS[i]
            }
            if (!ok) wrong += o
        }
        assertEquals("正立しない向き", emptyList<Int>(), wrong)
    }

    /**
     * C-7：保存では新しい書き出しの Exif だけを読む。位置を読む許可が増えていても、位置のない写真ぜんぶの読み直しを待たない
     * （読み直しは、次の readExif で行う）
     */
    @Test
    fun 保存では新しい書き出しの_Exif_だけを読む() = runTest {
        val mark = MediaIndexer.LocationReadMark.InMemory(readable = false)
        indexer = MediaIndexer(db, media.Source(), ExifReader(app.contentResolver) { true }, mark)
        editor = PhotoEditor(app, db, indexer)
        val other = source("OTHER.JPG")
        val photo = source()

        saveTurned(photo)

        val edit = db.photos().byMediaStoreIds(editIds()).single()
        assertEquals(ExifReaderVersion, edit.exifVersion)
        assertEquals("ほかの写真は読まない", 0, db.photos().get(other)!!.exifVersion)
        assertEquals("読み直しの印はそのまま", false, mark.readable)
    }

    /**
     * C-10：名前を決めたときに見えなかった同じ名前のファイルがあり、MediaStore が `L1_edit (1).JPG` に変えたときは、
     * 元の写真と組になる名前に付け直す
     */
    @Test
    fun 見えなかった同じ名前があれば組になる名前に付け直す() = runTest {
        val photo = source()
        media.put(PATH, "L1_edit.JPG", jpeg())
        media.hiddenNames += "L1_edit.JPG"
        // 見えないファイルは索引にも入らない（ほかのアプリのファイルなど）
        val hidden = media.rows.entries.single { it.value.name == "L1_edit.JPG" }.key

        saveTurned(photo)

        val edit = editIds().single { it != hidden }
        assertEquals("L1_edit2.JPG", media.rows[edit]!!.name)
    }

    /** DCIM・Pictures の外のフォルダを登録したアルバム */
    private suspend fun outsideAlbum(path: String = OUTSIDE): AlbumEntity =
        db.albums().get(db.albums().insert(AlbumEntity(bucketId = path.hashCode().toLong(), relativePath = path, createdAt = 0)))!!

    /** C-6：DCIM・Pictures の外の写真は、Pictures の同じ名前のフォルダに書き出し、そのフォルダを登録してアプリに出す */
    @Test
    fun 外のフォルダの写真は_Pictures_の同じ名前のフォルダに書き出して登録する() = runTest {
        outsideAlbum()
        val photo = source(path = OUTSIDE)

        saveTurned(photo)

        val edit = editIds().single()
        assertEquals("Pictures/LtC6/", media.rows[edit]!!.path)
        assertEquals("L1_edit.JPG", media.rows[edit]!!.name)
        val dest = db.albums().byRelativePath("Pictures/LtC6/")
        assertNotNull("行き先のフォルダを登録する", dest)
        assertTrue(dest!!.isRegistered)
        assertEquals("書き出しが索引に載る", dest.id, db.photos().byMediaStoreIds(listOf(edit)).single().albumId)
        assertNotNull(db.editRecipes().get(edit))
    }

    /** C-6：先頭のディレクトリの直下（Download/）は Pictures/Download/ */
    @Test
    fun 先頭のディレクトリの直下の写真は_Pictures_の同じ名前のフォルダに書き出す() = runTest {
        outsideAlbum("Download/")
        val photo = source(path = "Download/")

        saveTurned(photo)

        assertEquals("Pictures/Download/", media.rows[editIds().single()]!!.path)
        assertNotNull(db.albums().byRelativePath("Pictures/Download/"))
    }

    /** C-6：行き先がすでに登録されていればそれを使い、前に登録を解除したフォルダなら登録し直す */
    @Test
    fun 行き先のアルバムがあればそれを使い_解除していれば登録し直す() = runTest {
        outsideAlbum()
        val existing = db.albums().insert(AlbumEntity(bucketId = 0, relativePath = "Pictures/LtC6/", createdAt = 0, isRegistered = false))
        val photo = source(path = OUTSIDE)
        val albums = db.albums().registered().size

        saveTurned(photo)

        val dest = db.albums().get(existing)!!
        assertTrue("登録し直す", dest.isRegistered)
        assertEquals("アルバムを増やさない", albums + 1, db.albums().registered().size)
        assertEquals(existing, db.photos().byMediaStoreIds(editIds()).single().albumId)
    }

    /** C-6：名前（_edit・_edit2）は行き先のフォルダの名前で決める */
    @Test
    fun 外のフォルダの写真の書き出しの名前は行き先のフォルダで決める() = runTest {
        outsideAlbum()
        val photo = source(path = OUTSIDE)
        media.put("Pictures/LtC6/", "L1_edit.JPG", jpeg())

        saveTurned(photo)

        val names = media.rows.values.filter { it.path == "Pictures/LtC6/" }.map { it.name }.toSet()
        assertEquals(setOf("L1_edit.JPG", "L1_edit2.JPG"), names)
    }

    /** C-6：行き先のアルバムで書き出しをもう一度編集すると、前回の設定で開き、同じ書き出しを置き換える */
    @Test
    fun 外のフォルダの写真をもう一度編集すると書き出しを置き換える() = runTest {
        outsideAlbum()
        val photo = source(path = OUTSIDE)
        saveTurned(photo)
        val edit = editIds().single()
        val shown = db.photos().byMediaStoreIds(listOf(edit)).single().id

        val target = editor.target(shown)!!
        assertEquals("元の写真から書き出す", photo, target.source.id)
        assertEquals(edit, target.replace?.mediaStoreId)
        assertNotNull("前回の設定で開く", target.recipe)
        saveTurned(shown, turns = 2)

        assertEquals(listOf(edit), editIds())
        assertEquals(60, BitmapFactory.decodeFile(media.file(edit).path).width)
    }

    /** C-6：元のアルバムで元の写真をもう一度編集しても、前回の設定で開き、Pictures の書き出しを置き換える */
    @Test
    fun 外のフォルダの元の写真をもう一度編集しても書き出しを置き換える() = runTest {
        outsideAlbum()
        val photo = source(path = OUTSIDE)
        saveTurned(photo)
        val edit = editIds().single()

        val target = editor.target(photo)!!
        assertEquals(photo, target.source.id)
        assertEquals(edit, target.replace?.mediaStoreId)
        assertNotNull("前回の設定で開く", target.recipe)
        saveTurned(photo, turns = 2)

        assertEquals(listOf(edit), editIds())
        assertEquals(60, BitmapFactory.decodeFile(media.file(edit).path).width)
    }

    /** DCIM の元の写真は今までどおり：元の写真から開くと新しく書き出す（書き出しは組の代表として見えている） */
    @Test
    fun DCIM_の元の写真から開くと前回の設定を使わない() = runTest {
        val photo = source()
        saveTurned(photo)

        val target = editor.target(photo)!!
        assertEquals(null, target.replace)
        assertEquals(null, target.recipe)
    }

    /** 2026-12-03：外のアルバムの写真の、Pictures にある編集の書き出し（ビューアの版に出す）と、書き出しから元の写真を引く */
    @Test
    fun 外のアルバムの写真から_Pictures_の書き出しを引ける() = runTest {
        outsideAlbum()
        val photo = source(path = OUTSIDE)
        saveTurned(photo)
        val edit = editIds().single()
        val export = db.photos().byMediaStoreIds(listOf(edit)).single()

        assertEquals(listOf(export.id), editor.exportsElsewhere(db.photos().get(photo)!!).map { it.id })
        assertEquals(photo, editor.sourceOfExport(export.id, listOf(db.photos().get(photo)!!))?.id)
    }

    /**
     * 2026-12-03（利用者が決めた）：外のアルバムの写真のファイル（削除・移す）には Pictures にある編集の書き出しも入り、
     * 共有はいちばん新しい書き出しを渡す。DCIM のアルバムで書き出しが組の代表になるのと同じ扱い（SPEC 4.3.2・4.3.4・4.3.5）
     */
    @Test
    fun 外のアルバムの写真の削除と共有は_Pictures_の書き出しにも効く() = runTest {
        outsideAlbum()
        val photo = source(path = OUTSIDE)
        saveTurned(photo)
        val export = db.photos().byMediaStoreIds(editIds()).single()
        val row = db.photos().get(photo)!!

        assertEquals(setOf(photo, export.id), editor.files(row).map { it.id }.toSet())
        assertEquals(export.id, editor.shareTarget(row).id)
    }

    @Test
    fun DCIM_の写真の削除と共有は組のまま() = runTest {
        val photo = source()
        saveTurned(photo)
        val edit = db.photos().byMediaStoreIds(editIds()).single()
        assertTrue("書き出しが組の代表", edit.isPairPrimary)

        assertEquals(setOf(photo, edit.id), editor.files(edit).map { it.id }.toSet())
        assertEquals(edit.id, editor.shareTarget(edit).id)
    }

    @Test
    fun DCIM_の写真には別のフォルダの書き出しはない() = runTest {
        val photo = source()
        saveTurned(photo)

        assertEquals(emptyList<Long>(), editor.exportsElsewhere(db.photos().get(photo)!!).map { it.id })
    }

    /**
     * IFD0 に向き（Orientation）と、埋め込みのプレビュー（JPEGInterchangeFormat）だけを持つ、作り物の DNG。
     * プレビューは保存された向きのまま、四隅が赤・青・緑・黄
     */
    private fun dng(orientation: Int, w: Int, h: Int): ByteArray {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(b)
        val paint = android.graphics.Paint()
        QUADRANT_COLORS.forEachIndexed { i, c ->
            paint.color = c
            val x = if (i % 2 == 0) 0 else w / 2
            val y = if (i < 2) 0 else h / 2
            canvas.drawRect(x.toFloat(), y.toFloat(), (x + w / 2).toFloat(), (y + h / 2).toFloat(), paint)
        }
        val preview = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 100, it) }.toByteArray()
        val header = 8 + 2 + 3 * 12 + 4
        val buf = java.nio.ByteBuffer.allocate(header + preview.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        buf.put('I'.code.toByte()).put('I'.code.toByte()).putShort(42).putInt(8)
        buf.putShort(3)
        buf.putShort(0x0112).putShort(3).putInt(1).putShort(orientation.toShort()).putShort(0)
        buf.putShort(0x0201).putShort(4).putInt(1).putInt(header)
        buf.putShort(0x0202).putShort(4).putInt(1).putInt(preview.size)
        buf.putInt(0)
        buf.put(preview)
        return buf.array()
    }

    /**
     * C-3：RAW だけの写真は、画面と同じ絵（rawPicture）から書き出す。向きは RAW の IFD0 から読み、
     * 編集の画面の比率（rawPicture の大きさ）と書き出しの画素数がそろう
     */
    @Test
    fun RAW_だけの写真は画面と同じ向きと絵で書き出す() = runTest {
        val w = 1200
        val h = 800
        val wrong = mutableListOf<String>()
        for (o in listOf(6)) {
            val photo = source("R$o.DNG", dng(o, w, h))
            val src = db.photos().get(photo)!!
            val picture = io.github.lighttable.image.rawPicture(app.contentResolver, MediaStoreSource.contentUri(src.mediaKind, src.mediaStoreId))
            assertEquals("画面の比率の元（正立させた幅）", h, picture.width)
            assertEquals(w, picture.height)

            editor.save(editor.target(photo)!!, EditGeometry.initial(picture.width.toFloat() / picture.height))

            val out = BitmapFactory.decodeFile(media.file(media.rows.entries.single { it.value.name == "R${o}_edit.JPG" }.key).path)
            assertEquals(h, out.width)
            assertEquals(w, out.height)
            listOf(w / 4 to h / 4, w * 3 / 4 to h / 4, w / 4 to h * 3 / 4, w * 3 / 4 to h * 3 / 4).forEachIndexed { i, p ->
                val (x, y) = upright(6, p.first, p.second, w, h)
                if (nearest(out.getPixel(x, y)) != QUADRANT_COLORS[i]) wrong += "向き $o の四隅 $i"
            }
        }
        assertEquals("画面と向きの合わない所", emptyList<String>(), wrong)
    }

    /** bytes（JPEG）に Exif の項目を書く */
    private fun withExif(bytes: ByteArray, tags: Map<String, String>): ByteArray {
        val f = java.io.File.createTempFile("exif", ".jpg").apply { writeBytes(bytes) }
        ExifInterface(f).apply { tags.forEach { (k, v) -> setAttribute(k, v) }; saveAttributes() }
        return f.readBytes().also { f.delete() }
    }

    /**
     * C-5：書き出しの DateTime（と OffsetTime）は保存した時刻にする。
     * 撮影日時を元のまま写すことと、表紙が替わることは ExportExifTest（Robolectric では元の Exif をファイルの口で読めないので、ここでは見ない）
     */
    @Test
    fun 書き出しの_DateTime_は保存した時刻にする() = runTest {
        val saveAt = java.time.OffsetDateTime.parse("2026-12-03T15:04:05.678+09:00").toInstant().toEpochMilli()
        editor = PhotoEditor(app, db, indexer, now = { saveAt }, zone = { java.time.ZoneOffset.ofHours(9) })
        val photo = source()

        saveTurned(photo)

        val exif = ExifInterface(media.file(editIds().single()).path)
        assertEquals("2026:12:03 15:04:05", exif.getAttribute(ExifInterface.TAG_DATETIME))
        assertEquals("678", exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME))
        assertEquals("+09:00", exif.getAttribute(ExifInterface.TAG_OFFSET_TIME))
    }

    /**
     * C-17：Pictures に大文字と小文字だけが違うフォルダ（Pictures/ltcase/）がすでにあると、MediaStore はそこに書き出す。
     * そのフォルダを登録して書き出しを出し、名前もそのフォルダの中で決める（前は Pictures/LtCase/ を登録して 0 枚と出て、
     * 保存のたびに見えない _edit (1) が増えた）
     */
    @Test
    fun 大文字と小文字だけが違うフォルダがあっても外のアルバムの書き出しが見える() = runTest {
        media.put("Pictures/ltcase/", "L1_edit.JPG", jpeg())
        outsideAlbum("Download/LtCase/")
        val photo = source(path = "Download/LtCase/")

        saveTurned(photo)

        val edit = media.rows.entries.single { it.value.name.startsWith("L1_edit") && it.key != media.rows.keys.first() }
        assertEquals("Pictures/ltcase/", edit.value.path)
        assertEquals("ほかのアプリの L1_edit.JPG と重ならない名前", "L1_edit2.JPG", edit.value.name)
        val dest = db.albums().byRelativePath("Pictures/ltcase/")
        assertNotNull("端末の綴りで登録する", dest)
        assertEquals(dest!!.id, db.photos().byMediaStoreIds(listOf(edit.key)).single().albumId)
        assertEquals("ビューアの版に出る", listOf(edit.key), editor.exportsElsewhere(db.photos().get(photo)!!).map { it.mediaStoreId })

        // もう一度編集すると、前回の設定で開いて同じ書き出しを置き換える
        val target = editor.target(photo)!!
        assertEquals(edit.key, target.replace?.mediaStoreId)
        saveTurned(photo, turns = 2)
        assertEquals(2, media.rows.values.count { it.path == "Pictures/ltcase/" })
    }

    /**
     * C-18：前の書き出しが消えた扱いで残っているところへ、同じ設定で保存し直すと、新しい書き出しが名前・大きさの同じ前の行に
     * 付け直される。そのとき、いま保存した設定を残す（前は前の回の設定が残り、いま保存した設定が捨てられた）
     */
    @Test
    fun 消えた前の書き出しに付け直されてもいま保存した設定を残す() = runTest {
        var clock = 1_000L
        editor = PhotoEditor(app, db, indexer, now = { clock })
        val bytes = jpeg()
        val first = source(bytes = bytes)
        saveTurned(first)
        val old = editIds().single()
        // 登録を解除して置き直したのと同じ：元の写真と書き出しが消え、元の写真が新しい id で戻る
        media.delete(uriOf(old), null, null)
        media.delete(uriOf(db.photos().get(first)!!.mediaStoreId), null, null)
        indexer.sync()
        val again = source(bytes = bytes)

        clock = 2_000L
        saveTurned(again)

        val edit = editIds().single()
        assertTrue("新しい書き出し", edit != old)
        assertEquals("いま保存した設定", 2_000L, db.editRecipes().get(edit)?.savedAt)
    }

    /**
     * C-19：元の写真を消して、別の写真を同じ名前で置くと、前の写真の書き出しの組に入らず、新しい写真が 1 枚として出る
     * （前は前の書き出しが組の代表になり、新しい写真はその裏に隠れた）
     */
    @Test
    fun 同じ名前の別の写真は前の書き出しの組に入らない() = runTest {
        val first = source(bytes = jpeg())
        saveTurned(first)
        val edit = editIds().single()
        media.delete(uriOf(db.photos().get(first)!!.mediaStoreId), null, null)
        indexer.sync()

        val other = source(bytes = jpeg(80, 40))

        val row = db.photos().get(other)!!
        assertTrue("新しい写真が出る", row.isPairPrimary)
        assertEquals(null, row.pairKey)
        assertTrue("前の書き出しも 1 枚として出る", db.photos().byMediaStoreIds(listOf(edit)).single().isPairPrimary)
    }

    /**
     * C-19：端末で元を消して同じ名前の別の写真を置くと、MediaStore が前と同じ id を付け直すことがある（エミュレータで起きた）。
     * 編集の設定の元と同じ id でも、撮影日時が違えば前の書き出しの組に入らない
     */
    @Test
    fun 同じ_id_で置き直された別の写真も前の書き出しの組に入らない() = runTest {
        val id = media.put(PATH, "L1.JPG", jpeg(), takenAt = 1_000_000L)
        indexer.sync()
        val photo = db.photos().byMediaStoreIds(listOf(id)).single().id
        saveTurned(photo)
        val edit = editIds().single()

        media.rows[id] = FakeMediaStore.Row(PATH, "L1.JPG", pending = false, takenAt = 9_000_000L)
        media.file(id).writeBytes(jpeg(80, 40))
        media.put("DCIM/Other/", "X.JPG", jpeg())
        indexer.sync()

        val row = db.photos().get(photo)!!
        assertEquals("同じ行が新しい写真になる", 9_000_000L, row.takenAt)
        assertTrue("新しい写真が出る", row.isPairPrimary)
        assertEquals(null, row.pairKey)
        assertTrue("前の書き出しも 1 枚として出る", db.photos().byMediaStoreIds(listOf(edit)).single().isPairPrimary)
    }

    /** n バイト書いたところで失敗する */
    private class FailingAfter(private val out: OutputStream, private var left: Int) : OutputStream() {
        override fun write(b: Int) {
            if (left-- <= 0) throw IOException("空きがない")
            out.write(b)
        }
        override fun write(b: ByteArray, off: Int, len: Int) {
            for (i in off until off + len) write(b[i].toInt())
        }
        override fun close() = out.close()
    }

    private companion object {
        const val PATH = "DCIM/Camera/"
        const val OUTSIDE = "Download/LtC6/"
        val QUADRANT_COLORS = listOf(Color.RED, Color.BLUE, Color.GREEN, Color.YELLOW)
    }
}
