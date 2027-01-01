package io.github.lighttable.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.ui.theme.LightTableTheme
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.animatedColor

/**
 * フィルターチップ（インポートの「すべて」「新規のみ」）。
 * 見た目は高さ 34 のピル、タップ領域は高さ 44。選択中は Ink の地に白文字、未選択は SurfaceVariant の地。
 * 押したときの影は出さない（選ぶと地の色が動く。MASTER 4.1）。
 */
@Composable
fun LtFilterChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LtTheme.colors
    val focus = remember { MutableInteractionSource() }
    Box(
        modifier
            .heightIn(min = LtTheme.dimens.touchTarget)
            .selectable(selected = selected, interactionSource = focus, indication = null, role = Role.Tab, onClick = onClick)
            .padding(horizontal = FILTER_CHIP_SIDE),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            Modifier
                .indication(focus, pillFocusRing())
                .heightIn(min = LtTheme.dimens.filterChip)
                .clip(LtTheme.shapes.pill)
                .background(animatedColor(if (selected) colors.ink else colors.surfaceVariant, "chipBg"))
                .padding(horizontal = FILTER_CHIP_PADDING)
                .wrapCenter(),
            style = LtTheme.typography.label,
            color = animatedColor(if (selected) colors.background else colors.ink, "chipFg"),
        )
    }
}

/**
 * タグチップの中身（見た目 32 のピル）。選択中は Ink の地、未選択は白の地に Outline の枠。
 * attention は、未選択の文字とアイコンをアクセント色にする（まだ決まっていない必須の値）。
 * maxLabelWidth を渡すと、長い名前を「…」で縮める。loading は名前の横に細い進捗バーを出す。
 */
@Composable
private fun TagChipBody(
    label: String,
    selected: Boolean,
    @DrawableRes leadingIcon: Int? = null,
    @DrawableRes trailingIcon: Int? = null,
    padding: PaddingValues = PaddingValues(horizontal = TAG_CHIP_SIDE),
    leadingSize: Dp = TAG_CHIP_ICON,
    attention: Boolean = false,
    maxLabelWidth: Dp = Dp.Unspecified,
    loading: Boolean = false,
    /** 選ぶチップのフォーカス。渡すと、フォーカスのあいだピルのまわりに枠を出す（押すチップは press から出す。MASTER 4.1） */
    focus: InteractionSource? = null,
    /** 押して何かをするチップの押下。渡すと、押したときの影をピルの中にだけ出す（MASTER 4.1）。押した位置はピルの中へ寄せてある */
    press: PressInside? = null,
) {
    val colors = LtTheme.colors
    val fg = animatedColor(if (selected) colors.background else if (attention) colors.accent else colors.ink, "tagFg")
    val ring = press?.source ?: focus
    Row(
        Modifier
            .then(if (ring != null) Modifier.indication(ring, pillFocusRing()) else Modifier)
            .heightIn(min = LtTheme.dimens.tagChip)
            // 押下の影は、Ink の地（付けたもの）では白にする（黒では見えないため）
            .then(if (press != null) Modifier.pressTo(press).pressShape(press.source, LtTheme.shapes.pill, if (selected) colors.background else Color.Unspecified) else Modifier.clip(LtTheme.shapes.pill))
            .background(animatedColor(if (selected) colors.ink else colors.background, "tagBg"))
            .border(BorderStroke(LtTheme.dimens.hairline, animatedColor(if (selected) colors.ink else colors.outline, "tagBorder")), LtTheme.shapes.pill)
            .padding(padding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (trailingIcon != null || leadingSize > TAG_CHIP_ICON) TAG_CHIP_GAP_WIDE else TAG_CHIP_GAP),
    ) {
        if (leadingIcon != null) Icon(painterResource(leadingIcon), null, Modifier.size(leadingSize), tint = fg)
        Text(label, Modifier.widthIn(max = maxLabelWidth), style = LtTheme.typography.chip, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (loading) LinearProgressIndicator(Modifier.size(width = CHIP_PROGRESS_WIDTH, height = LtTheme.dimens.progressBar), color = colors.accent, trackColor = colors.surfaceVariant)
        if (trailingIcon != null) Icon(painterResource(trailingIcon), null, Modifier.size(TAG_CHIP_ICON), tint = fg)
    }
}

/**
 * 選ぶタグチップ（インポートの機種の切り替え）。もう一度押すと選択を外せる。タップ領域は高さ 44。押したときの影は出さない（MASTER 4.1）。
 * 役割は Tab でなく Checkbox（Tab だと、選択中は読み上げで押せないものとして扱われ、外せない）
 */
@Composable
fun LtTagChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val focus = remember { MutableInteractionSource() }
    Box(
        modifier
            .heightIn(min = LtTheme.dimens.touchTarget)
            .toggleable(value = selected, interactionSource = focus, indication = null, role = Role.Checkbox, onValueChange = { onClick() })
            .padding(horizontal = LocalChipTouchInset.current),
        contentAlignment = Alignment.Center,
    ) {
        TagChipBody(label, selected, focus = focus)
    }
}

