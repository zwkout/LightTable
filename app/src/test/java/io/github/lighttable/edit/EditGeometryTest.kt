package io.github.lighttable.edit

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditGeometryTest {

    private val landscape = EditGeometry.initial(1.5f)

    @Test
    fun 開いたときは写真の全体() {
        assertEquals(CropRect(-0.75f, -0.5f, 0.75f, 0.5f), landscape.crop)
        assertTrue(EditGeometry.fits(landscape))
    }

    @Test
    fun 傾けると_余白が出ないように枠が小さくなる() {
        val tilted = EditGeometry.setAngle(landscape, 10f)
        assertTrue(EditGeometry.fits(tilted))
        // 写真全体の枠を保つのに要る拡大は cos θ + (長辺/短辺) sin θ（DESIGN 4.3.1）。枠はその逆数の大きさになる
        val r = Math.toRadians(10.0)
        val expected = 1 / (cos(r) + 1.5 * sin(r))
        assertEquals(expected, tilted.crop.height.toDouble(), 1e-3)
        assertEquals(1.5f, tilted.crop.width / tilted.crop.height, 1e-3f)
    }

    @Test
    fun 角度は_0_1_度刻みで_0_度に吸い付き_範囲に収まる() {
        assertEquals(0f, EditGeometry.snapAngle(0.25f))
        assertEquals(0.4f, EditGeometry.snapAngle(0.38f))
        assertEquals(2.6f, EditGeometry.snapAngle(2.64f))
        assertEquals(-1.1f, EditGeometry.snapAngle(-1.13f))
        assertEquals(45f, EditGeometry.snapAngle(60f))
    }

    @Test
    fun 吸い付きを外すと_0度の近くも_0_1_度刻みで合わせられる() {
        assertEquals(0.2f, EditGeometry.snapAngle(0.21f, snapZero = false))
        assertEquals(-0.1f, EditGeometry.snapAngle(-0.12f, snapZero = false))
        assertEquals(0.2f, EditGeometry.setAngle(EditGeometry.initial(1.5f), 0.2f, snapZero = false).angle)
    }

    @Test
    fun 左へ回すと枠も回り_比率の縦横が入れ替わる() {
        val crop = CropRect(-0.6f, -0.4f, 0.2f, 0.3f)
        val s = landscape.copy(crop = crop, ratio = EditRatio.Landscape16x9)
        val turned = EditGeometry.rotateLeft(s)
        assertEquals(3, turned.quarterTurns)
        assertEquals(CropRect(-0.4f, -0.2f, 0.3f, 0.6f), turned.crop)
        assertEquals(EditRatio.Portrait9x16, turned.ratio)
        assertEquals(1f, turned.imageWidth)
        assertEquals(1.5f, turned.imageHeight)
        // 4 回で元に戻る
        var back = s
        repeat(4) { back = EditGeometry.rotateLeft(back) }
        assertEquals(s, back)
    }

    @Test
    fun 比率を選ぶと_入るいちばん大きい枠になる() {
        val square = EditGeometry.setRatio(landscape, EditRatio.Square)
        assertEquals(1f, square.crop.width, 1e-4f)
        assertEquals(1f, square.crop.height, 1e-4f)
        val tall = EditGeometry.setRatio(landscape, EditRatio.Portrait9x16)
        assertEquals(1f, tall.crop.height, 1e-4f)
        assertEquals(9f / 16, tall.crop.width, 1e-4f)
    }

    @Test
    fun 自由なら隅を動かした分だけ枠が変わり_写真の外へは出ない() {
        val free = landscape.copy(ratio = EditRatio.Free)
        val inner = EditGeometry.dragHandle(free, CropHandle.TopLeft, 0.2f, 0.1f)
        assertEquals(CropRect(-0.55f, -0.4f, 0.75f, 0.5f), inner.crop)
        // 斜めに大きく引くと、先に上の辺が写真の端に着いたところで止まる（横も同じ割合だけ動く）
        val outer = EditGeometry.dragHandle(inner, CropHandle.TopLeft, -1f, -1f)
        assertEquals(-0.5f, outer.crop.top, 1e-3f)
        assertEquals(-0.65f, outer.crop.left, 1e-3f)
        assertTrue(EditGeometry.fits(outer))
    }

    @Test
    fun 比率が決まっていれば_隅を動かしても比率を保つ() {
        val square = EditGeometry.setRatio(landscape, EditRatio.Square)
        val moved = EditGeometry.dragHandle(square, CropHandle.BottomRight, -0.2f, -0.1f)
        assertEquals(1f, moved.crop.width / moved.crop.height, 1e-4f)
        assertEquals(square.crop.left, moved.crop.left, 1e-6f)
        assertEquals(square.crop.top, moved.crop.top, 1e-6f)
    }

    @Test
    fun 小さくなりすぎない() {
        val free = landscape.copy(ratio = EditRatio.Free)
        val tiny = EditGeometry.dragHandle(free, CropHandle.Right, -10f, 0f)
        assertEquals(EditGeometry.minSide(free), tiny.crop.width, 1e-3f)
    }

    @Test
    fun 拡大すると枠が小さくなり_移動は写真の中だけ() {
        val zoomed = EditGeometry.transform(landscape, 2f, 0f, 0f, 0f, 0f)
        assertEquals(0.5f, zoomed.crop.height, 1e-4f)
        val panned = EditGeometry.transform(zoomed, 1f, 0f, 0f, 10f, 0f)
        assertEquals(-0.75f, panned.crop.left, 1e-3f)
        assertTrue(EditGeometry.fits(panned))
    }

    @Test
    fun 書き出しで読む範囲() {
        // 回転なし：枠の位置そのまま（高さ 4000px の写真）
        val s = landscape.copy(crop = CropRect(-0.25f, -0.25f, 0.25f, 0.25f))
        assertArrayEquals(intArrayOf(2000, 1000, 4000, 3000), EditGeometry.sourceRegion(s, 6000, 4000, 0))
        assertEquals(2000 to 2000, EditGeometry.outputSize(s, 4000))
        // 保存の向きが 90°（縦に撮った写真）：正立で幅 4000・高さ 6000。
        // ファイルを時計回りに 90° 回すと正立なので、正立の右上は、ファイルでは左上になる
        val portrait = EditGeometry.initial(4000f / 6000).copy(crop = CropRect(0f, -0.5f, 1f / 3, 0f))
        assertArrayEquals(intArrayOf(0, 0, 3000, 2000), EditGeometry.sourceRegion(portrait, 6000, 4000, 90))
    }

    /** C-4：保存の向きが反転を含むときは、鏡の位置を読む */
    @Test
    fun 反転した写真で読む範囲() {
        // 向き 2（左右の反転）：正立の左上の四分の一は、ファイルでは右上
        val s = landscape.copy(crop = CropRect(-0.75f, -0.5f, 0f, 0f))
        assertArrayEquals(intArrayOf(3000, 0, 6000, 2000), EditGeometry.sourceRegion(s, 6000, 4000, 0, exifFlipped = true))
        // 向き 7（反転して 90°）：正立で幅 4000・高さ 6000。正立の右上は、反転してから回す前の左上、つまりファイルの右上
        val portrait = EditGeometry.initial(4000f / 6000).copy(crop = CropRect(0f, -0.5f, 1f / 3, 0f))
        assertArrayEquals(intArrayOf(3000, 0, 6000, 2000), EditGeometry.sourceRegion(portrait, 6000, 4000, 90, exifFlipped = true))
    }

    /** C-13：書き出しの描き方。読んだ範囲の点が、枠の左上を原点とした書き出しの点へ移る */
    @Test
    fun 書き出しの変換() {
        fun map(t: Affine, x: Float, y: Float) = t.map(x, y).let { Math.round(it.first) to Math.round(it.second) }
        // 回転なし：枠の左上（元のファイルの 2000, 1000）が原点に来る。読んだ範囲の左上がそこ
        val s = landscape.copy(crop = CropRect(-0.25f, -0.25f, 0.25f, 0.25f))
        val plain = EditGeometry.cropTransform(s, 0f, false, originX = -1000f, originY = -1000f, srcScale = 1f, unit = 4000f, outScale = 1f)
        assertEquals(0 to 0, map(plain, 0f, 0f))
        assertEquals(2000 to 2000, map(plain, 2000f, 2000f))
        // 1/2 に縮めて読んだとき：読んだ絵の 1 px は元の 2 px、書き出しも 1/2
        val half = EditGeometry.cropTransform(s, 0f, false, originX = -1000f, originY = -1000f, srcScale = 2f, unit = 4000f, outScale = 0.5f)
        assertEquals(1000 to 1000, map(half, 1000f, 1000f))
        // 保存の向きが 90°（6000×4000 のファイルで、正立は 4000×6000）：ファイルの左上は、正立の右上
        val portrait = EditGeometry.initial(4000f / 6000)
        val turned = EditGeometry.cropTransform(portrait, 90f, false, originX = -3000f, originY = -2000f, srcScale = 1f, unit = 6000f, outScale = 1f)
        assertEquals(4000 to 0, map(turned, 0f, 0f))
        // 向き 7（反転して 90°）：ファイルの左上は、正立の右下
        val transverse = EditGeometry.cropTransform(portrait, 90f, true, originX = -3000f, originY = -2000f, srcScale = 1f, unit = 6000f, outScale = 1f)
        assertEquals(4000 to 6000, map(transverse, 0f, 0f))
    }

    @Test
    fun 傾けたときに読む範囲は枠を囲む四角() {
        val tilted = EditGeometry.setAngle(landscape, 10f)
        val r = EditGeometry.sourceRegion(tilted, 6000, 4000, 0)
        assertTrue(r[0] >= 0 && r[1] >= 0 && r[2] <= 6000 && r[3] <= 4000)
        assertTrue("枠より広く読む", r[2] - r[0] > Math.round(tilted.crop.width * 4000))
    }

    @Test
    fun 大きすぎるときは縮めて読む() {
        assertEquals(1, EditGeometry.sampleSize(6000, 4000, 6000, 4000, 200L shl 20))
        assertEquals(2, EditGeometry.sampleSize(6000, 4000, 6000, 4000, 100L shl 20))
    }

    @Test
    fun 変えたかどうか() {
        assertTrue(landscape.sameAs(EditGeometry.initial(1.5f)))
        assertFalse(landscape.sameAs(EditGeometry.setAngle(landscape, 2f)))
        assertFalse(landscape.sameAs(EditGeometry.rotateLeft(landscape)))
    }

    /**
     * C-15：保存の向き（1〜8：0・90・180・270° と反転の有無）× 90° 回転 × 角度のどの組み合わせでも、
     * 書き出しの変換（cropTransform）で枠の四隅に来る元のファイルの点が、読む範囲（sourceRegion）とファイルの中にある
     */
    @Test
    fun 向きと回転と角度のどの組み合わせでも_書き出しの四隅は読む範囲の中() {
        val rawW = 6000
        val rawH = 4000
        for (exifRotation in listOf(0, 90, 180, 270)) for (flipped in listOf(false, true)) {
            val upright = if (exifRotation % 180 == 0) rawW to rawH else rawH to rawW
            val unit = upright.second.toFloat()
            for (turns in 0..3) for (angle in listOf(0f, 7.5f, -12f)) {
                var s = EditGeometry.initial(upright.first.toFloat() / upright.second)
                repeat(turns) { s = EditGeometry.rotateLeft(s) }
                s = EditGeometry.setAngle(s, angle)
                // 枠を左上の四分の一に寄せる（中心からずらして、向きの取り違えが出るように）
                s = s.copy(crop = s.crop.scaledAround(s.crop.left, s.crop.top, 0.5f))
                val case = "向き $exifRotation° 反転 $flipped 回転 $turns 角度 $angle"
                assertTrue(case, EditGeometry.fits(s))

                val region = EditGeometry.sourceRegion(s, rawW, rawH, exifRotation, flipped)
                val t = EditGeometry.cropTransform(
                    s, EditGeometry.totalRotation(s, exifRotation), flipped,
                    originX = -rawW / 2f, originY = -rawH / 2f, srcScale = 1f, unit = unit, outScale = 1f,
                )
                val inv = inverse(t)
                val w = s.crop.width * unit
                val h = s.crop.height * unit
                for ((x, y) in listOf(0f to 0f, w to 0f, 0f to h, w to h)) {
                    val (fx, fy) = inv.map(x, y)
                    assertTrue("$case：($fx, $fy) がファイルの中", fx in -1f..rawW + 1f && fy in -1f..rawH + 1f)
                    assertTrue(
                        "$case：($fx, $fy) が読む範囲 ${region.toList()} の中",
                        fx in region[0] - 1f..region[2] + 1f && fy in region[1] - 1f..region[3] + 1f,
                    )
                }
            }
        }
    }

    private fun inverse(t: Affine): Affine {
        val det = t.a * t.d - t.b * t.c
        return Affine(
            a = t.d / det, b = -t.b / det, c = -t.c / det, d = t.a / det,
            e = (t.c * t.f - t.d * t.e) / det, f = (t.b * t.e - t.a * t.f) / det,
        )
    }
}
