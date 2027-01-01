package io.github.lighttable.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.ui.theme.LightTableTheme
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.animatedFloat

/**
 * アイコンだけのボタン。タップ領域 44dp、アイコン 22dp。contentDescription は必須。
 * 長押しすると、名前（contentDescription）をひと言で出す（LtTooltip。下のほうのボタンは tooltipAbove で上に出す）。
 * 押したときの影は、直径 44 の丸（MASTER 4.1）。色は tint（黒地では onViewer を渡す）。押せないときは disabled の色になる
 * touchPadding を渡すと、その余白も押せる範囲に入れる（大きさに数える。下の段の下の余白など。丸の影はアイコンを中心にしたまま）
 */
@Composable
fun LtIconButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = LtTheme.colors.ink,
    iconSize: Dp = LtTheme.dimens.icon,
    enabled: Boolean = true,
    tooltipAbove: Boolean = false,
    touchPadding: PaddingValues = NoTouchExtra,
) {
    val press = remember { MutableInteractionSource() }
    // 押せないときは disabled の色へなめらかに変える（MASTER 4.1）。押せるときは渡された色にすぐ従う
    val off = animatedFloat(if (enabled) 0f else 1f, label = "iconButtonDisabled")
    val color = if (off == 0f) tint else lerp(tint, LtTheme.colors.disabled, off)
    LtTooltip(contentDescription, above = tooltipAbove, modifier = modifier) {
        Box(
            Modifier
                .clickable(
                    interactionSource = press,
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                    onClickLabel = contentDescription,
                    onClick = onClick,
                )
                .padding(touchPadding)
                .size(LtTheme.dimens.touchTarget)
                .indication(press, circleRipple(LtTheme.dimens.touchTarget)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), contentDescription, Modifier.size(iconSize), tint = color)
        }
    }
}

/**
 * ホームのヘッダー：ロゴと、右に画面の操作（actions）・設定。
 * タブごとの操作（＋、並び替え）も、設定と同じ行に並べる（タブの行に置くと、設定と縦に並んで見えるため。2026-11-10）
 */
@Composable
fun LtHomeHeader(
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.padding(start = LtTheme.dimens.listGutter, top = HOME_HEADER_TOP, end = HOME_HEADER_END, bottom = HOME_HEADER_BOTTOM),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_logo), null, Modifier.size(LtTheme.dimens.icon), tint = LtTheme.colors.ink)
        Spacer(Modifier.width(LOGO_GAP))
        Text(
            stringResource(R.string.app_name),
            Modifier.weight(1f).semantics { heading() },
            style = LtTheme.typography.logo,
            color = LtTheme.colors.ink,
        )
        actions()
        LtIconButton(R.drawable.ic_settings, stringResource(R.string.cd_settings), onSettings)
    }
}

/**
 * 下層のヘッダー：戻る、タイトル＋等幅のサブ表示、右にアイコン。
 * subtitle に空文字を渡すと、サブ表示の行の高さだけを空ける（切り替えても下の行が動かないように）。
 * titleAlpha でタイトルとサブ表示を薄くできる（場所は残る）。左のアイコンは navIcon で替えられる（選択をやめる ×）。
 * onBack が null なら左のアイコンを出さず、タイトルを本文の左端にそろえる（下の操作で画面を閉じるとき）。
 * titleStyle は、地名の取れない場所の緯度・経度を等幅で出すときだけ替える（SPEC 8.7）。
 */
@Composable
fun LtSubHeader(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    titleAlpha: Float = 1f,
    @DrawableRes navIcon: Int = R.drawable.ic_back,
    navDescription: String = stringResource(R.string.cd_back),
    titleStyle: TextStyle = LtTheme.typography.screenTitle,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.padding(start = SUB_HEADER_SIDE, top = SUB_HEADER_TOP, end = SUB_HEADER_SIDE, bottom = SUB_HEADER_BOTTOM),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SUB_HEADER_GAP),
    ) {
        if (onBack != null) LtIconButton(navIcon, navDescription, onBack) else Spacer(Modifier.width(NO_BACK_START))
        Column(Modifier.weight(1f).alpha(titleAlpha)) {
            Text(
                title,
                Modifier.semantics { heading() },
                style = titleStyle,
                color = LtTheme.colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(subtitle, style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        actions()
    }
}

/** ホームのヘッダーの上・右・下の余白（左はリストの余白）と、ロゴと名前の間 */
private val HOME_HEADER_TOP = 20.dp
private val HOME_HEADER_END = 8.dp
private val HOME_HEADER_BOTTOM = 8.dp
private val LOGO_GAP = 10.dp

/** 下層のヘッダーの左右・上・下の余白、並びの間、戻るがないときの左の空き */
private val SUB_HEADER_SIDE = 4.dp
private val SUB_HEADER_TOP = 12.dp
private val SUB_HEADER_BOTTOM = 4.dp
private val SUB_HEADER_GAP = 4.dp
private val NO_BACK_START = 8.dp

@Preview(widthDp = 412)
@Composable
private fun HeadersPreview() = LightTableTheme {
    Column(Modifier.background(LtTheme.colors.background)) {
        LtHomeHeader(onSettings = {})
        LtSubHeader("インポート", onBack = {}, subtitle = "Camera · 36 枚") {
            LtIconButton(R.drawable.ic_more, stringResource(R.string.cd_more), {})
        }
        LtSubHeader("Camera", onBack = {}, subtitle = "142 枚 · タグ「京都」") {
            LtIconButton(R.drawable.ic_select, stringResource(R.string.cd_select_mode), {})
            LtIconButton(R.drawable.ic_more, stringResource(R.string.cd_more), {})
        }
    }
}