/** 付けたタグ（「京都 ×」）と、入れているあいだだけ出す絞り込み（インポートの「新規のみ ×」）。タップで外す。押したときの影はピルの中だけ。description は読み上げの名前 */
@Composable
fun LtRemovableTagChip(label: String, onRemove: () -> Unit, modifier: Modifier = Modifier, description: String = stringResource(R.string.cd_remove_tag, label)) {
    val press = remember { MutableInteractionSource() }
    val inside = rememberPressInside(press)
    Box(
        modifier
            .heightIn(min = LtTheme.dimens.touchTarget)
            .clickable(press, indication = null, role = Role.Button, onClick = onRemove)
            .pressFrom(inside)
            .semantics { contentDescription = description }
            .padding(horizontal = LocalChipTouchInset.current),
        contentAlignment = Alignment.Center,
    ) {
        TagChipBody(label, selected = true, trailingIcon = R.drawable.ic_close_bold, padding = PaddingValues(start = TAG_CHIP_SIDE, end = TAG_CHIP_ICON_SIDE), press = inside)
    }
}

/** 「＋ タグ」チップ。押したときの影はピルの中だけ */
@Composable
fun LtAddTagChip(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val press = remember { MutableInteractionSource() }
    val inside = rememberPressInside(press)
    Box(
        modifier
            .heightIn(min = LtTheme.dimens.touchTarget)
            .clickable(press, indication = null, role = Role.Button, onClick = onClick)
            .pressFrom(inside)
            .padding(horizontal = LocalChipTouchInset.current),
        contentAlignment = Alignment.Center,
    ) {
        TagChipBody(label, selected = false, leadingIcon = R.drawable.ic_plus_bold, press = inside)
    }
}

/**
 * 下部バーの欄のチップ（インポートの取り込み先・位置）。タグのチップと同じ形で、左に線のアイコンを置く。
 * - 選ぶ前・選び直せる値：白の地に枠。タップで選ぶ
 * - set（付けたもの）：Ink の地に ×。タップで外す（付けたタグと同じ）。clearDescription は読み上げの名前
 * - attention：まだ決まっていない必須の値（取り込み先）。文字とアイコンをアクセント色に
 * - loading：名前の横に細い進捗バー
 * 押したときの影は、ピルの中だけ（タップ領域の上下の透明な部分には出さない。MASTER 4.1）
 */
@Composable
fun LtFieldChip(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    set: Boolean = false,
    attention: Boolean = false,
    loading: Boolean = false,
    clearDescription: String? = null,
) {
    val press = remember { MutableInteractionSource() }
    val inside = rememberPressInside(press)
    Box(
        modifier
            .heightIn(min = LtTheme.dimens.touchTarget)
            .clickable(press, indication = null, role = Role.Button, onClick = onClick)
            .pressFrom(inside)
            .then(if (set && clearDescription != null) Modifier.semantics { contentDescription = clearDescription } else Modifier)
            .padding(horizontal = LocalChipTouchInset.current),
        contentAlignment = Alignment.Center,
    ) {
        TagChipBody(
            label,
            selected = set,
            leadingIcon = icon,
            trailingIcon = if (set) R.drawable.ic_close_bold else null,
            padding = PaddingValues(start = TAG_CHIP_ICON_SIDE, end = if (set) TAG_CHIP_ICON_SIDE else TAG_CHIP_SIDE),
            leadingSize = FIELD_CHIP_ICON,
            attention = attention,
            maxLabelWidth = LocalChipLabelMax.current,
            loading = loading,
            press = inside,
        )
    }
}

/** フィルターチップの、押せる範囲の左右の余白と、ピルの中の左右の余白 */
private val FILTER_CHIP_SIDE = 4.dp
private val FILTER_CHIP_PADDING = 14.dp

/** タグチップのピルの左右の余白（文字の側・アイコンの側）と、アイコンの大きさ */
private val TAG_CHIP_SIDE = 12.dp
private val TAG_CHIP_ICON_SIDE = 10.dp
private val TAG_CHIP_ICON = 12.dp

/** タグチップの中の間（アイコンが大きいとき・× があるときは広く） */
private val TAG_CHIP_GAP = 4.dp
private val TAG_CHIP_GAP_WIDE = 6.dp

/** 欄のチップの左のアイコンの大きさ */
private val FIELD_CHIP_ICON = 15.dp

/**
 * 欄のチップの名前の幅の上限。横に流れる行（ChipRow）では外し、文字を大きくしても「…」で切れないようにする（2026-12-29 に利用者が決めた）。
 * 折り返す列（ChipFlow）では、長い名前が列からはみ出さないように残す
 */
internal val LocalChipLabelMax = staticCompositionLocalOf { 160.dp }

/** チップの中の細い進捗バーの幅 */
private val CHIP_PROGRESS_WIDTH = 28.dp

@Preview
@Composable
private fun ChipsPreview() = LightTableTheme {
    Column(Modifier.background(LtTheme.colors.background).padding(12.dp)) {
        Row {
            LtFilterChip("すべて", selected = true, onClick = {})
            LtFilterChip("新規のみ", selected = false, onClick = {})
        }
        Row {
            listOf("すべて", "京都", "ベスト").forEachIndexed { i, t -> LtTagChip(t, selected = i == 1, onClick = {}) }
        }
        Row {
            LtRemovableTagChip("京都", onRemove = {})
            LtAddTagChip("タグ", onClick = {})
        }
        Row {
            LtFieldChip(R.drawable.ic_folder, "Camera", onClick = {})
            LtFieldChip(R.drawable.ic_pin, "位置を付ける", onClick = {})
            LtFieldChip(R.drawable.ic_pin, "Timeline.json", onClick = {}, set = true)
        }
    }
}
