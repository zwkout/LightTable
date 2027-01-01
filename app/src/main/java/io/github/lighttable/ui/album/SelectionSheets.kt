package io.github.lighttable.ui.album

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import io.github.lighttable.ui.components.PressLayer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.data.db.AlbumSummary
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.importer.ConflictPolicy
import io.github.lighttable.manage.SelectionActions
import io.github.lighttable.ui.components.LtChoiceDialog
import io.github.lighttable.ui.components.LtBottomSheet
import io.github.lighttable.ui.components.SheetTitle
import io.github.lighttable.ui.components.ThumbImage
import io.github.lighttable.ui.components.rememberSheetPick
import io.github.lighttable.ui.components.thumbSource
import io.github.lighttable.ui.format.formatCount
import io.github.lighttable.ui.theme.LtTheme
import kotlinx.coroutines.flow.Flow

/** シートの見出し（18/700）と、右に等幅 12 の補足 */
@Composable
private fun SheetHeading(title: String, meta: String) {
    Row(Modifier.fillMaxWidth().padding(start = LtTheme.dimens.listGutter, end = LtTheme.dimens.listGutter, bottom = HEADING_BOTTOM), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = LtTheme.typography.screenTitle, color = LtTheme.colors.ink)
        Text(meta, style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted)
    }
}

@Composable
private fun fileCount(n: Int) = pluralStringResource(R.plurals.delete_file_count, n, formatCount(n))

/**
 * アルバムに移すシート（SPEC 4.3.5、DESIGN.md 4.3.2）。見出しの右に「5 枚 · 10 ファイル」。
 * 行は 64（サムネイル 44・角丸 6、名前、等幅のパス）。最後に「＋ 新しいフォルダ」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveSheet(
    targets: List<AlbumSummary>,
    photos: Int,
    files: Int,
    head: (Long) -> Flow<List<PhotoEntity>>,
    onPick: (AlbumSummary) -> Unit,
    onNewFolder: () -> Unit,
    onDismiss: () -> Unit,
) {
    // 選んだら、閉じる動きのあとで移す・消す（K-14）
    val sheet = rememberSheetPick()
    LtBottomSheet(onDismiss, sheet.sheetState, sheet.gestures) {
        SheetHeading(
            stringResource(R.string.move_sheet_title),
            stringResource(R.string.meta_join, pluralStringResource(R.plurals.photo_count, photos, formatCount(photos)), fileCount(files)),
        )
        LazyColumn(Modifier.navigationBarsPadding().padding(bottom = SHEET_BOTTOM)) {
            items(targets, key = { it.id }) { a ->
                val first by remember(a.id) { head(a.id) }.collectAsState(emptyList())
                MoveRow(a.title, a.relativePath.trimEnd('/'), { sheet.pick { onPick(a) } }) {
                    first.firstOrNull()?.let { ThumbImage(it.thumbSource(), Modifier.size(MOVE_THUMB)) }
                }
            }
            item(key = "new") {
                MoveRow(stringResource(R.string.move_new_folder), null, { sheet.pick(onNewFolder) }) {
                    Box(Modifier.size(MOVE_THUMB).border(LtTheme.dimens.hairline, LtTheme.colors.outline, MOVE_THUMB_SHAPE), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_plus), null, Modifier.size(LtTheme.dimens.iconSmall), tint = LtTheme.colors.ink)
                    }
                }
            }
        }
    }
}

@Composable
private fun MoveRow(title: String, path: String?, onClick: () -> Unit, thumb: @Composable () -> Unit) {
    // 押したときの影は、ライブラリの行と同じく写真の後ろに出す（サムネイルは暗くしない。MASTER 4.1）
    val press = remember { MutableInteractionSource() }
    Box(Modifier.fillMaxWidth().clickable(press, indication = null, role = Role.Button, onClick = onClick)) {
        PressLayer(press)
        Row(
            Modifier.fillMaxWidth().heightIn(min = MOVE_ROW_MIN).padding(horizontal = LtTheme.dimens.listGutter),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(THUMB_TO_TEXT),
        ) {
            Box(Modifier.size(MOVE_THUMB).clip(MOVE_THUMB_SHAPE).background(LtTheme.colors.surfaceVariant)) { thumb() }
            Column(Modifier.weight(1f)) {
                Text(title, style = LtTheme.typography.listTitle, color = LtTheme.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (path != null) Text(path, style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * 選んだ写真をゴミ箱に移すシート（SPEC 4.3.5）。組を含むときだけ出す。見出し「n 枚をゴミ箱に移す」、
 * 行は「すべて」「JPG だけ」「RAW だけ」、右にファイル数。選ぶと端末の確認ダイアログへ
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiDeleteSheet(
    photos: Int,
    choices: List<SelectionActions.DeleteChoice<PhotoEntity>>,
    onChoose: (List<PhotoEntity>) -> Unit,
    onDismiss: () -> Unit,
) {
    // 選んだら、閉じる動きのあとで移す・消す（K-14）
    val sheet = rememberSheetPick()
    LtBottomSheet(onDismiss, sheet.sheetState, sheet.gestures) {
        Column(Modifier.navigationBarsPadding().padding(bottom = SHEET_BOTTOM)) {
            SheetTitle(pluralStringResource(R.plurals.delete_multi_title, photos, formatCount(photos)))
            choices.forEach { c ->
                val title = when (c.kind) {
                    SelectionActions.DeleteKind.All -> stringResource(R.string.delete_all)
                    SelectionActions.DeleteKind.JpgOnly -> stringResource(R.string.delete_only, "JPG")
                    SelectionActions.DeleteKind.RawOnly -> stringResource(R.string.delete_only, "RAW")
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = DELETE_ROW_MIN).clickable(role = Role.Button) { sheet.pick { onChoose(c.files) } }.padding(horizontal = LtTheme.dimens.listGutter),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, Modifier.weight(1f), style = LtTheme.typography.listTitle, color = LtTheme.colors.ink)
                    Text(fileCount(c.files.size), style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted)
                }
            }
        }
    }
}

/** 移し先に同じ名前があったとき（インポートと同じ：スキップ／両方残す） */
@Composable
fun MoveConflictDialog(count: Int, onPolicy: (ConflictPolicy) -> Unit, onDismiss: () -> Unit) {
    LtChoiceDialog(
        title = pluralStringResource(R.plurals.import_conflict_title, count, formatCount(count)),
        confirmLabel = stringResource(R.string.import_conflict_keep),
        onConfirm = { onPolicy(ConflictPolicy.KeepBoth) },
        dismissLabel = stringResource(R.string.import_conflict_skip),
        onDismissChoice = { onPolicy(ConflictPolicy.Skip) },
        onDismissRequest = onDismiss,
    )
}

// シートの寸法（役割の合うトークンがないので、画面の中の値。G-11。DESIGN.md 4.3.2）
/** 見出しの下の空き */
private val HEADING_BOTTOM = 8.dp
/** 一覧の下の空き */
private val SHEET_BOTTOM = 12.dp
/** 移す先の行の高さの下限と、サムネイル（44・角丸 6）、サムネイルと名前の間 */
private val MOVE_ROW_MIN = 64.dp
private val MOVE_THUMB = 44.dp
private val MOVE_THUMB_SHAPE = RoundedCornerShape(6.dp)
private val THUMB_TO_TEXT = 14.dp
/** 削除のシートの行の高さの下限 */
private val DELETE_ROW_MIN = 56.dp
