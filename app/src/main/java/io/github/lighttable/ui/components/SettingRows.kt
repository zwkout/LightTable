package io.github.lighttable.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.annotation.DrawableRes
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.ui.theme.LightTableTheme
import io.github.lighttable.ui.theme.LtTheme

// 設定画面の部品。見出しの上は 24（MASTER 3.6）、行は 56dp

/** 行の左のアイコン（22）と名前の間 */
internal val ICON_GAP = 16.dp

/** 行の左のアイコン（線。飾りなので読み上げない） */
@Composable
internal fun SettingsIcon(@DrawableRes icon: Int, modifier: Modifier = Modifier) {
    Icon(painterResource(icon), null, modifier.size(LtTheme.dimens.icon), tint = LtTheme.colors.ink)
}

/** 設定のまとまりの見出し（15/700）。設定の最初の画面は、面でまとめるので SettingsGroupTitle を使う（SettingTiles.kt） */
@Composable
fun SettingsSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier
            .fillMaxWidth()
            .padding(start = LtTheme.dimens.listGutter, end = LtTheme.dimens.listGutter, top = SECTION_TITLE_TOP, bottom = SECTION_TITLE_BOTTOM)
            .semantics { heading() },
        style = LtTheme.typography.sectionTitle,
        color = LtTheme.colors.ink,
    )
}

/**
 * 設定の行。subtitle は名前の下（等幅。パスなど）、value は右端（等幅。バージョンなど）。
 * onClick があれば押せる行にして、右に「›」を出す。attention は、subtitle をアクセント色にする（まだ決まっていない必須の値。欄のチップと同じ）。
 */
@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    attention: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = LtTheme.dimens.listRow)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = LtTheme.dimens.listGutter, vertical = ROW_PADDING_V),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SETTING_ROW_GAP),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = LtTheme.typography.listTitle, color = LtTheme.colors.ink)
            if (subtitle != null) {
                Text(subtitle, style = LtTheme.typography.meta, color = if (attention) LtTheme.colors.accent else LtTheme.colors.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (value != null) Text(value, style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted)
        if (onClick != null) RowChevron()
    }
}

/**
 * 押せる行の右端の「›」（18）。絵は枠の中で左に寄っている（右に約 6 の空き）ので、その分だけ右へずらし、
 * 絵の右端を、同じ列の値（バージョン）・セグメントの右端（行の右の余白 20 の内側）にそろえる（2026-11-14）
 */
@Composable
internal fun RowChevron() {
    Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.offset(x = CHEVRON_INSET).size(LtTheme.dimens.iconSmall), tint = LtTheme.colors.inkMuted)
}

/** ic_chevron_right を 18 で描いたときの、絵の右端から枠の右端までの空き（線の太さの分を少し残す） */
private val CHEVRON_INSET = 5.5.dp

/** 見出しの上・下の余白 */
internal val SECTION_TITLE_TOP = 24.dp
internal val SECTION_TITLE_BOTTOM = 8.dp

/** 行の上下の余白と、並びの間 */
internal val ROW_PADDING_V = 8.dp
internal val SETTING_ROW_GAP = 12.dp

/** SettingsSegment の名前とセグメントの間 */
private val SEGMENT_TITLE_GAP = 10.dp

/** SettingsSegment の上下の余白 */
private val SEGMENT_PADDING_V = 8.dp

/**
 * 全幅のセグメントで選ぶ設定（ウィジェットの設定）。title がなければ、見出しの下にセグメントだけ
 */
@Composable
fun SettingsSegment(
    title: String?,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = LtTheme.dimens.listGutter, vertical = SEGMENT_PADDING_V),
        verticalArrangement = Arrangement.spacedBy(SEGMENT_TITLE_GAP),
    ) {
        if (title != null) Text(title, style = LtTheme.typography.listTitle, color = LtTheme.colors.ink)
        // 上下の余白まで押せるようにして、前後の行との間に押せない帯を作らない（見た目は同じ。2026-11-17。MASTER 4.3）
        LtPillSegment(options, selectedIndex, onSelect, touchExtra = PaddingValues(vertical = SEGMENT_PADDING_V))
    }
}

/**
 * オン・オフを切り替える設定の行（ウィジェットの「モノクロ」など）。行のどこを押しても切り替わる（読み上げは Switch の役割と状態）。
 * スイッチは Material 3 の Switch を LtTheme の色で：オンはアクセントの地に白いつまみ、オフは surfaceVariant の地に
 * inkMuted の枠とつまみ（枠だけで状態を伝えるので、白地で 3:1 以上の色。MASTER 8 章）
 * gapAbove は、行の上に空ける間。押せる範囲にも入れる（前の部品との間に押せない帯を作らない。押したときの影は行の中だけ。MASTER 4.3）
 */
@Composable
fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    gapAbove: Dp = 0.dp,
) {
    val press = remember { MutableInteractionSource() }
    val inside = rememberPressInside(press)
    val gap = PaddingValues(top = gapAbove)
    Row(
        modifier
            .fillMaxWidth()
            .padding(gap)
            .touchOutset(gap)
            .toggleable(value = checked, interactionSource = press, indication = null, role = Role.Switch, onValueChange = onCheckedChange)
            .pressFrom(inside)
            .padding(gap)
            .heightIn(min = LtTheme.dimens.listRow)
            .pressTo(inside)
            .indication(inside.source, ripple())
            .padding(horizontal = LtTheme.dimens.listGutter, vertical = ROW_PADDING_V),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SETTING_ROW_GAP),
    ) {
        Text(title, Modifier.weight(1f), style = LtTheme.typography.listTitle, color = LtTheme.colors.ink)
        SettingsSwitch(checked, press)
    }
}

/** 設定のスイッチの絵。まわりの行が受けるので、スイッチ自身は押せる部品にしない。press を渡すと、行を押している間のつまみの動きも出す */
@Composable
internal fun SettingsSwitch(checked: Boolean, press: MutableInteractionSource? = null) {
    val colors = LtTheme.colors
    Switch(
        checked = checked,
        onCheckedChange = null,
        interactionSource = press,
        colors = SwitchDefaults.colors(
            checkedThumbColor = colors.onAccent,
            checkedTrackColor = colors.accent,
            checkedBorderColor = colors.accent,
            checkedIconColor = colors.accent,
            uncheckedThumbColor = colors.inkMuted,
            uncheckedTrackColor = colors.surfaceVariant,
            uncheckedBorderColor = colors.inkMuted,
            uncheckedIconColor = colors.surfaceVariant,
        ),
    )
}

@Preview(widthDp = 412)
@Composable
private fun SettingRowsPreview() = LightTableTheme {
    Column(Modifier.background(LtTheme.colors.background)) {
        SettingsSectionTitle("表示")
        SettingsSegment(null, listOf("正方形", "アスペクト比"), 0, {})
        var mono by remember { mutableStateOf(true) }
        SettingsSwitchRow("モノクロ", mono, { mono = it })
        SettingsRow("Camera", subtitle = "DCIM/Camera", onClick = {})
        SettingsSectionTitle("アプリについて")
        SettingsRow("ライセンス", onClick = {})
        SettingsRow("バージョン", value = "0.1.0")
    }
}
