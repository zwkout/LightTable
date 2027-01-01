package io.github.lighttable.ui.components

import io.github.lighttable.ui.theme.LtMotion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.Alignment
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Row
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandVertically
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import io.github.lighttable.ui.theme.LtColors
import io.github.lighttable.ui.theme.LtDimens
import io.github.lighttable.ui.theme.LtShapes
import io.github.lighttable.ui.theme.LtTheme

/** お知らせのカード（権限が足りないときなど）。SD 通知カードと同じ地と角丸。題名とボタンだけ */
@Composable
fun NoticeCard(title: String, actionLabel: String, onAction: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .noticeCardFrame(LtTheme.dimens, LtTheme.shapes, LtTheme.colors)
            .padding(LtTheme.dimens.cardPadding),
        verticalArrangement = Arrangement.spacedBy(NOTICE_GAP),
    ) {
        Text(title, style = LtTheme.typography.sectionTitle, color = LtTheme.colors.ink)
        LtPrimaryButton(actionLabel, onAction, Modifier.padding(top = NOTICE_GAP), size = LtButtonSize.Small)
    }
}

/** 画面の中に出すエラー：1 行の文と、次の操作（「もう一度」「閉じる」など） */
data class ErrorMessage(val text: String, val action: String, val onAction: () -> Unit)

/**
 * エラーの帯。起きた画面の中に出し、操作を押すか、直るまで残す（Toast は使わない。MASTER 4.1。2026-12-29 に利用者が決めた）。
 * surface の地に角丸 card。左に文、右にアクセントの文字ボタン。出たときに読み上げる。error が null なら出さない
 */
@Composable
fun ErrorNotice(error: ErrorMessage?, modifier: Modifier = Modifier) {
    // 消えていくあいだも、出していた文のまま描く
    var last by remember { mutableStateOf(error) }
    if (error != null) last = error
    AnimatedVisibility(
        error != null,
        modifier,
        enter = fadeIn(tween(LtMotion.STANDARD)) + expandVertically(tween(LtMotion.STANDARD, easing = LtMotion.standardEasing)),
        exit = fadeOut(tween(LtMotion.EXIT)) + shrinkVertically(tween(LtMotion.EXIT, easing = LtMotion.standardEasing)),
    ) {
        val e = last ?: return@AnimatedVisibility
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = LtTheme.dimens.cardGutter, vertical = CARD_OUTER_VERTICAL)
                .clip(LtTheme.shapes.card)
                .background(LtTheme.colors.surface)
                .padding(start = LtTheme.dimens.cardPadding, end = ERROR_END),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                e.text,
                Modifier.weight(1f).padding(vertical = ERROR_TEXT_VERTICAL).semantics { liveRegion = LiveRegionMode.Polite },
                style = LtTheme.typography.body,
                color = LtTheme.colors.ink,
            )
            LtAccentTextButton(e.action, e.onAction)
        }
    }
}

/**
 * ライブラリに並んで出るカード（SD 通知カード・お知らせのカード）の枠：幅いっぱい、左右 cardGutter・上下 8 の外の余白、
 * 角丸 card、surface の地。中の余白はカードごとに足す（I-27。2 つのカードの枠を 1 か所に）。トークンは LtTheme から渡す
 */
internal fun Modifier.noticeCardFrame(dimens: LtDimens, shapes: LtShapes, colors: LtColors): Modifier = this
    .fillMaxWidth()
    .padding(horizontal = dimens.cardGutter, vertical = CARD_OUTER_VERTICAL)
    .clip(shapes.card)
    .background(colors.surface)

/** カードの外の上下の余白 */
private val CARD_OUTER_VERTICAL = 8.dp

/** エラーの帯の、文の上下の余白と、右の余白（ボタンの左右の余白 8 と足して、文字の右端を 16 にそろえる） */
private val ERROR_TEXT_VERTICAL = 10.dp
private val ERROR_END = 8.dp

/** 題名とボタンの間（並びの間とボタンの上の空きを足した分） */
private val NOTICE_GAP = 6.dp
