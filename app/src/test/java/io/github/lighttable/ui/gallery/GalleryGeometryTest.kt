package io.github.lighttable.ui.gallery

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lighttable.ui.gallery.GalleryLayout.Block
import io.github.lighttable.ui.theme.LtDimens
import org.junit.Assert.assertEquals
import org.junit.Test

/** ギャラリーの寸法の計算（Android に依らない関数。棚卸し G-13） */
class GalleryGeometryTest {

    private val d = LtDimens()
    private val width = 412.dp

    private fun near(expected: Dp, actual: Dp, what: String = "") = assertEquals(what, expected.value, actual.value, 0.01f)

    @Test
    fun 収める大きさは_高さか幅の狭いほうに合わせる() {
        val (w, h) = fitPhoto(2f, maxHeight = 100.dp, maxWidth = 150.dp)
        near(150.dp, w)
        near(75.dp, h)
        val (w2, h2) = fitPhoto(0.5f, maxHeight = 100.dp, maxWidth = 150.dp)
        near(50.dp, w2)
        near(100.dp, h2)
        // 比率の分からない写真（0）は正方形として扱う
        near(100.dp, fitPhoto(0f, 100.dp, 150.dp).first)
    }

    @Test
    fun 横の画面の写真の高さは_上下の余白とキャプションを引いた残り() {
        val s = Spread.of(width = 800.dp, height = 400.dp, topInset = 0.dp, bottomInset = 0.dp, gutter = d.galleryGutter, captionGap = d.galleryCaptionGap)
        near(400.dp - s.top - d.galleryCaptionGap - CAPTION_LINES - s.bottom, s.photo)
        near(800.dp - d.galleryGutter * 2, s.maxPhotoWidth)
        // 選択中のヘッダーとバーが重なる分だけ、写真を縮める
        val sel = Spread.of(800.dp, 400.dp, topInset = 50.dp, bottomInset = 65.dp, gutter = d.galleryGutter, captionGap = d.galleryCaptionGap)
        near(s.photo - 115.dp, sel.photo)
        near(s.top + 50.dp, sel.top)
    }

    @Test
    fun とても低い窓でも写真を潰さない() {
        val s = Spread.of(800.dp, 100.dp, 0.dp, 0.dp, d.galleryGutter, d.galleryCaptionGap)
        near(120.dp, s.photo)
    }

    @Test
    fun 縦の全幅は_左右の余白を残し_上に時刻の場所を空ける() {
        val g = blockGeometry(Block.FullWidth(0), listOf(1.5f), null, width, d)
        val box = g.normal.single()
        near(d.galleryGutter, box.x)
        near(TIME_SPACE, box.y)
        near(width - d.galleryGutter * 2, box.w)
        near(box.w / 1.5f, box.h)
    }

    @Test
    fun 縦の2枚並びは_2対3の枠に並べる() {
        val g = blockGeometry(Block.Pair(0, 1), listOf(2f / 3f, 2f / 3f), null, width, d)
        val bw = (width - d.galleryGutter * 2 - d.galleryPairGap) / 2
        near(d.galleryGutter, g.normal[0].x)
        near(d.galleryGutter + bw + d.galleryPairGap, g.normal[1].x)
        near(bw / PAIR_ASPECT, g.normal[0].h)
    }

    @Test
    fun 選択中は_どの写真も同じ3対2の枠に縦に積む() {
        val g = blockGeometry(Block.Pair(0, 1), listOf(2f / 3f, 1.5f), null, width, d)
        val cw = width - d.galleryGutter * 2
        val ch = cw / UNIFORM_ASPECT
        near((ch + d.galleryPairGap) * 2, g.uniformMain)
        // 縦長は枠の高さに収め、横に真ん中へ。2 枚目は 1 枚目の枠の下
        near(ch, g.uniform[0].h)
        near(d.galleryGutter + (cw - g.uniform[0].w) / 2, g.uniform[0].x)
        near(ch + d.galleryPairGap, g.uniform[1].y)
        // 動きの途中の位置は、ふだんと選択中のあいだ
        near((g.normal[1].y + g.uniform[1].y) / 2, g.photoMain(1, 0.5f, horizontal = false))
    }
}
