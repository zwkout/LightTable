package io.github.lighttable.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.lighttable.ui.theme.LtTheme

/**
 * アイコンだけのボタンを長押ししたときに出す、ひと言の名前（MASTER 4.2）。
 * 上のバーのボタンは下に、下の操作バーのボタンは上に出す。指を離すと少しして消える
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LtTooltip(text: String, modifier: Modifier = Modifier, above: Boolean = false, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            if (above) TooltipAnchorPosition.Above else TooltipAnchorPosition.Below,
        ),
        tooltip = {
            PlainTooltip(containerColor = LtTheme.colors.ink, contentColor = LtTheme.colors.background) {
                Text(text, style = LtTheme.typography.label)
            }
        },
        state = rememberTooltipState(),
        modifier = modifier,
        content = content,
    )
}
