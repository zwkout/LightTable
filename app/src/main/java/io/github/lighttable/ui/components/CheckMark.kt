package io.github.lighttable.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.animatedColor

/** 丸いチェック（選択中はアクセント色の丸に白いチェック、未選択は枠だけ）。インポートの選択の印と同じ形 */
@Composable
fun CheckMark(checked: Boolean, modifier: Modifier = Modifier) {
    val colors = LtTheme.colors
    // 選ぶと丸が塗られ、チェックが線で書かれる
    val fill = animatedColor(if (checked) colors.accent else colors.accent.copy(alpha = 0f), "checkFill")
    // 未選択は枠だけで状態を伝えるので、白地で 3:1 以上の色にする（MASTER 8 章）
    val ring = animatedColor(if (checked) colors.accent else colors.inkMuted, "checkRing")
    Box(
        modifier
            .size(CheckMarkSize)
            .clip(CircleShape)
            .background(fill)
            .border(CHECK_RING, ring, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        RevealCheck(checked, CHECK_ICON)
    }
}

/**
 * 丸の中の白いチェック。選ぶと左から線で書かれ、外すと逆向きに消える（2026-12-27 に利用者が決めた。前は少し小さいところから現れていた）。
 * 丸いチェック・写真の角の印・インポートの全画面表示の選ぶ丸で同じ動きにする（I-27）
 */
@Composable
internal fun RevealCheck(checked: Boolean, size: Dp) {
    val drawn by animateFloatAsState(if (checked) 1f else 0f, tween(LtMotion.CHECK_DRAW, easing = LtMotion.strongDecelerate), label = "checkMark")
    val color = LtTheme.colors.onAccent
    Spacer(
        Modifier.size(size).drawWithCache {
            // 形は ic_check と同じ（24 のマスに、線の太さ 3）。線の途中まで描くため、ここで線を引く
            val unit = this.size.minDimension / 24f
            val line = Path().apply {
                moveTo(5f * unit, 12.5f * unit)
                lineTo(9.5f * unit, 17f * unit)
                lineTo(19f * unit, 7.5f * unit)
            }
            val measure = PathMeasure().apply { setPath(line, forceClosed = false) }
            val part = Path()
            val stroke = Stroke(3f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
            onDrawBehind {
                if (drawn <= 0f) return@onDrawBehind
                part.rewind()
                measure.getSegment(0f, measure.length * drawn, part, startWithMoveTo = true)
                drawPath(part, color, style = stroke)
            }
        },
    )
}

/** 丸の直径、縁の太さ、中のチェックの大きさ */
internal val CheckMarkSize = 22.dp
private val CHECK_RING = 2.dp
private val CHECK_ICON = 14.dp
