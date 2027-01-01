package io.github.lighttable.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.ui.theme.LightTableTheme
import io.github.lighttable.ui.theme.LtTheme

// 設定の画面の部品。まとまりごとに、行を面（surface）に載せる（2026-12-31 に利用者が決めた。SPEC 4.7）。
// 行は 1 つずつの面で、間を 2 空ける。まとまりの外側の角は 16、行と行の間の角は 4

/** まとまりの中での行の位置。面の角丸と、行の間の分け方を決める */
enum class SettingsTile {
    Single, First, Middle, Last;

    internal val gapAbove get() = this == Middle || this == Last
    internal val gapBelow get() = this == First || this == Middle

    companion object {
        /** count 行のまとまりの、上から index 番目（0 から） */
        fun at(index: Int, count: Int): SettingsTile = when {
            count <= 1 -> Single
            index <= 0 -> First
            index >= count - 1 -> Last
            else -> Middle
        }
    }
}

private val SettingsTile.shape: Shape
    @Composable get() = when (this) {
        SettingsTile.Single -> LtTheme.shapes.card
        SettingsTile.First -> LtTheme.shapes.tileFirst
        SettingsTile.Middle -> LtTheme.shapes.tileMiddle
        SettingsTile.Last -> LtTheme.shapes.tileLast
    }

/** 行の間（tileGap）は、上下の行で半分ずつ持つ。行の押せる範囲に入れて、間に押せない帯を作らない（MASTER 4.3） */
private val SettingsTile.gap: PaddingValues
    @Composable get() {
        val half = LtTheme.dimens.tileGap / 2
        return PaddingValues(top = if (gapAbove) half else 0.dp, bottom = if (gapBelow) half else 0.dp)
    }

/** まとまりの見出し（13/500、補助色）。面の中のアイコンの左端にそろえる。first は画面のいちばん上の見出し（ヘッダーのすぐ下） */
@Composable
fun SettingsGroupTitle(text: String, modifier: Modifier = Modifier, first: Boolean = false) {
    val start = LtTheme.dimens.cardGutter + TILE_PADDING
    Text(
        text,
        modifier
            .fillMaxWidth()
            .padding(start = start, end = start, top = if (first) FIRST_TITLE_TOP else SECTION_TITLE_TOP, bottom = SECTION_TITLE_BOTTOM)
            .semantics { heading() },
        style = LtTheme.typography.label,
        color = LtTheme.colors.inkMuted,
    )
}

/** 面に載せた設定の行。value は右端（等幅。件数やバージョン）。onClick があれば押せる行にして、右に「›」を出す */
@Composable
fun SettingsTileRow(
    title: String,
    @DrawableRes icon: Int,
    tile: SettingsTile,
    modifier: Modifier = Modifier,
    value: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val press = remember { MutableInteractionSource() }
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = LtTheme.dimens.cardGutter)
            .then(if (onClick != null) Modifier.clickable(interactionSource = press, indication = null, role = Role.Button, onClick = onClick) else Modifier)
            .padding(tile.gap)
            .clip(tile.shape)
            .background(LtTheme.colors.surface)
            .indication(press, ripple())
            .heightIn(min = LtTheme.dimens.tileRow)
            .padding(horizontal = TILE_PADDING, vertical = ROW_PADDING_V),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SETTING_ROW_GAP),
    ) {
        // 行の並びの間（SETTING_ROW_GAP）に足して、名前までを ICON_GAP にする
        SettingsIcon(icon, Modifier.padding(end = ICON_GAP - SETTING_ROW_GAP))
        Text(title, Modifier.weight(1f), style = LtTheme.typography.listTitle, color = LtTheme.colors.ink)
        if (value != null) Text(value, style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted)
        if (onClick != null) RowChevron()
    }
}

/** 面に載せた、セグメントで選ぶ設定。セグメントはアイコンの左端から面の幅いっぱいで、地は白 */
@Composable
fun SettingsTileSegment(
    title: String,
    @DrawableRes icon: Int,
    tile: SettingsTile,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val gap = tile.gap
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = LtTheme.dimens.cardGutter)
            .padding(gap)
            // clip せずに形で塗る（clip すると、下の行との間へ広げた押せる範囲も切られる）
            .background(LtTheme.colors.surface, tile.shape)
            .padding(TILE_PADDING),
        verticalArrangement = Arrangement.spacedBy(TILE_SEGMENT_GAP),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ICON_GAP)) {
            SettingsIcon(icon)
            Text(title, style = LtTheme.typography.listTitle, color = LtTheme.colors.ink)
        }
        LtPillSegment(
            options, selectedIndex, onSelect,
            touchExtra = PaddingValues(top = TILE_SEGMENT_GAP / 2, bottom = TILE_PADDING + gap.calculateBottomPadding()),
            track = LtTheme.colors.background,
        )
    }
}

