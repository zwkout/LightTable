package io.github.lighttable.ui.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.ui.components.LocalSplash
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.rememberAnimationsEnabled
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val COLUMNS = 3
private const val ROWS = 3

/** 写真の間。すき間が細いと、十字に交わる所に黒い点が見える（錯視）ので、広く空ける */
private val GAP = 24.dp

/** 絵の幅の上限 */
private val MAX_WIDTH = 320.dp

/** コマが 1 枚ずつ現れる動き：始まりのずれと、1 枚の長さ（ms）。ずれが短いと、9 枚がほぼ同時に現れて見える（2026-12-29 に 45 から延ばした） */
private const val APPEAR_STAGGER = 110L
private const val APPEAR_MS = 420

/** 印を付けていくコマの順番 */
private val markOrder = listOf(4, 2, 6, 8, 0, 5, 7, 3, 1)

/**
 * 初回画面の絵：ベタ焼き（コンタクトシート）。
 * 写真は README の絵と同じ、ぼかした 9 枚（drawable-nodpi/contact_sheet。3 列 × 3 段に並べた 1 枚の絵で、同じ並びに切り分けて描く）。
 * コマが 1 つずつ現れ、そのあとアクセント色の線が、赤いダーマトで印を付けるように 1 コマずつ囲む。
 * 飾りなので、読み上げの対象にしない。端末の「アニメーションを無効」では、止まった絵にする。
 */
@Composable
fun ContactSheet(modifier: Modifier = Modifier) {
    val colors = LtTheme.colors
    val animate = rememberAnimationsEnabled()
    val splash = LocalSplash.current
    val photos = ImageBitmap.imageResource(R.drawable.contact_sheet)
    val clip = remember { Path() }
    val appear = remember { List(COLUMNS * ROWS) { Animatable(if (animate) 0f else 1f) } }
    val trace = remember { Animatable(if (animate) 0f else 1f) }
    val fade = remember { Animatable(1f) }
    var marked by remember { mutableIntStateOf(markOrder.first()) }

    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        // 起動画面の裏で現れ終わらないように、消え始めてから 1 枚目を出す
        splash?.awaitLeaving()
        coroutineScope {
            appear.forEachIndexed { i, a ->
                launch {
                    delay(i * APPEAR_STAGGER)
                    a.animateTo(1f, tween(APPEAR_MS, easing = LinearOutSlowInEasing))
                }
            }
        }
        var step = 0
        while (true) {
            marked = markOrder[step % markOrder.size]
            fade.snapTo(1f)
            trace.snapTo(0f)
            trace.animateTo(1f, tween(750, easing = FastOutSlowInEasing))
            delay(1600)
            fade.animateTo(0f, tween(350))
            delay(250)
            step++
        }
    }

    Canvas(
        modifier
            .widthIn(max = MAX_WIDTH)
            .aspectRatio(sheetAspect())
            .clearAndSetSemantics { },
    ) {
        val gap = GAP.toPx()
        val tileW = (size.width - gap * (COLUMNS - 1)) / COLUMNS
        val tileH = tileW * 2f / 3f
        val radius = CornerRadius(4.dp.toPx())
        val src = IntSize(photos.width / COLUMNS, photos.height / ROWS)
        fun origin(i: Int) = Offset((i % COLUMNS) * (tileW + gap), (i / COLUMNS) * (tileH + gap))

        appear.forEachIndexed { i, a ->
            val p = a.value
            if (p <= 0f) return@forEachIndexed
            val o = origin(i) + Offset(0f, (1f - p) * 8.dp.toPx())
            clip.rewind()
            clip.addRoundRect(RoundRect(Rect(o, Size(tileW, tileH)), radius))
            clipPath(clip) {
                drawImage(
                    photos,
                    srcOffset = IntOffset(i % COLUMNS * src.width, i / COLUMNS * src.height),
                    srcSize = src,
                    dstOffset = IntOffset(floor(o.x).toInt(), floor(o.y).toInt()),
                    // 端数で縁に地の色が出ないよう、1px 大きく描いて切り抜く
                    dstSize = IntSize(ceil(tileW).toInt() + 1, ceil(tileH).toInt() + 1),
                    alpha = p,
                    filterQuality = FilterQuality.Medium,
                )
            }
        }

        // 印：コマより少し大きい角丸の四角を、線でなぞる
        val pad = 5.dp.toPx()
        val o = origin(marked)
        val ring = Path().apply {
            addRoundRect(RoundRect(o.x - pad, o.y - pad, o.x + tileW + pad, o.y + tileH + pad, CornerRadius(8.dp.toPx())))
        }
        val measure = PathMeasure().apply { setPath(ring, false) }
        val part = Path()
        measure.getSegment(0f, measure.length * trace.value, part, true)
        drawPath(part, colors.accent, alpha = fade.value, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** 幅に対する高さ（3:2 のコマと [GAP] の間隔。幅 [MAX_WIDTH] のときの値で決める） */
private fun sheetAspect(): Float {
    val w = MAX_WIDTH.value
    val tileW = (w - GAP.value * (COLUMNS - 1)) / COLUMNS
    val h = ROWS * tileW * 2f / 3f + GAP.value * (ROWS - 1)
    return w / h
}
