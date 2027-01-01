package io.github.lighttable.exif

import io.github.lighttable.exif.ShotLinking.Item
import io.github.lighttable.exif.ShotLinking.Result
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ShotLinkingTest {

    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val clock = LocalDateTime.of(2026, 11, 1, 10, 20, 30)

    /**
     * カメラの時計が clock の写真。offset（分）があれば Exif のタイムゾーン、なければ端末（東京）のタイムゾーンとみなした日時。
     * name を渡さなければ、写真ごとに違う名前（L<id>.JPG）。made は作られた日時（Exif の DateTime）
     */
    private fun item(
        id: Long, album: Long, uid: String? = null, offset: Int? = null, modified: Long = 100, raw: Boolean = false,
        camera: String = "LEICA M (Typ 262)", plusSeconds: Long = 0,
        name: String = "L$id.${if (raw) "DNG" else "JPG"}", source: String? = null, made: Long? = null, pinned: Long? = null,
    ): Item {
        val local = clock.plusSeconds(plusSeconds)
        val takenAt = (if (offset != null) local.atOffset(ZoneOffset.ofTotalSeconds(offset * 60)).toInstant() else local.atZone(tokyo).toInstant()).toEpochMilli()
        return Item(id, album, camera, local.toEpochSecond(ZoneOffset.UTC) * 1000, takenAt, uid, modified, raw, name, source, made, pinned)
    }

    /** 書き出した日時（東京の時計）。撮った日時より後 */
    private fun exported(day: Int, hour: Int) = LocalDateTime.of(2026, 11, day, hour, 0).atZone(tokyo).toInstant().toEpochMilli()

    private fun link(vararg items: Item) = ShotLinking.link(items.toList())

    @Test
    fun ImageUniqueID_が同じなら別のフォルダの写真を束ね_作られた日時の新しいものを表紙にする() {
        val r = link(item(1, album = 10, uid = "A", made = exported(1, 12)), item(2, album = 20, uid = "A", made = exported(20, 21)))
        val key = r.getValue(1).shotKey
        assertNotNull(key)
        assertEquals(Result(key, false), r.getValue(1))
        assertEquals(Result(key, true), r.getValue(2))
    }

    @Test
    fun ImageUniqueID_が違えば束ねない() {
        val r = link(item(1, album = 10, uid = "A"), item(2, album = 20, uid = "B"))
        assertEquals(Result(null, true), r.getValue(1))
        assertEquals(Result(null, true), r.getValue(2))
    }

    @Test
    fun 同じアルバムに同じ秒の写真が_2_枚あれば束ねない() {
        // ImageUniqueID のない連写
        val r = link(item(1, album = 10), item(2, album = 10), item(3, album = 20))
        assertEquals(listOf(null, null, null), listOf(1L, 2L, 3L).map { r.getValue(it).shotKey })
        // ImageUniqueID が同じでも、同じアルバムの 2 枚は束ねない
        val same = link(item(1, album = 10, uid = "A"), item(2, album = 10, uid = "A"))
        assertNull(same.getValue(1).shotKey)
    }

    @Test
    fun ImageUniqueID_のない_2_枚が別のフォルダに_1_枚ずつなら束ねる() {
        val r = link(item(1, album = 10, modified = 100), item(2, album = 20, modified = 200))
        assertNotNull(r.getValue(1).shotKey)
        assertEquals(r.getValue(1).shotKey, r.getValue(2).shotKey)
        assertEquals(true, r.getValue(2).isPrimary)
    }

    @Test
    fun ImageUniqueID_を一方だけが持つときも束ね_持つ値が分かれていれば束ねない() {
        val r = link(item(1, album = 10), item(2, album = 20, uid = "A"))
        assertEquals(r.getValue(1).shotKey, r.getValue(2).shotKey)
        assertNotNull(r.getValue(1).shotKey)
        val split = link(item(1, album = 10), item(2, album = 20, uid = "A"), item(3, album = 30, uid = "B"))
        assertEquals(listOf(null, null, null), listOf(1L, 2L, 3L).map { split.getValue(it).shotKey })
    }

    @Test
    fun 一方だけにタイムゾーンがあっても同じ秒になる() {
        // 元の写真はタイムゾーンなし（端末の東京とみなす）、現像の書き出しには +09:00 が入った
        val r = link(item(1, album = 10, offset = null), item(2, album = 20, offset = 540))
        assertNotNull(r.getValue(1).shotKey)
        assertEquals(r.getValue(1).shotKey, r.getValue(2).shotKey)
        // 時計の秒が違えば束ねない
        val apart = link(item(1, album = 10), item(2, album = 20, plusSeconds = 1))
        assertNull(apart.getValue(1).shotKey)
    }

    @Test
    fun 時差のない写真は_Exif_を読んだときの端末の時刻帯が違っても_時計の時刻が同じなら束ねる() {
        // 旅行先（パリ）で索引に入った元の写真と、帰ってから（東京）索引に入った現像の書き出し。どちらも時差なし。
        // 前は撮影日時（読んだときの時刻帯でみなした値）を今の時刻帯で時計に戻していたので、2 枚に分かれた（E-3）
        val atParis = clock.atZone(ZoneId.of("Europe/Paris")).toInstant().toEpochMilli()
        val r = link(item(1, album = 10, uid = "A").copy(takenAt = atParis), item(2, album = 20, uid = "A"))
        assertNotNull(r.getValue(1).shotKey)
        assertEquals(r.getValue(1).shotKey, r.getValue(2).shotKey)
    }

    @Test
    fun 機種が違えば束ねない() {
        val r = link(item(1, album = 10, camera = "LEICA M (Typ 262)"), item(2, album = 20, camera = "NIKON Z 6"))
        assertNull(r.getValue(1).shotKey)
        assertNull(r.getValue(2).shotKey)
    }

    @Test
    fun 作られた日時が同じなら_RAW_でないもの_それも同じなら_id_の大きいものを表紙にする() {
        val r = link(item(5, album = 10, raw = false), item(1, album = 20, raw = true))
        assertEquals(true, r.getValue(5).isPrimary)
        assertEquals(false, r.getValue(1).isPrimary)
        val tie = link(item(3, album = 10), item(4, album = 20))
        assertEquals(true, tie.getValue(4).isPrimary)
        assertEquals(false, tie.getValue(3).isPrimary)
    }

    @Test
    fun ショットの鍵は機種と時計の秒と_ImageUniqueID_で決まる() {
        val a = link(item(1, album = 10, uid = "A"), item(2, album = 20, uid = "A")).getValue(1).shotKey
        val b = link(item(7, album = 30, uid = "A"), item(8, album = 40, uid = "A")).getValue(7).shotKey
        assertEquals(a, b)
    }

    // 同じ写真を 2 回書き出したとき（Lightroom は同じフォルダに「 (1)」を付けて書き出す）

    @Test
    fun 元の写真と同じアルバムへの_2_回の書き出しを_1_つに束ね_DateTime_の新しい書き出しを表紙にする() {
        // M262 の DNG には DateTime がない。書き出しの 2 枚は ImageUniqueID も元と同じ
        val r = link(
            item(1, album = 10, uid = "U", raw = true, name = "L1005562.DNG", modified = 100),
            item(2, album = 20, uid = "U", name = "L1005562 (1).jpg", source = "L1005562.DNG", made = exported(20, 21), modified = 300),
            item(3, album = 20, uid = "U", name = "L1005562.jpg", source = "L1005562.DNG", made = exported(20, 20), modified = 400),
        )
        val key = r.getValue(1).shotKey
        assertNotNull(key)
        assertEquals(listOf(Result(key, false), Result(key, true), Result(key, false)), listOf(1L, 2L, 3L).map { r.getValue(it) })
    }

    @Test
    fun 元の写真がなくても_同じ元からの_2_回の書き出しを束ねる() {
        // L1003240.jpg は DNG から、L1003240 (1).jpg はカメラの JPG から書き出した。どちらも元の名前は L1003240
        val r = link(
            item(1, album = 20, name = "L1003240.jpg", source = "L1003240.DNG", made = exported(20, 20)),
            item(2, album = 20, name = "L1003240 (1).jpg", source = "L1003240.jpg", made = exported(20, 21)),
        )
        assertNotNull(r.getValue(1).shotKey)
        assertEquals(r.getValue(1).shotKey, r.getValue(2).shotKey)
        assertEquals(true, r.getValue(2).isPrimary)
        // ImageUniqueID があっても同じ
        val withId = link(
            item(1, album = 20, uid = "U", name = "L1003240.jpg", source = "L1003240.DNG"),
            item(2, album = 20, uid = "U", name = "L1003240 (1).jpg", source = "L1003240.jpg"),
        )
        assertNotNull(withId.getValue(1).shotKey)
        assertEquals(withId.getValue(1).shotKey, withId.getValue(2).shotKey)
    }

    @Test
    fun 同じアルバムの同じ秒で元の名前の違う書き出しは束ねない() {
        val r = link(
            item(1, album = 20, name = "L1000001.jpg", source = "L1000001.DNG"),
            item(2, album = 20, name = "L1000002.jpg", source = "L1000002.DNG"),
        )
        assertEquals(listOf(null, null), listOf(1L, 2L).map { r.getValue(it).shotKey })
        // 元の写真が別のアルバムにあっても、書き出しのアルバムで名前が分かれていれば束ねない
        val withOriginal = link(
            item(1, album = 20, name = "L1000001.jpg", source = "L1000001.DNG"),
            item(2, album = 20, name = "L1000002.jpg", source = "L1000002.DNG"),
            item(3, album = 10, name = "L1000001.DNG", raw = true),
        )
        assertEquals(listOf(null, null, null), listOf(1L, 2L, 3L).map { withOriginal.getValue(it).shotKey })
        // 同じ元の名前でも、アプリの編集の書き出し（_edit）は元と同じ名前とみなす
        val edit = link(item(1, album = 10, name = "L1.JPG"), item(2, album = 10, name = "L1_edit2.JPG"))
        assertEquals(edit.getValue(1).shotKey, edit.getValue(2).shotKey)
        assertNotNull(edit.getValue(1).shotKey)
    }

    @Test
    fun 元の写真の更新日時があとで新しくなっても_表紙は書き出しのまま() {
        // 位置を書くと、元の写真の更新日時が書き出しより新しくなる。DateTime は変わらない
        val r = link(
            item(1, album = 10, uid = "U", raw = true, name = "L1005562.DNG", modified = 9_999),
            item(2, album = 20, uid = "U", name = "L1005562.jpg", source = "L1005562.DNG", made = exported(20, 21), modified = 100),
        )
        assertEquals(true, r.getValue(2).isPrimary)
        assertEquals(false, r.getValue(1).isPrimary)
        // 元の写真に DateTime がある（カメラの JPG。DateTime は撮った日時）ときも同じ
        val jpg = link(
            item(1, album = 10, name = "L1.JPG", made = clock.atZone(tokyo).toInstant().toEpochMilli(), modified = 9_999),
            item(2, album = 20, name = "L1.jpg", source = "L1.DNG", made = exported(20, 21), modified = 100),
        )
        assertEquals(true, jpg.getValue(2).isPrimary)
    }

    // 表紙の固定（ビューアの版の長押し）

    @Test
    fun 固定した候補は_作られた日時がより新しい候補があっても表紙になる() {
        val r = link(
            item(1, album = 10, uid = "U", raw = true, name = "L1.DNG", pinned = 5_000),
            item(2, album = 20, uid = "U", name = "L1.jpg", source = "L1.DNG", made = exported(20, 21)),
            item(3, album = 20, uid = "U", name = "L1 (1).jpg", source = "L1.DNG", made = exported(21, 9)),
        )
        val key = r.getValue(1).shotKey
        assertNotNull(key)
        assertEquals(listOf(Result(key, true), Result(key, false), Result(key, false)), listOf(1L, 2L, 3L).map { r.getValue(it) })
    }

    @Test
    fun 固定がなければ今までどおり作られた日時の新しいものが表紙_固定が_2_つあれば後から固定したもの() {
        val auto = link(
            item(1, album = 10, uid = "U", raw = true, name = "L1.DNG"),
            item(2, album = 20, uid = "U", name = "L1.jpg", source = "L1.DNG", made = exported(20, 21)),
            item(3, album = 20, uid = "U", name = "L1 (1).jpg", source = "L1.DNG", made = exported(21, 9)),
        )
        assertEquals(listOf(false, false, true), listOf(1L, 2L, 3L).map { auto.getValue(it).isPrimary })
        val twice = link(
            item(1, album = 10, uid = "U", raw = true, name = "L1.DNG", pinned = 7_000),
            item(2, album = 20, uid = "U", name = "L1.jpg", source = "L1.DNG", made = exported(20, 21), pinned = 5_000),
        )
        assertEquals(true, twice.getValue(1).isPrimary)
        assertEquals(false, twice.getValue(2).isPrimary)
    }

    @Test
    fun 元の名前は現像の元のファイル名か自分の名前から拡張子と編集の接尾辞を除いた小文字() {
        assertEquals("l1005562", ShotLinking.originName("L1005562 (1).jpg", "L1005562.DNG"))
        assertEquals("l1005562 (1)", ShotLinking.originName("L1005562 (1).jpg", null))
        assertEquals("l1004124", ShotLinking.originName("L1004124_edit2.JPG", null))
        assertEquals("img_1", ShotLinking.originName("x.jpg", "IMG_1.HEIC"))
    }
}
