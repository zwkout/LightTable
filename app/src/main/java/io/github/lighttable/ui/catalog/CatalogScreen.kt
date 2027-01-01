package io.github.lighttable.ui.catalog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.ui.components.BottomActionBar
import io.github.lighttable.ui.components.CenteredRow
import io.github.lighttable.ui.components.LtAccentTextButton
import io.github.lighttable.ui.components.LtActionBar
import io.github.lighttable.ui.components.LtActionButton
import io.github.lighttable.ui.components.LtTabRow
import io.github.lighttable.ui.components.NoticeCard
import io.github.lighttable.ui.components.PickDoneBar
import io.github.lighttable.ui.components.EmptyState
import io.github.lighttable.ui.components.LtButtonSize
import io.github.lighttable.ui.components.LtFieldChip
import io.github.lighttable.ui.components.FitThumb
import io.github.lighttable.ui.components.CheckableThumbStripRow
import io.github.lighttable.ui.components.ChipRow
import io.github.lighttable.ui.components.LtAddTagChip
import io.github.lighttable.ui.components.LtFilterChip
import io.github.lighttable.ui.components.LtIconButton
import io.github.lighttable.ui.components.LtPillSegment
import io.github.lighttable.ui.components.LtPrimaryButton
import io.github.lighttable.ui.components.LtRemovableTagChip
import io.github.lighttable.ui.components.LtSubHeader
import io.github.lighttable.ui.components.LtTagChip
import io.github.lighttable.ui.components.LtTextAction
import io.github.lighttable.ui.components.DayHeading
import io.github.lighttable.ui.components.DaySelectHeader
import io.github.lighttable.ui.components.DelayedProgressBar
import io.github.lighttable.ui.components.SelectState
import io.github.lighttable.ui.components.SelectableThumb
import io.github.lighttable.ui.components.SettingsGroupTitle
import io.github.lighttable.ui.components.SettingsRow
import io.github.lighttable.ui.components.SettingsSectionTitle
import io.github.lighttable.ui.components.SdNoticeCard
import io.github.lighttable.ui.components.SettingsSegment
import io.github.lighttable.ui.components.SettingsSwitchRow
import io.github.lighttable.ui.components.SettingsPhotoPile
import io.github.lighttable.ui.components.SettingsTile
import io.github.lighttable.ui.components.SettingsTilePhotoRow
import io.github.lighttable.ui.components.SettingsTileSwitchRow
import io.github.lighttable.ui.components.SettingsTileRow
import io.github.lighttable.ui.components.SettingsTileSegment
import io.github.lighttable.ui.components.ThumbImage
import io.github.lighttable.ui.components.ThumbSource
import io.github.lighttable.ui.format.photoCount
import io.github.lighttable.ui.preview.SampleData
import io.github.lighttable.ui.theme.LtTheme

/**
 * デバッグ用の部品カタログ。実機で開いて design/screens の PNG と見比べる。
 * 上から：インポート（04）の部品、写真一覧（05）の部品、タブ・選択中のヘッダーと操作バー・お知らせのカード・選んで完了するバー、
 * 設定の行とギャラリーの動き（GalleryMotionLab）、書体の見本。文言は見本なので直書き。
 */
