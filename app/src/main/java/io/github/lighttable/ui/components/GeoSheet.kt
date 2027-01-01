package io.github.lighttable.ui.components

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.annotation.StringRes
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.lighttable.R
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.animatedFloat
import kotlinx.coroutines.launch

/** 位置を付けるシートの中身（SPEC 8） */
sealed interface GeoSheetState {
    /** 位置ログを選ぶ。error は、前に選んだファイルが使えなかったわけ（手順 2 の下に出す） */
    data class Choose(val error: GeoPickError? = null) : GeoSheetState

    /** 書いている途中 */
    data class Working(val done: Int, val total: Int) : GeoSheetState

    /** 書き終えた */
    data object Done : GeoSheetState
}

/** 選んだファイルが使えないわけ */
enum class GeoPickError(@param:StringRes val text: Int) {
    /** タイムラインを読めない（違うファイル） */
    Unreadable(R.string.geo_pick_again),

    /** タイムラインに、写真の時期の記録がない（K-7） */
    OutOfPeriod(R.string.geo_pick_period),
}

/**
 * 位置を付けるシート（インポートと、カメラの一覧の選択中）。
 * 選ぶとき：何をするかの 1 行と、手順を番号で 2 つ（1 タイムラインを書き出す＝端末の位置情報の画面を開く。道順を等幅で添える、
 * 2 書き出したファイルを選ぶ）と、時計の一言。珍しい機能なので、ここだけは文を足している（2026-11-13）。
 * 選んだファイルが使えなかったときは、手順 2 の下にアクセント色で 1 行出し、選び直すまで残す（2026-12-29 に利用者が決めた）。
 * 書いているとき：細い進捗バーと「3 / 5」、中止。書き終えたら：閉じる。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeoSheet(
    title: String,
    state: GeoSheetState,
    onPickFile: () -> Unit,
    onDismiss: () -> Unit,
    /**
     * 「ファイルを選ぶ」を押したら、シートの閉じる動き（背景の暗さも一緒に薄くなる）を待ってから onPickFile を呼ぶ
     * （呼ぶ側がシートを外すとき。インポート。F-21）。false なら今までどおり、すぐ呼ぶ
     */
    hideOnPick: Boolean = false,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState()
    val scope = rememberCoroutineScope()
    // 一度押したら、ファイルを選ぶ画面から戻るまで 2 回目は無視する（選ぶ画面が 2 枚開かないように。I-4）
    var picking by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        picking = false
        onPauseOrDispose {}
    }
    val pickFile: () -> Unit = {
        if (!picking) {
            picking = true
            if (!hideOnPick) {
                onPickFile()
            } else {
                // 閉じる動きの途中で戻るなどで、シートが取り消しで閉じたときは開かない（シートが残ったら、また押せる）
                scope.launch { sheetState.hide() }.invokeOnCompletion { cause -> if (cause == null) onPickFile() else picking = false }
            }
        }
    }
    LtBottomSheet(
        onDismiss,
        sheetState,
        // 押して閉じているあいだは、シートの上の指で閉じる動きを止めない（続けて押すと止まり、選ぶ画面が開かずに
        // シートが残っていた。I-34）。戻る・外を押すでは今までどおり閉じ、そのときは開かない（I-4）
        gestures = !(hideOnPick && picking),
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = SHEET_BOTTOM)) {
            Text(
                title,
                Modifier.fillMaxWidth().padding(start = LtTheme.dimens.listGutter, end = LtTheme.dimens.listGutter, bottom = TEXT_BOTTOM),
                style = LtTheme.typography.screenTitle,
                color = LtTheme.colors.ink,
            )
            when (state) {
                is GeoSheetState.Choose -> {
                    Text(
                        stringResource(R.string.geo_lead),
                        Modifier.padding(start = LtTheme.dimens.listGutter, end = LtTheme.dimens.listGutter, bottom = TEXT_BOTTOM),
                        style = LtTheme.typography.body,
                        color = LtTheme.colors.ink,
                    )
                    GeoStepRow(1, stringResource(R.string.geo_export), stringResource(R.string.geo_export_path)) {
                        // タイムラインの設定画面はほかのアプリから開けないので、位置情報の画面を「位置情報サービス」を目立たせて開く（SPEC 8.1）
                        val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).putExtra(":settings:fragment_args_key", "location_services")
                        runCatching { context.startActivity(intent) }
                    }
                    GeoStepRow(2, stringResource(R.string.geo_pick_file), error = state.error?.let { stringResource(it.text) }, onClick = pickFile)
                    HorizontalDivider(Modifier.padding(horizontal = LtTheme.dimens.listGutter, vertical = DIVIDER_VERTICAL), color = LtTheme.colors.divider)
                    Row(Modifier.padding(horizontal = LtTheme.dimens.listGutter, vertical = NOTE_VERTICAL), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NOTE_GAP)) {
                        Icon(painterResource(R.drawable.ic_clock), null, Modifier.size(NOTE_ICON), tint = LtTheme.colors.inkMuted)
                        Text(stringResource(R.string.geo_clock_note), style = LtTheme.typography.chip, color = LtTheme.colors.inkMuted)
                    }
                }
                is GeoSheetState.Working -> Progress(if (state.total == 0) 0f else state.done.toFloat() / state.total, stringResource(R.string.import_progress, state.done, state.total), stringResource(R.string.import_cancel), onDismiss)
                GeoSheetState.Done -> Progress(1f, null, stringResource(R.string.import_close), onDismiss)
            }
        }
    }
}

