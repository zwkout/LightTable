package io.github.lighttable.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow

/**
 * 1 行の文字。text が幅に入らないときだけ、短い言い方 short に替える（文字を大きくしたとき。「n 枚の写真を選択中」と「n 枚を選択中」）。
 * それでも入らなければ「…」で縮める
 */
@Composable
fun FitText(text: String, short: String, modifier: Modifier = Modifier, style: TextStyle, color: Color) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val max = constraints.maxWidth
        val fits = remember(text, style, max, LocalDensity.current, measurer) {
            measurer.measure(text, style, softWrap = false, maxLines = 1).size.width <= max
        }
        Text(if (fits) text else short, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