@Composable
fun CatalogScreen(onBack: () -> Unit) {
    var filter by remember { mutableIntStateOf(0) }
    var view by remember { mutableIntStateOf(0) }
    var tag by remember { mutableIntStateOf(1) }
    var mode by remember { mutableIntStateOf(0) }
    var fit by remember { mutableStateOf(true) }
    val selected = remember { mutableStateOf(setOf(0, 1, 2)) }
    var galleryMotion by remember { mutableStateOf(false) }
    var indexing by remember { mutableStateOf(true) }
    if (galleryMotion) {
        GalleryMotionLab(onBack = { galleryMotion = false })
        return
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        LtSubHeader(stringResource(R.string.catalog_title), onBack = onBack, subtitle = "Camera · 36 枚") {
            LtIconButton(R.drawable.ic_more, stringResource(R.string.cd_more), {})
        }
        LazyColumn(Modifier.weight(1f)) {
            item {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    LtFilterChip("すべて", filter == 0, { filter = 0 })
                    LtFilterChip("新規のみ", filter == 1, { filter = 1 })
                }
                DaySelectHeader(DayHeading("2026.10.27 火", "10.27", "火", "2026"), allSelected = selected.value.containsAll(listOf(0, 1, 2)), onToggle = {
                    selected.value = if (selected.value.containsAll(listOf(0, 1, 2))) emptySet() else setOf(0, 1, 2)
                })
                Row(horizontalArrangement = Arrangement.spacedBy(LtTheme.dimens.importGridGap)) {
                    (0 until 4).forEach { i ->
                        val state = when {
                            i == 3 -> SelectState.Imported
                            i in selected.value -> SelectState.Selected
                            else -> SelectState.Unselected
                        }
                        SelectableThumb(
                            ThumbSource.Swatch(SampleData.importColor(0, i)), state, "L10041$i.DNG",
                            onToggle = { selected.value = if (i in selected.value) selected.value - i else selected.value + i },
                            // 本物（インポート）と同じく、長押しは大きく表示する（カタログでは何もしない）
                            onLongClick = {},
                            modifier = Modifier.weight(1f),
                            videoDuration = if (i == 2) "0:42" else null,
                        )
                    }
                }
            }
            item {
                Row(
                    Modifier.padding(start = 16.dp, top = 24.dp, end = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LtPillSegment(listOf("グリッド", "ギャラリー"), view, { view = it }, Modifier.weight(1f))
                    LtTextAction(
                        stringResource(if (fit) R.string.album_aspect_fit else R.string.album_aspect_square),
                        { fit = !fit },
                        leadingIcon = R.drawable.ic_aspect,
                    )
                }
                Row(Modifier.padding(horizontal = 12.dp)) {
                    SampleData.tags.forEachIndexed { i, t -> LtTagChip(t, tag == i, { tag = i }) }
                }
                DaySelectHeader(DayHeading("2026.10.26 月", "10.26", "月", null), allSelected = null, onToggle = {})
                Row(horizontalArrangement = Arrangement.spacedBy(if (fit) LtTheme.dimens.gridGapFit else LtTheme.dimens.gridGapSquare)) {
                    (0 until 3).forEach { i ->
                        FitThumb(
                            ThumbSource.Swatch(SampleData.albumColor(0, i + 1), SampleData.albumAspect(0, i + 1)),
                            fit = fit, onClick = {}, modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            item {
                // 選んで完了する一覧の行（フォルダを表示・ウィジェットの写真を選ぶ。下のバーは PickDoneBar）。行を押すと選ぶ・外す
                var picked by remember { mutableStateOf(true) }
                val f = SampleData.folders[0]
                CheckableThumbStripRow(f.name, photoCount(f.count), f.path, f.thumbs, picked, { picked = !picked }, metaIcon = R.drawable.ic_folder_meta)
            }
            item {
                // SD の通知カード：読み終えたとき、読めなかったとき（SPEC 11 章）。読めなかったときのインポートの画面
                SdNoticeCard("Camera X1", "新規\u00A024\u00A0枚", stringResource(R.string.sd_card_import), onAction = {}, photos = SampleData.palette.take(3).map { ThumbSource.Swatch(it, 1f) })
                SdNoticeCard("SD カード", "", stringResource(R.string.sd_card_import), onAction = {})
                SdNoticeCard(stringResource(R.string.sd_card_connected), "", stringResource(R.string.sd_rescan), onAction = {})
                EmptyState { LtPrimaryButton(stringResource(R.string.sd_rescan), {}, size = LtButtonSize.Small) }
                // 読めない写真（MASTER 4.1）
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(LtTheme.dimens.gridGapSquare)) {
                    ThumbImage(ThumbSource.Image("content://media/external/images/media/0", 1f), Modifier.weight(1f).aspectRatio(1f))
                    Column(Modifier.weight(2f)) {}
                }
            }
            item {
                // 索引を作っているあいだの進捗バー（ライブラリのヘッダーの下端に重ねる。0.6 秒続いたら出る）。行を押すと出す・消す
                SettingsRow(if (indexing) "進捗バー：処理中" else "進捗バー：待機", onClick = { indexing = !indexing })
                DelayedProgressBar(indexing)
                // 空き容量が足りないときの下部バー（サイズの場所に「必要 / 空き」、インポートは無効）
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("120 枚の写真を選択中", style = LtTheme.typography.emphasis, color = LtTheme.colors.ink)
                        Text(stringResource(R.string.import_space_short, "2.4 GB"), style = LtTheme.typography.meta, color = LtTheme.colors.ink)
                    }
                    LtPrimaryButton(stringResource(R.string.import_button), {}, icon = R.drawable.ic_download, enabled = false)
                }
            }
            item {
                // タブ（ライブラリ。選ぶと下線が動く）
                var tab by remember { mutableIntStateOf(0) }
                LtTabRow(listOf("アルバム", "タグ", "カメラ", "地図"), tab, { tab = it })
                // 選択中のヘッダーの 1 行（左・中央・右。文字を大きくすると中央を「…」で縮める）
                CenteredRow(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    start = { LtAccentTextButton("すべて選択", {}) },
                    end = { LtIconButton(R.drawable.ic_close, stringResource(R.string.cd_close_selection), {}) },
                ) {
                    Text("3 枚を選択中", style = LtTheme.typography.listTitle, color = LtTheme.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // 選択中の操作バー（ビューア・写真一覧。押せないボタンは disabled の色）
                LtActionBar {
                    LtActionButton(R.drawable.ic_share, stringResource(R.string.cd_share), {})
                    LtActionButton(R.drawable.ic_tag, stringResource(R.string.cd_tag), {})
                    LtActionButton(R.drawable.ic_move, stringResource(R.string.cd_move), {}, enabled = false)
                    LtActionButton(R.drawable.ic_trash, stringResource(R.string.action_delete), {})
                }
                // お知らせのカード（権限が足りないとき）
                NoticeCard(stringResource(R.string.permission_partial_title), stringResource(R.string.permission_allow_all), {})
                // 選んで完了する一覧の下のバー（フォルダを表示・ウィジェットの写真を選ぶ）
                PickDoneBar("2 件を選択中", "完了", {})
            }
            item {
                SettingsRow("ギャラリーの動き", onClick = { galleryMotion = true })
                SettingsSectionTitle("設定の見出し")
                SettingsSegment("セグメントで選ぶ", listOf("RAW+JPG", "JPG のみ", "RAW のみ"), mode, { mode = it })
                // オン・オフの行（ウィジェットの「モノクロ」）
                var switchOn by remember { mutableStateOf(true) }
                SettingsSwitchRow("スイッチの行", switchOn, { switchOn = it })
                SettingsRow("CAMERA X1", subtitle = "DCIM/X1", onClick = {})
                SettingsRow("値だけの行", value = "0.1.0")
                SettingsGroupTitle("面でまとめた設定")
                SettingsTileSegment("セグメントの行", R.drawable.ic_stack_line, SettingsTile.First, listOf("RAW+JPG", "JPG のみ", "RAW のみ"), mode, { mode = it })
                SettingsTileRow("押せる行", R.drawable.ic_sd_card, SettingsTile.Middle, value = "2", onClick = {})
                SettingsTileRow("値だけの行", R.drawable.ic_info, SettingsTile.Last, value = "0.1.0")
                SettingsGroupTitle("面に載せた、写真のある行")
                SettingsTilePhotoRow("X1", "DCIM/X1", SampleData.palette.take(3).map { ThumbSource.Swatch(it, 1f) }, R.drawable.ic_folder, SettingsTile.First, onClick = {})
                SettingsTilePhotoRow("写真のないアルバム", "Pictures/X1", emptyList(), R.drawable.ic_folder, SettingsTile.Middle, onClick = {})
                SettingsTileSwitchRow("スイッチの行", switchOn, { switchOn = it }, SettingsTile.Last, onLongClick = {}, onLongClickLabel = "") { SettingsPhotoPile(emptyList(), R.drawable.ic_sd_card) }
            }
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("LightTable", style = LtTheme.typography.logo, color = LtTheme.colors.ink)
                    Text("インポート 18/700", style = LtTheme.typography.screenTitle, color = LtTheme.colors.ink)
                    Text("本文 Noto Sans JP 15/400", style = LtTheme.typography.body, color = LtTheme.colors.ink)
                    Text("L1004120.DNG · 1/500 · ISO200", style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted)
                    Text("京都", style = LtTheme.typography.galleryTitle, color = LtTheme.colors.ink)
                    Text("10.26", style = LtTheme.typography.galleryDate, color = LtTheme.colors.ink)
                    // 全幅にするのは呼ぶ側（取り込みの進捗の「アルバムを開く」、ウィジェットの設定と同じく fillMaxWidth を渡す）
                    LtPrimaryButton("全幅のボタン", {}, Modifier.padding(top = 8.dp).fillMaxWidth())
                }
            }
        }
        BottomActionBar {
            ChipRow {
                LtFieldChip(R.drawable.ic_folder, "Camera", onClick = {})
                LtFieldChip(R.drawable.ic_folder, stringResource(R.string.import_destination_choose), onClick = {}, attention = true)
                LtFieldChip(R.drawable.ic_pin, stringResource(R.string.geo_add), onClick = {})
                LtFieldChip(R.drawable.ic_pin, "Timeline.json", onClick = {}, set = true)
                LtRemovableTagChip("京都", onRemove = {})
                LtAddTagChip(stringResource(R.string.import_tag_add), onClick = {})
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("${selected.value.size} 枚を選択", style = LtTheme.typography.emphasis, color = LtTheme.colors.ink)
                    Text("約 544 MB · DNG+JPG", style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted)
                }
                LtPrimaryButton(stringResource(R.string.import_button), {}, icon = R.drawable.ic_download, enabled = selected.value.isNotEmpty())
            }
        }
    }
}