/** 手順の 1 行：左に等幅の番号、見出し、下に等幅の道順か、アクセント色のエラー（あれば）。右に「>」 */
@Composable
private fun GeoStepRow(step: Int, title: String, path: String? = null, error: String? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = LtTheme.dimens.listRow)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = LtTheme.dimens.listGutter, vertical = STEP_VERTICAL),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(STEP_GAP),
    ) {
        Text(step.toString(), Modifier.width(LtTheme.dimens.icon), style = LtTheme.typography.stepNumber, color = LtTheme.colors.ink, textAlign = TextAlign.Center)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(STEP_LINE_GAP)) {
            Text(title, style = LtTheme.typography.listTitle, color = LtTheme.colors.ink)
            if (path != null) Text(path, style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted)
            if (error != null) Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = LtTheme.typography.chip, color = LtTheme.colors.accent)
        }
        RowChevron()
    }
}

@Composable
private fun Progress(fraction: Float, count: String?, action: String, onAction: () -> Unit) {
    val progress = animatedFloat(fraction, LtMotion.ENTER, "geoProgress")
    Column(Modifier.padding(start = LtTheme.dimens.listGutter, end = PROGRESS_END, top = PROGRESS_TOP), verticalArrangement = Arrangement.spacedBy(PROGRESS_GAP)) {
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().padding(end = PROGRESS_BAR_END),
            color = LtTheme.colors.accent,
            trackColor = LtTheme.colors.surfaceVariant,
            drawStopIndicator = {},
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(count.orEmpty(), Modifier.weight(1f), style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted)
            LtTextAction(action, onAction)
        }
    }
}

/** シートの下の余白、題名と一言の下の空き、区切り線の上下 */
private val SHEET_BOTTOM = 16.dp
private val TEXT_BOTTOM = 8.dp
private val DIVIDER_VERTICAL = 10.dp

/** 時計の一言の行：上下の余白、アイコンの大きさ、アイコンと文の間 */
private val NOTE_VERTICAL = 6.dp
private val NOTE_ICON = 20.dp
private val NOTE_GAP = 12.dp

/** 手順の行：上下の余白、番号と見出しの間、見出しと道順の間 */
private val STEP_VERTICAL = 6.dp
private val STEP_GAP = 16.dp
private val STEP_LINE_GAP = 2.dp

/** 書いているとき：右の余白、上の余白、バーと数の間、バーの右の空き */
private val PROGRESS_END = 8.dp
private val PROGRESS_TOP = 12.dp
private val PROGRESS_GAP = 6.dp
private val PROGRESS_BAR_END = 12.dp

/**
 * ファイルを選ぶ画面を、ダウンロードのフォルダから開く（位置ログの JSON は、たいていダウンロードに保存されるため）。
 * 開く場所の指定は端末の画面への頼みなので、効かない端末では、いつもの場所から開く
 */
class OpenDocumentInDownloads : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: android.content.Context, input: Array<String>): android.content.Intent =
        super.createIntent(context, input).putExtra(
            android.provider.DocumentsContract.EXTRA_INITIAL_URI,
            android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download"),
        )
}
