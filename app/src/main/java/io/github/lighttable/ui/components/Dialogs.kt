package io.github.lighttable.ui.components

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.animatedColor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 1 行の文字を入れるダイアログ（タグの作成、名前の変更）。
 * onConfirm がエラー文を返したら閉じずに表示する。null なら閉じてよい。
 */
@Composable
fun LtTextFieldDialog(
    title: String,
    confirmLabel: String,
    initial: String,
    onConfirm: suspend (String) -> String?,
    onDismiss: () -> Unit,
    label: String = stringResource(R.string.tag_name_label),
    allowEmpty: Boolean = false,
) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    var error by remember { mutableStateOf<String?>(null) }
    val gate = remember { SubmitGate() }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val canSubmit = allowEmpty || value.text.isNotBlank()
    // 処理中は決定を受けない（続けて押すと、1 回目が途中で取り消されて同じ名前でもう一度走っていた。I-5）
    val submit: () -> Unit = {
        if (canSubmit) {
            val text = value.text
            gate.submit(scope) {
                val e = onConfirm(text)
                error = e
                if (e == null) onDismiss()
                e == null
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LtTheme.colors.background,
        // 題名はほかのダイアログと同じ 15/700（2026-12-05 に利用者が決めた。前は 18。I-13）
        title = { Text(title, style = LtTheme.typography.sectionTitle, color = LtTheme.colors.ink) },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it; error = null },
                    modifier = Modifier.focusRequester(focus),
                    label = { Text(label) },
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    textStyle = LtTheme.typography.body,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LtTheme.colors.ink,
                        unfocusedBorderColor = LtTheme.colors.outline,
                        focusedLabelColor = LtTheme.colors.ink,
                        cursorColor = LtTheme.colors.accent,
                    ),
                )
            }
        },
        // 処理中は押せないが、色は変えない（たいてい一瞬で終わり、色がちらつくため）
        confirmButton = { DialogConfirmButton(confirmLabel, submit, enabled = canSubmit && !gate.busy, shownEnabled = canSubmit) },
        dismissButton = { DialogDismissButton(stringResource(R.string.action_cancel), onDismiss) },
    )
}

/**
 * ダイアログの決定を 1 回ずつ走らせる。走っているあいだの押しは無視し、閉じると決まったあとは何もしない（I-5）
 */
@Stable
internal class SubmitGate {
    /** 決定を処理しているか（閉じると決まったあとも true のまま） */
    var busy by mutableStateOf(false)
        private set
    private var closed = false

    /** block は、閉じてよいなら true を返す */
    fun submit(scope: CoroutineScope, block: suspend () -> Boolean) {
        if (busy || closed) return
        busy = true
        scope.launch {
            try {
                if (block()) closed = true
            } finally {
                if (!closed) busy = false
            }
        }
    }
}

/** 確かめるダイアログ（登録の解除、タグの削除、編集をやめる）。本文は要るときだけ */
@Composable
fun LtConfirmDialog(
    title: String,
    body: String?,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    /** やめる側のボタンの文言（null なら「キャンセル」） */
    dismissLabel: String? = null,
) {
    LtChoiceDialog(
        title = title,
        body = body,
        confirmLabel = confirmLabel,
        onConfirm = { onConfirm(); onDismiss() },
        dismissLabel = dismissLabel ?: stringResource(R.string.action_cancel),
        onDismissChoice = onDismiss,
        onDismissRequest = onDismiss,
    )
}

/**
 * 題名と 2 つの操作のダイアログ（I-13）。右がアクセント色の決定、左が本文の色のもう 1 つの操作。
 * 外を押す・戻るでは onDismissRequest だけを呼ぶ（2 つの操作のどちらも選ばない）。
 * 同じ名前の確認（スキップ／両方残す）は、左も「スキップ」という操作なので onDismissChoice に渡す
 */
@Composable
fun LtChoiceDialog(
    title: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    dismissLabel: String,
    onDismissChoice: () -> Unit,
    onDismissRequest: () -> Unit,
    body: String? = null,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        containerColor = LtTheme.colors.background,
        title = { Text(title, style = LtTheme.typography.sectionTitle, color = LtTheme.colors.ink) },
        text = body?.let { { Text(it, style = LtTheme.typography.body, color = LtTheme.colors.inkMuted) } },
        confirmButton = { DialogConfirmButton(confirmLabel, onConfirm) },
        dismissButton = { DialogDismissButton(dismissLabel, onDismissChoice) },
    )
}

/** ダイアログの決定のボタン（アクセント色、13/700）。shownEnabled が false なら disabled の色へなめらかに変える */
@Composable
private fun DialogConfirmButton(label: String, onClick: () -> Unit, enabled: Boolean = true, shownEnabled: Boolean = enabled) {
    TextButton(onClick = onClick, enabled = enabled) {
        Text(label, style = LtTheme.typography.textAction, color = animatedColor(if (shownEnabled) LtTheme.colors.accent else LtTheme.colors.disabled, "confirmTint"))
    }
}

/** ダイアログのやめる側・もう 1 つの操作のボタン（本文の色、13/500） */
@Composable
private fun DialogDismissButton(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Text(label, style = LtTheme.typography.label, color = LtTheme.colors.ink)
    }
}

/** 一覧が空のとき。説明の文は出さず、次の操作だけを置く（CLAUDE.md の方針） */
@Composable
fun EmptyState(modifier: Modifier = Modifier, action: @Composable () -> Unit) {
    Column(modifier.padding(horizontal = LtTheme.dimens.listGutter, vertical = EMPTY_STATE_VERTICAL)) { action() }
}

/**
 * その他メニュー・長押しのメニュー。白の地に Outline の枠で、影は付けない（MASTER 3.5）。
 * offset は、基準の部品の左下からのずれ（長押しのメニューを、押した場所に出すとき）。
 */
@Composable
fun LtDropdownMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    offset: DpOffset = DpOffset.Zero,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded,
        onDismiss,
        // 標準の下限 112dp のままだと、短い文言の 2 行のメニューがほぼ正方形になり縦長に見える
        modifier = Modifier.widthIn(min = LtTheme.dimens.menuMinWidth),
        offset = offset,
        shape = LtTheme.shapes.field,
        containerColor = LtTheme.colors.background,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(LtTheme.dimens.hairline, LtTheme.colors.outline),
        content = content,
    )
}


/**
 * メニューの項目。selected を渡すと、1 つを選ぶ行（取り込み方、カメラの並び替え）として、選んでいるかを色と太さ、読み上げで伝える（F-12）
 */
@Composable
fun LtMenuItem(text: String, selected: Boolean? = null, onClick: () -> Unit) {
    val checked = selected == true
    DropdownMenuItem(
        text = { Text(text, style = if (checked) LtTheme.typography.textAction else LtTheme.typography.label, color = if (checked) LtTheme.colors.accent else LtTheme.colors.ink) },
        onClick = onClick,
        modifier = if (selected == null) Modifier else Modifier.semantics {
            role = Role.RadioButton
            this.selected = selected
        },
    )
}

/** 空の一覧の、操作の上下の余白 */
private val EMPTY_STATE_VERTICAL = 24.dp