/**
 * 面に載せた、写真のある設定の行（機種と取り込み先）。photos は左に重ねる新しい写真（SettingsPhotoPile）。なければ、同じ形の白い紙に icon。
 * subtitle は名前の下（等幅。パス）。まだ決まっていなければ null
 */
@Composable
fun SettingsTilePhotoRow(
    title: String,
    subtitle: String?,
    photos: List<ThumbSource>,
    @DrawableRes icon: Int,
    tile: SettingsTile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val press = remember { MutableInteractionSource() }
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = LtTheme.dimens.cardGutter)
            .clickable(interactionSource = press, indication = null, role = Role.Button, onClick = onClick)
            .padding(tile.gap)
            .clip(tile.shape)
            .background(LtTheme.colors.surface)
            .indication(press, ripple())
            .heightIn(min = LtTheme.dimens.tilePhotoRow)
            .padding(horizontal = TILE_PADDING, vertical = ROW_PADDING_V),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SETTING_ROW_GAP),
    ) {
        Box(Modifier.padding(end = ICON_GAP - SETTING_ROW_GAP)) { SettingsPhotoPile(photos, icon) }
        Column(Modifier.weight(1f)) {
            Text(title, style = LtTheme.typography.listTitle, color = LtTheme.colors.ink)
            if (subtitle != null) Text(subtitle, style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        RowChevron()
    }
}

/**
 * 面に載せた、オン・オフを切り替える設定の行（SD カードの通知）。行のどこを押しても切り替わり、長押しで onLongClick（読み上げには onLongClickLabel で伝える）。
 * leading は名前の左に置くもの（重ねた写真）
 */
@Composable
fun SettingsTileSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tile: SettingsTile,
    onLongClick: () -> Unit,
    onLongClickLabel: String,
    modifier: Modifier = Modifier,
    leading: @Composable () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = LtTheme.dimens.cardGutter)
            .semantics { toggleableState = ToggleableState(checked) }
            .combinedClickable(
                interactionSource = press,
                indication = null,
                role = Role.Switch,
                onLongClickLabel = onLongClickLabel,
                onLongClick = onLongClick,
                onClick = { onCheckedChange(!checked) },
            )
            .padding(tile.gap)
            .clip(tile.shape)
            .background(LtTheme.colors.surface)
            .indication(press, ripple())
            .heightIn(min = LtTheme.dimens.tilePhotoRow)
            .padding(horizontal = TILE_PADDING, vertical = ROW_PADDING_V),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SETTING_ROW_GAP),
    ) {
        Box(Modifier.padding(end = ICON_GAP - SETTING_ROW_GAP)) { leading() }
        Text(title, Modifier.weight(1f), style = LtTheme.typography.listTitle, color = LtTheme.colors.ink)
        // 押している間のつまみの動き（膨らんで寄る）は出さない。長押しでは切り替わらないのに、名前の変更が開くまでと指を離すまで、つまみだけが動いて見える
        SettingsSwitch(checked)
    }
}

/** 面の内側の余白 */
private val TILE_PADDING: Dp = 16.dp

/** セグメントの行の、名前とセグメントの間 */
private val TILE_SEGMENT_GAP = 14.dp

/** 画面のいちばん上の見出しの上（ヘッダーの下の余白に足す） */
private val FIRST_TITLE_TOP = 12.dp

@Preview(widthDp = 412)
@Composable
private fun SettingTilesPreview() = LightTableTheme {
    Column(Modifier.background(LtTheme.colors.background).padding(bottom = 16.dp)) {
        SettingsGroupTitle("インポート", first = true)
        SettingsTileSegment("取り込むファイル", R.drawable.ic_stack_line, SettingsTile.First, listOf("RAW+JPG", "JPG のみ", "RAW のみ"), 0, {})
        SettingsTileRow("機種と取り込み先", R.drawable.ic_folder, SettingsTile.Middle, value = "3", onClick = {})
        SettingsTileRow("SD カードの通知", R.drawable.ic_sd_card, SettingsTile.Last, value = "2", onClick = {})
        SettingsGroupTitle("アプリについて")
        SettingsTileRow("バージョン", R.drawable.ic_info, SettingsTile.Single, value = "1.0.0")
        SettingsGroupTitle("Camera X1")
        SettingsTilePhotoRow("X1", "DCIM/X1", emptyList(), R.drawable.ic_folder, SettingsTile.Single, onClick = {})
        SettingsGroupTitle("SD カードの通知")
        SettingsTileSwitchRow("SD カード", true, {}, SettingsTile.Single, onLongClick = {}, onLongClickLabel = "") { SettingsPhotoPile(emptyList(), R.drawable.ic_sd_card) }
    }
}
