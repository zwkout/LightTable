package io.github.lighttable.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.ui.theme.LightTableTheme
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.animatedColor

enum class LtButtonSize { Large, Small }

/**
 * 主ボタン（アクセント色のピル）。
 * Large：高さ 52、文字 15/700（インポート、ウィジェット追加）。Small：高さ 44、文字 14/700（SD 通知の「取り込む」）。
 * 押しているあいだ、ピルが少し縮む（リップルも出す。並びは変わらない。MASTER 4.1。2026-12-27 に利用者が決めた）。
 * tight は左右の余白を詰める（Small だけ。写真を重ねた SD の通知カードで、枚数の文字の幅を残すため）。
 * touchExtra を渡すと、押せる範囲だけをピルの外へ広げる（下のバーの右や下の余白まで。見た目と並びは変わらない。押したときの影はピルの中だけ）
 */
@Composable
fun LtPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: LtButtonSize = LtButtonSize.Large,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    touchExtra: PaddingValues = NoTouchExtra,
    tight: Boolean = false,
) {
    val colors = LtTheme.colors
    val large = size == LtButtonSize.Large
    val press = remember { MutableInteractionSource() }
    // 押せる・押せないで地の色をなめらかに変える（MASTER 3.7）
    val fill = animatedColor(if (enabled) colors.accent else colors.disabled, "primaryFill")
    // ピルの外（広げた範囲）を押しても、影がすぐピルの中に出るように、押した位置をピルの中へ寄せる
    val inside = rememberPressInside(press)
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) LtMotion.BUTTON_PRESSED_SCALE else 1f, tween(LtMotion.PRESS, easing = LtMotion.strongDecelerate), label = "primaryScale",
    )
    Row(
        modifier
            .touchOutset(touchExtra)
            .clickable(press, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .pressFrom(inside)
            .padding(touchExtra)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(if (large) LtTheme.dimens.buttonLarge else LtTheme.dimens.buttonSmall)
            .clip(LtTheme.shapes.pill)
            .background(fill)
            .pressTo(inside)
            .indication(inside.source, LocalIndication.current)
            .padding(horizontal = if (large) PRIMARY_PADDING_LARGE else primaryButtonSide(tight)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PRIMARY_ICON_GAP, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(LtTheme.dimens.iconSmall), tint = colors.onAccent)
        Text(text, style = if (large) LtTheme.typography.buttonLarge else LtTheme.typography.buttonSmall, color = colors.onAccent)
    }
}

/**
 * 文字だけのボタン（アイコン付き可）。「＋ フォルダを表示」「枚数順 ⌄」など。高さ 44、13/500。
 * 押したときの影は、文字のまわりのピル（高さ 32）にだけ出す（MASTER 4.1）
 */
@Composable
fun LtTextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes leadingIcon: Int? = null,
    @DrawableRes trailingIcon: Int? = null,
    /** 無効なら、文字を disabled の色にし、押しても何もしない（読み上げでも無効と伝える） */
    enabled: Boolean = true,
) {
    val tint = animatedColor(if (enabled) LtTheme.colors.ink else LtTheme.colors.disabled, "textActionTint")
    PressPillBox(onClick, modifier, enabled) { press ->
        Row(
            Modifier
                .heightIn(min = LtTheme.dimens.pressPill)
                .pressShape(press, LtTheme.shapes.pill)
                .padding(horizontal = TEXT_ACTION_PADDING),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TEXT_ACTION_ICON_GAP),
        ) {
            if (leadingIcon != null) Icon(painterResource(leadingIcon), null, Modifier.size(TEXT_ACTION_ICON), tint = tint)
            // 文字を大きくしたときは、切らずに「…」で縮める（MASTER 10 章）
            Text(text, Modifier.weight(1f, fill = false), style = LtTheme.typography.label, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (trailingIcon != null) Icon(painterResource(trailingIcon), null, Modifier.size(TEXT_ACTION_ICON), tint = tint)
        }
    }
}

/** アクセント色の文字ボタン（「すべて選択」「選択解除」）。高さ 44、13/700。押したときの影は文字のまわりのピルだけ */
@Composable
fun LtAccentTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    PressPillBox(onClick, modifier) { press ->
        Text(
            text,
            Modifier
                .heightIn(min = LtTheme.dimens.pressPill)
                .pressShape(press, LtTheme.shapes.pill)
                .padding(horizontal = ACCENT_TEXT_PADDING)
                .wrapCenter(),
            style = LtTheme.typography.textAction,
            color = LtTheme.colors.accent,
            // 文字を大きくしたときは、折り返さずに「…」で縮める（LtTextAction と同じ。MASTER 10 章）
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 文字ボタンの押せる範囲（高さ 44 以上）。中身には押下の source を渡すので、中身のピルにだけ影を出す（pressShape）。
 * 文字を大きくして中身が 44 を越えたときは、中身の高さに合わせる
 */
@Composable
internal fun PressPillBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable (MutableInteractionSource) -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    Box(
        modifier
            .heightIn(min = LtTheme.dimens.touchTarget)
            .clickable(press, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content(press)
    }
}

/** 主ボタン（Small）の左右の余白。ボタンの幅を先に知りたいところ（SdNoticeCard）でも使う */
internal fun primaryButtonSide(tight: Boolean): Dp = if (tight) PRIMARY_PADDING_TIGHT else PRIMARY_PADDING_SMALL

/** 主ボタンの左右の余白（大・小・詰めた小）と、アイコンと文字の間 */
private val PRIMARY_PADDING_LARGE = 26.dp
private val PRIMARY_PADDING_SMALL = 18.dp
private val PRIMARY_PADDING_TIGHT = 14.dp
private val PRIMARY_ICON_GAP = 8.dp

/** 文字ボタンのピルの左右の余白、アイコンの大きさ、アイコンと文字の間 */
private val TEXT_ACTION_PADDING = 12.dp
private val TEXT_ACTION_ICON = 16.dp
private val TEXT_ACTION_ICON_GAP = 6.dp

/** アクセント色の文字ボタンのピルの左右の余白 */
private val ACCENT_TEXT_PADDING = 8.dp

@Preview
@Composable
private fun ButtonsPreview() = LightTableTheme {
    Column(Modifier.background(LtTheme.colors.background).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LtPrimaryButton("インポート", {}, icon = R.drawable.ic_download)
        LtPrimaryButton("インポート", {}, icon = R.drawable.ic_download, enabled = false)
        LtPrimaryButton("取り込む", {}, size = LtButtonSize.Small)
        LtTextAction("フォルダを表示", {}, leadingIcon = R.drawable.ic_plus)
        LtTextAction("枚数順", {}, trailingIcon = R.drawable.ic_chevron_down)
        LtAccentTextButton("すべて選択", {})
    }
}
