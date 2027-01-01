package io.github.lighttable.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.lighttable.AppContainer
import io.github.lighttable.R
import io.github.lighttable.data.db.VolumeCamera
import io.github.lighttable.data.db.VolumePhoto
import io.github.lighttable.ui.appContainer
import io.github.lighttable.ui.components.CollapsingHeaderColumn
import io.github.lighttable.ui.components.LtSubHeader
import io.github.lighttable.ui.components.LtTextFieldDialog
import io.github.lighttable.ui.components.SettingsPhotoPile
import io.github.lighttable.ui.components.SettingsTile
import io.github.lighttable.ui.components.SettingsTileSwitchRow
import io.github.lighttable.ui.components.ThumbSource
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import androidx.compose.foundation.lazy.rememberLazyListState
import io.github.lighttable.ui.components.canScroll
import io.github.lighttable.ui.components.thumbSource

/**
 * 設定に出す SD カード。customName は利用者が付けた名前（なければ null）。camera は最後に取り込んだ機種、moreCameras はほかの機種の数。
 * label は取り込んだことがないときの名前（挿したときに端末が付けていた名前。それもなければ UUID）。photos はそのカードから取り込んだ写真（新しい順に 3 枚まで）
 */
data class SdCardSetting(
    val uuid: String,
    val customName: String?,
    val camera: String?,
    val moreCameras: Int,
    val label: String,
    val notify: Boolean,
    val photos: List<ThumbSource> = emptyList(),
)

/** 一覧に並べるカード：読む許可を覚えているカードと、「接続したら通知」を入れたカード。名前の順 */
internal fun sdCardSettings(
    remembered: Set<String>,
    notify: Set<String>,
    volumeCameras: List<VolumeCamera>,
    customNames: Map<String, String>,
    volumePhotos: List<VolumePhoto> = emptyList(),
    labelOf: (String) -> String?,
): List<SdCardSetting> {
    // observeVolumeCameras は新しく取り込んだ順、observeVolumePhotos は撮影日時の新しい順なので、groupBy の中の順もそのまま
    val camerasOf = volumeCameras.groupBy({ it.volumeId }, { it.cameraKey })
    val photosOf = volumePhotos.groupBy({ it.volumeId }, { it.photo.thumbSource() })
    return (remembered + notify).map { uuid ->
        val cameras = camerasOf[uuid].orEmpty()
        SdCardSetting(
            uuid, customNames[uuid], cameras.firstOrNull(), (cameras.size - 1).coerceAtLeast(0),
            labelOf(uuid) ?: uuid, uuid in notify, photosOf[uuid].orEmpty(),
        )
    }.sortedWith(compareBy<SdCardSetting, String>(String.CASE_INSENSITIVE_ORDER) { it.customName ?: it.camera ?: it.label }.thenBy { it.uuid })
}

/** 名前を付けていないときの名前：最後に取り込んだ機種（ほかの機種でも使ったカードは「〈機種〉 ほか」）。取り込んだことがなければ端末が付けた名前 */
@Composable
private fun SdCardSetting.autoName(): String =
    camera?.let { if (moreCameras > 0) stringResource(R.string.camera_more, it, moreCameras) else it } ?: label

class SdCardsViewModel(private val c: AppContainer) : ViewModel() {
    val cards: StateFlow<List<SdCardSetting>> =
        combine(
            c.sdAccess.remembered, c.sdNotifier.cards, c.db.imports().observeVolumeCameras(), c.sdAccess.customNames, c.db.imports().observeVolumePhotos(),
        ) { remembered, notify, cameras, names, photos ->
            sdCardSettings(remembered, notify, cameras, names, photos, c.sdAccess::labelOf)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setNotify(uuid: String, enabled: Boolean) = c.sdNotifier.setEnabled(uuid, enabled)

    fun rename(uuid: String, name: String) = c.sdAccess.setName(uuid, name)
}

/**
 * SD カードの通知（設定の 1 つ下）。覚えているカードを、取り込んだ写真と機種の名前で並べ、行ごとに「接続したら通知」のスイッチ。
 * 同じカメラで使うカードが何枚かあっても見分けられるように、そのカードから取り込んだ写真を左に重ねる（2026-12-29 に利用者が決めた）。
 * 通知はインポートのその他メニューでも変えられるが、そちらはカードを挿しているときだけなので、
 * 挿していないカードの通知も止められるよう、ここに置く。
 * 長押しで名前を変える（2026-11-27 に利用者が決めた）。行は面に載せる（2026-12-31）
 */
@Composable
fun SdCardsScreen(onBack: () -> Unit) {
    val container = appContainer()
    val vm = viewModel { SdCardsViewModel(container) }
    val cards by vm.cards.collectAsStateWithLifecycle()
    var renameId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingId by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    // 入れるときに通知の許可がなければ求め、許可されたら入れる（インポートのその他メニューと同じ。SPEC 4.2）
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pendingId?.let { if (granted) vm.setNotify(it, true) }
        pendingId = null
    }
    val renameLabel = stringResource(R.string.action_rename)

    // 行が少なく一覧がスクロールできないときは、ヘッダーを畳まない（I-17）
    val list = rememberLazyListState()
    CollapsingHeaderColumn(Modifier.fillMaxSize().statusBarsPadding(), canScroll = { list.canScroll() }, header = { LtSubHeader(stringResource(R.string.settings_sd_cards), onBack = onBack) }) {
        // 大画面では中身を幅 640 までにして中央に置く（SPEC 4.10）
        LazyColumn(Modifier.weight(1f).navigationBarsPadding(), state = list, contentPadding = settingsListPadding()) {
            itemsIndexed(cards, key = { _, card -> "sd:" + card.uuid }) { i, card ->
                SettingsTileSwitchRow(
                    card.customName ?: card.autoName(),
                    card.notify,
                    onCheckedChange = { on ->
                        val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                        if (on && !granted) {
                            pendingId = card.uuid
                            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            vm.setNotify(card.uuid, on)
                        }
                    },
                    tile = SettingsTile.at(i, cards.size),
                    onLongClick = { renameId = card.uuid },
                    onLongClickLabel = renameLabel,
                    modifier = Modifier.animateItem(),
                    leading = { SettingsPhotoPile(card.photos, R.drawable.ic_sd_card) },
                )
            }
        }
    }

    cards.firstOrNull { it.uuid == renameId }?.let { card ->
        val autoName = card.autoName()
        LtTextFieldDialog(
            title = renameLabel,
            confirmLabel = stringResource(R.string.action_save),
            initial = card.customName ?: autoName,
            onConfirm = { vm.rename(card.uuid, it); null },
            onDismiss = { renameId = null },
            // 欄の名前は自動の名前（空にすると、これに戻る。アルバムの表示名と同じ）
            label = autoName,
            allowEmpty = true,
        )
    }
}
