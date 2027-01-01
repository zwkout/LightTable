package io.github.lighttable.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.ui.format.photoCount
import io.github.lighttable.ui.preview.SampleData
import io.github.lighttable.ui.theme.LightTableTheme
import io.github.lighttable.ui.theme.LtTheme

/*
 * 「選んで完了する一覧」の部品（フォルダを表示、ウィジェットの「写真を選ぶ」）。
 * 行はライブラリと同じ ThumbStripRow の右端に丸いチェック、下のバーは左に選んだ数、右に主ボタン。
 * 2 つの画面で同じ組み方をそれぞれ書いていたので、ずれないように 1 つにまとめた（2026-11-17）
 */

/**
 * 選ぶ行：ライブラリの行（ThumbStripRow）の右端に丸いチェック。行のどこを押しても選ぶ・外す。
 * 読み上げはチェックボックスの役割と、stateText（既定は「選択中／未選択」）
 */
@Composable
fun CheckableThumbStripRow(
    title: String,
    count: String,
    meta: String,
    thumbs: List<ThumbSource>,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes metaIcon: Int? = null,
    stateText: String = stringResource(if (checked) R.string.cd_selected else R.string.cd_not_selected),
) {
    ThumbStripRow(
        title = title,
        count = count,
        thumbs = thumbs,
        onClick = onToggle,
        modifier = modifier.semantics {
            role = Role.Checkbox
            stateDescription = stateText
        },
        meta = meta,
        metaIcon = metaIcon,
        trailing = { CheckMark(checked, Modifier.padding(start = CHECK_START)) },
    )
}

/**
 * 選ぶ一覧の下のバー：左に選んだ数（countText）、右に主ボタン。
 * 文字の左端は、行の名前の左端にそろえる。ボタンはバーの右と下の余白まで押せる（MASTER 4.3）
 */
@Composable
fun PickDoneBar(
    countText: String,
    doneLabel: String,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** 文字を大きくしていて countText が 1 行に入らないときの、短い言い方（FitText）。null なら折り返す */
    shortCountText: String? = null,
) {
    BottomActionBar(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DONE_BAR_GAP)) {
            val count = Modifier.weight(1f).padding(start = BottomActionBarDefaults.ListTextInset)
            if (shortCountText != null) {
                FitText(countText, shortCountText, count, style = LtTheme.typography.emphasis, color = LtTheme.colors.ink)
            } else {
                Text(countText, count, style = LtTheme.typography.emphasis, color = LtTheme.colors.ink)
            }
            LtPrimaryButton(doneLabel, onClick = onDone, enabled = enabled, touchExtra = BottomActionBarDefaults.EndButtonTouch)
        }
    }
}

/** 行の丸いチェックの左の空きと、下のバーの文字とボタンの間 */
private val CHECK_START = 4.dp
private val DONE_BAR_GAP = 12.dp

@Preview(widthDp = 412)
@Composable
private fun PickListPreview() = LightTableTheme {
    var checked by remember { mutableStateOf(setOf(1)) }
    Column(Modifier.background(LtTheme.colors.background)) {
        SampleData.folders.take(2).forEachIndexed { i, f ->
            CheckableThumbStripRow(
                f.name, photoCount(f.count), f.path, f.thumbs, i in checked,
                onToggle = { checked = if (i in checked) checked - i else checked + i },
                metaIcon = R.drawable.ic_folder_meta,
            )
        }
        PickDoneBar("${checked.size} 件を選択中", "完了", onDone = {})
    }
}
