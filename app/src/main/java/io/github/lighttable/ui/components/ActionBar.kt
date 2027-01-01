package io.github.lighttable.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.animatedColor

/**
 * 下の操作バー（DESIGN.md 3「ビューアの操作バー」）：上に区切り線、高さ 64（下の余白 12 を含む）、アイコンボタンを均等に。文字は付けない。
 * ビューア（共有・編集・削除）と、写真一覧・ギャラリーの選択中（共有・タグ・アルバムに移す・削除）で使う。
 * ボタンはバーの幅を等分して並べる（元データの space-around と同じ位置）。
 * 大画面では、ボタンを幅 actionBarMaxWidth（560）の中に寄せて等分する。線と地は全幅のまま（SPEC 4.10）。
 */
@Composable
fun LtActionBar(modifier: Modifier = Modifier, buttons: @Composable RowScope.() -> Unit) {
    val window = LtTheme.window
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(BAR_DIVIDER).background(LtTheme.colors.divider))
        Row(
            Modifier.then(if (window.isLarge) Modifier.align(Alignment.CenterHorizontally).widthIn(max = window.actionBarMaxWidth) else Modifier)
                .fillMaxWidth().height(BAR_HEIGHT),
            content = buttons,
        )
    }
}

/**
 * 操作バーのボタン（アイコン 24）。押せないときは disabled の色で、読み上げでも押せないものとして読む。長押しで名前を出す。
 * [onBlocked] を渡すと、灰色のまま押せて、押せない理由を知らせられる（読み上げでも、押せるものとして読む）。
 * タップ領域は、バーを等分した 1 区画まるごと（ボタンの間と下の余白 12 も含む）。見た目の 56×48 だけだと、押し外しが多いため。
 * 押したときの影は、アイコンを中心にした直径 48 の丸（区画いっぱいには出さない。MASTER 4.1）
 */
@Composable
fun RowScope.LtActionButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit, enabled: Boolean = true, onBlocked: (() -> Unit)? = null) {
    val pressable = enabled || onBlocked != null
    val tint = animatedColor(if (enabled) LtTheme.colors.ink else LtTheme.colors.disabled, "actionTint")
    val interaction = remember { MutableInteractionSource() }
    // 長押しすると、名前をボタンの上にひと言で出す。
    // TooltipBox は中でもう 1 段 Box をかぶせるので、weight は外側の Box に付ける（直に渡すと Row に届かない）。
    // TooltipBox の長押しを受ける所は、押す所とは別の「使える」ものとして読まれるので、押せないときはそこも押せないと読ませる
    // （上限で灰色にしたボタンが、TalkBack に押せることになっていた。G-22）
    Box(Modifier.weight(1f).fillMaxHeight()) { LtTooltip(label, Modifier.fillMaxSize().semantics { if (!pressable) disabled() }, above = true) {
        Box(
            Modifier.fillMaxSize().clickable(
                interactionSource = interaction,
                indication = null,
                enabled = pressable,
                role = Role.Button,
                onClickLabel = label,
                onClick = { if (enabled) onClick() else onBlocked?.invoke() },
            ).padding(bottom = BAR_BOTTOM_PADDING),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(ACTION_RIPPLE).indication(interaction, circleRipple(ACTION_RIPPLE)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(icon), label, Modifier.size(LtTheme.dimens.actionIcon), tint = tint)
            }
        }
    } }
}

/** 操作バーの高さ（下の余白を含む）と、下の余白 */
private val BAR_HEIGHT = 64.dp
private val BAR_BOTTOM_PADDING = 12.dp

/** 操作バーの上の区切り線の太さ */
private val BAR_DIVIDER = 1.dp

/**
 * 操作バー全体の高さ（区切り線 1 と 64。ナビゲーションバーの分は含まない）。
 * バーを一覧の上に重ねる画面は、選択中にこの分を一覧の下に空ける（写真一覧・ギャラリー）
 */
val LtActionBarHeight: Dp = BAR_DIVIDER + BAR_HEIGHT

/** 押したときの丸の直径 */
private val ACTION_RIPPLE = 48.dp
