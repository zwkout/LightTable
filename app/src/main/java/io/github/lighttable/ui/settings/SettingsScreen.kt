package io.github.lighttable.ui.settings

import io.github.lighttable.ui.theme.LtTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.lighttable.AppContainer
import io.github.lighttable.BuildConfig
import io.github.lighttable.R
import io.github.lighttable.data.repo.RawJpgMode
import io.github.lighttable.data.repo.Settings
import io.github.lighttable.ui.appContainer
import io.github.lighttable.ui.components.CollapsingHeaderColumn
import io.github.lighttable.ui.components.LtSubHeader
import io.github.lighttable.ui.components.SettingsGroupTitle
import io.github.lighttable.ui.components.SettingsTile
import io.github.lighttable.ui.components.SettingsTileRow
import io.github.lighttable.ui.components.SettingsTileSegment
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<Settings> = c.settings.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), c.settings.current)

    /** 取り込み先を覚えている機種の数。null はまだ読んでいない（読み終えるまで行を並べない。J-15） */
    val cameraCount: StateFlow<Int?> = c.destinations.observeAll().map<_, Int?> { it.size }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 覚えている SD カードの数（読む許可か「接続したら通知」のあるカード）。null はまだ読んでいない */
    val sdCardCount: StateFlow<Int?> = combine(c.sdAccess.remembered, c.sdNotifier.cards) { cards, notify -> (cards + notify).size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setRawJpgMode(mode: RawJpgMode) = c.settings.update { it.copy(rawJpgMode = mode) }
}

/**
 * 設定。まとまりごとに行を面に載せる（2026-12-31 に、3 つの案から利用者が決めた）。
 * 取り込み（取り込むファイル、機種ごとの取り込み先、SD カード接続時の通知）、アプリについて。表示の設定（列数・比率・キャプション）は写真一覧の側にあるので、ここには置かない。
 * 機種ごとの取り込み先と SD カードの通知は、数が増えても画面が伸びないよう 1 行にまとめ、一覧は 1 つ下の画面に出す。
 * 行には線のアイコンを置く（2026-11-27）。
 */
@Composable
fun SettingsScreen(onBack: () -> Unit, onDestinations: () -> Unit, onSdCards: () -> Unit, onLicenses: () -> Unit, onCatalog: (() -> Unit)?) {
    val container = appContainer()
    val vm = viewModel { SettingsViewModel(container) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val cameraCount by vm.cameraCount.collectAsStateWithLifecycle()
    val sdCardCount by vm.sdCardCount.collectAsStateWithLifecycle()

    val modes = listOf(RawJpgMode.Both, RawJpgMode.JpgOnly, RawJpgMode.RawOnly)
    val modeLabels = listOf(
        stringResource(R.string.import_mode_both),
        stringResource(R.string.import_mode_jpg),
        stringResource(R.string.import_mode_raw),
    )

    CollapsingHeaderColumn(Modifier.fillMaxSize().statusBarsPadding(), collapsible = false, header = { LtSubHeader(stringResource(R.string.settings_title), onBack = onBack) }) {
        // 数を読み終えるまでは行を並べない。0 から始めると、値が届いたコマで行が入り、「アプリについて」が下へずれた（J-15）
        val cameras = cameraCount ?: return@CollapsingHeaderColumn
        val sdCards = sdCardCount ?: return@CollapsingHeaderColumn
        // 覚えている機種・カードがなければ、その行は出さない（空の説明は置かない）
        val importRows = 1 + (if (cameras > 0) 1 else 0) + (if (sdCards > 0) 1 else 0)
        val aboutRows = if (onCatalog != null) 3 else 2
        LazyColumn(
            Modifier.weight(1f).navigationBarsPadding(),
            contentPadding = settingsListPadding(titled = true),
        ) {
            item(key = "import") { SettingsGroupTitle(stringResource(R.string.settings_import), first = true) }
            item(key = "mode") {
                SettingsTileSegment(
                    stringResource(R.string.settings_raw_jpg),
                    R.drawable.ic_stack_line,
                    SettingsTile.at(0, importRows),
                    modeLabels,
                    modes.indexOf(settings.rawJpgMode),
                    onSelect = { vm.setRawJpgMode(modes[it]) },
                )
            }
            if (cameras > 0) {
                item(key = "destinations") {
                    SettingsTileRow(
                        stringResource(R.string.settings_destinations), R.drawable.ic_folder, SettingsTile.at(1, importRows),
                        value = cameras.toString(), onClick = onDestinations,
                    )
                }
            }
            if (sdCards > 0) {
                item(key = "sd") {
                    SettingsTileRow(
                        stringResource(R.string.settings_sd_cards), R.drawable.ic_sd_card, SettingsTile.at(importRows - 1, importRows),
                        value = sdCards.toString(), onClick = onSdCards,
                    )
                }
            }
            item(key = "about") { SettingsGroupTitle(stringResource(R.string.settings_about)) }
            item(key = "licenses") {
                SettingsTileRow(stringResource(R.string.settings_licenses), R.drawable.ic_license, SettingsTile.at(0, aboutRows), onClick = onLicenses)
            }
            item(key = "version") {
                SettingsTileRow(stringResource(R.string.settings_version), R.drawable.ic_info, SettingsTile.at(1, aboutRows), value = BuildConfig.VERSION_NAME)
            }
            if (onCatalog != null) {
                item(key = "catalog") {
                    SettingsTileRow(stringResource(R.string.catalog_title), R.drawable.ic_view_grid, SettingsTile.at(2, aboutRows), onClick = onCatalog)
                }
            }
        }
    }
}

/**
 * 設定の 1 つ下の、面に載せた一覧の余白。上は 12 空ける。titled は、見出しから始まるとき（12 は見出しが持つ）。
 * 大画面では中身を幅 640 までにして中央に置く（SPEC 4.10）
 */
@Composable
internal fun settingsListPadding(titled: Boolean = false): PaddingValues {
    val inset = LtTheme.window.readingInset
    return PaddingValues(start = inset, end = inset, top = if (titled) 0.dp else 12.dp, bottom = LtTheme.dimens.cardGutter)
}
