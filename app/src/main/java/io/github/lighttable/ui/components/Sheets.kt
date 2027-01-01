package io.github.lighttable.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.data.db.TagEntity
import io.github.lighttable.ui.theme.LtTheme

// ボトムシートの部品。行は 56dp、右端に丸いチェック、最後に「＋ 新しい…」

/**
 * タグを選ぶシート（インポートで付けるタグ、写真一覧・ビューアでのタグ付け）。
 * 題名は置かず、虫めがねの付いた欄から始める。探すのも新しく作るのも、この欄に打つ（2026-12-29 に利用者が決めた）。
 * タグは旅行などの思い出のまとまりなので、何も打っていないときは、近い日の写真に付いたタグ（near。なければ最近使ったタグ。
 * TagRepository.observeSuggested）と、いま付いているタグ（selected）だけを並べる。欄に打つと、すべてのタグから名前の合うものを出し、
 * 同じ名前がなければ最後の行「「名前」を作成」から新しく作れる（2026-11-10。SPEC 4.3）。開いているあいだは、出した行と付け外しした行を
 * 残す（外したタグをもう一度押して付け直せるように。H-18）。
 * 行をタップすると onToggle。打った名前で作ると onCreate（作って付ける）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagSheet(
    tags: List<TagEntity>,
    near: Set<Long>,
    selected: Set<Long>,
    onToggle: (Long) -> Unit,
    onCreate: suspend (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val name = query.trim().replace(Regex("\\s+"), " ")
    val exact = tags.firstOrNull { it.name.equals(name, ignoreCase = true) }
    // 開いてから出した行と付け外しした行。開いているあいだは残す（閉じて開き直すと、今までの決まりで並べ直す。H-18）
    var kept by remember { mutableStateOf(emptySet<Long>()) }
    val listed = tagSheetRows(tags, near, selected, kept)
    SideEffect { if (!kept.containsAll(listed.map { it.id })) kept = kept + listed.map { it.id } }
    val rows = if (name.isEmpty()) listed else tags.filter { it.name.contains(name, ignoreCase = true) }
    // 打った名前のタグを付ける。あれば付け（付いていればそのまま）、なければ作って付ける
    val submit: () -> Unit = {
        if (name.isNotEmpty()) {
            if (exact != null) {
                if (exact.id !in selected) { kept = kept + exact.id; onToggle(exact.id) }
            } else {
                scope.launch { onCreate(name) }
            }
            query = ""
        }
    }
    LtBottomSheet(onDismiss) {
        Column(Modifier.imePadding()) {
            TagField(query, { query = it }, submit)
            LazyColumn(Modifier.navigationBarsPadding()) {
                items(rows, key = { it.id }) { t ->
                    SheetRow(t.name, null, checked = t.id in selected, onClick = { kept = kept + t.id; onToggle(t.id) }, modifier = Modifier.animateItem())
                }
                if (name.isNotEmpty() && exact == null) {
                    item(key = "new") { AddRow(stringResource(R.string.tags_sheet_create, name), onClick = submit) }
                }
            }
        }
    }
}

/**
 * タグのシートに何も打っていないときの行：近い日のタグ（near）と、付いているタグ（selected）。
 * kept はシートを開いてから出した行と付け外しした行で、開いているあいだは残す。外したタグが近い日のどの写真にも
 * 付いていなくても（撮影日時のない写真では必ず）、行が消えずに押し直して付け直せる（H-18）。
 * 並びはタグの順（位置の順）のままなので、残した行も動かない
 */
internal fun tagSheetRows(tags: List<TagEntity>, near: Set<Long>, selected: Set<Long>, kept: Set<Long>): List<TagEntity> =
    tags.filter { it.id in near || it.id in selected || it.id in kept }

/** タグの名前の欄（面の色の角丸、高さ 44、左に虫めがね）。キーボードの決定で onSubmit */
@Composable
private fun TagField(value: String, onValueChange: (String) -> Unit, onSubmit: () -> Unit) {
    val colors = LtTheme.colors
    val placeholder = stringResource(R.string.tags_sheet_field)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = LtTheme.dimens.listGutter, vertical = FIELD_OUTER_V)
            .semantics { contentDescription = placeholder },
        singleLine = true,
        textStyle = LtTheme.typography.body.copy(color = colors.ink),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onSubmit() }),
        decorationBox = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = LtTheme.dimens.touchTarget)
                    .clip(LtTheme.shapes.field)
                    .background(colors.surface)
                    .padding(horizontal = FIELD_PADDING_H),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FIELD_ICON_GAP),
            ) {
                Icon(painterResource(R.drawable.ic_search), null, Modifier.size(LtTheme.dimens.iconSmall), tint = colors.inkMuted)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(placeholder, style = LtTheme.typography.body, color = colors.inkMuted)
                    inner()
                }
            }
        },
    )
}

/**
 * 下からのシートのつまみ（DESIGN.md 3：32×4、sheetHandle）。LtBottomSheet が付ける。
 * アプリのシートはすべてこのつまみにそろえる（M3 の既定のつまみは、上下の空きと色が違う）
 */
@Composable
fun LtSheetHandle() {
    Box(Modifier.padding(top = HANDLE_TOP, bottom = HANDLE_BOTTOM).size(width = HANDLE_WIDTH, height = HANDLE_HEIGHT).clip(CircleShape).background(LtTheme.colors.sheetHandle))
}

/** つまみの大きさと、上下の空き */
private val HANDLE_WIDTH = 32.dp
private val HANDLE_HEIGHT = 4.dp
private val HANDLE_TOP = 10.dp
private val HANDLE_BOTTOM = 14.dp

/** つまみの場所の高さ（上下の空きを含む） */
internal val LtSheetHandleHeight = HANDLE_TOP + HANDLE_HEIGHT + HANDLE_BOTTOM

/** シートの題名（18/700）。取り込み先・削除などのシートで使う（タグのシートは欄から始めるので置かない） */
@Composable
fun SheetTitle(text: String) {
    Text(text, Modifier.padding(start = LtTheme.dimens.listGutter, bottom = TITLE_BOTTOM), style = LtTheme.typography.screenTitle, color = LtTheme.colors.ink)
}

/**
 * シートの選ぶ行。single が false なら付け外しのチェック（タグ）、true なら 1 つだけ選ぶ行（取り込み先。
 * 読み上げは選ぶ行になり、選んだ行を押しても外れない）
 */
@Composable
fun SheetRow(title: String, meta: String?, checked: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, single: Boolean = false) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = LtTheme.dimens.listRow)
            .then(
                if (single) Modifier.selectable(selected = checked, role = Role.RadioButton, onClick = onClick)
                else Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = { onClick() }),
            )
            .padding(horizontal = LtTheme.dimens.listGutter),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ROW_GAP),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = LtTheme.typography.listTitle, color = LtTheme.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (meta != null) Text(meta, style = LtTheme.typography.meta, color = LtTheme.colors.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        CheckMark(checked)
    }
}

@Composable
fun AddRow(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = LtTheme.dimens.listRow)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = LtTheme.dimens.listGutter),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ROW_GAP),
    ) {
        Icon(painterResource(R.drawable.ic_plus), null, Modifier.size(LtTheme.dimens.iconSmall), tint = LtTheme.colors.ink)
        Text(text, style = LtTheme.typography.listTitle, color = LtTheme.colors.ink)
    }
}


/** タグの名前の欄の上下の空き、中の左右の余白、虫めがねと文字の間 */
private val FIELD_OUTER_V = 4.dp
private val FIELD_PADDING_H = 14.dp
private val FIELD_ICON_GAP = 10.dp

/** シートの題名の下の空きと、行の並びの間 */
private val TITLE_BOTTOM = 8.dp
private val ROW_GAP = 12.dp
