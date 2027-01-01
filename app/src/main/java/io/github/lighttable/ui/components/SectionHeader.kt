package io.github.lighttable.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.ui.theme.LightTableTheme
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import androidx.compose.foundation.layout.heightIn
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 撮影日の見出しに出すもの（写真一覧とインポート）。
 * full は読み上げと早送りの日付（「2026.11.23 月」）、monthDay は「11.23」、weekday は「月」。year は最初の日と、年が変わった日だけ
 */
@Immutable
data class DayHeading(val full: String, val monthDay: String, val weekday: String, val year: String?)

/** 並んでいる日付（上から順。撮影日の分からないまとまりは null）の見出し */
@Composable
fun rememberDayHeadings(dates: List<LocalDate?>): Map<LocalDate, DayHeading> {
    val locale = LocalConfiguration.current.locales[0]
    val full = stringResource(R.string.date_pattern_section)
    val day = stringResource(R.string.date_pattern_day)
    val weekday = stringResource(R.string.date_pattern_weekday)
    return remember(dates, locale, full, day, weekday) { dayHeadings(dates, full, day, weekday, locale) }
}

internal fun dayHeadings(dates: List<LocalDate?>, full: String, day: String, weekday: String, locale: Locale): Map<LocalDate, DayHeading> {
    val (f, d, w) = listOf(full, day, weekday).map { DateTimeFormatter.ofPattern(it, locale) }
    var year: Int? = null
    return dates.filterNotNull().associateWith { date ->
        DayHeading(f.format(date), d.format(date), w.format(date), date.year.toString().takeIf { date.year != year }).also { year = date.year }
    }
}

/**
 * 撮影日の見出し：明朝の月日と小さな曜日、右端に年（最初と、年が変わった日だけ）、下に幅いっぱいの区切り線。写真一覧とインポートで使う（2026-12-27 に利用者が決めた）。
 * 一覧では stickyHeader に置き、スクロールしても上の端に留める（PinnedDay.kt）。
 * allSelected は、その日の写真をまとめて選ぶ・外す丸いチェック（写真一覧の選択中とインポート）。null なら丸を出さない。
 * null でなければ右端に丸を出し、行のどこを押してもその日の写真をまとめて選ぶ・外す
 * （ギャラリーの日付の区切りも同じ形。GalleryScreen の DayRow）
 */
@Composable
fun DaySelectHeader(
    day: DayHeading,
    allSelected: Boolean?,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 押せる範囲は行のまま。押したときの影は、丸のまわりの直径 44 の丸にだけ出す（MASTER 4.1）
    val press = remember { MutableInteractionSource() }
    // 丸が出ると、年は丸の左へよける（並びの大きさは変えない）
    val aside by animateFloatAsState(if (allSelected != null) 1f else 0f, tween(LtMotion.STANDARD, easing = LtMotion.standardEasing), label = "yearAside")
    val push = remember { DayPush() }
    Column(modifier.dayPush(push).fillMaxWidth()) {
        Box(
            // 行全体がその日をまとめて選ぶ押せる範囲なので、高さを 44 以上にする（余白を含む。2026-12-05 に利用者が決めた。I-22）
            Modifier
                // 一覧の上に留まっているあいだ、下を流れる写真が透けたり、代わりに押されたりしないようにする
                .background(LtTheme.colors.background)
                .pointerInput(Unit) { }
                .graphicsLayer { alpha = push.alpha }
                .selectDay(allSelected, press, stringResource(R.string.cd_select_day, day.full), onToggle)
                .fillMaxWidth()
                .heightIn(min = LtTheme.dimens.touchTarget)
                .padding(start = SectionHeaderDefaults.Start, top = DAY_TOP, end = SectionHeaderDefaults.CheckEnd, bottom = DAY_BOTTOM),
            contentAlignment = Alignment.CenterEnd,
        ) {
            // 読み上げは「2026.11.23 月」とまとめて読む。丸があるときは、行の名前（その日をまとめて選ぶ）だけを読む
            Row(Modifier.fillMaxWidth().clearAndSetSemantics { heading(); if (allSelected == null) contentDescription = day.full }) {
                Text(day.monthDay, Modifier.alignByBaseline(), style = LtTheme.typography.dayTitle, color = LtTheme.colors.ink)
                Text(day.weekday, Modifier.alignByBaseline().padding(start = DAY_TO_WEEKDAY), style = LtTheme.typography.dayWeekday, color = LtTheme.colors.inkMuted)
                Spacer(Modifier.weight(1f))
                if (day.year != null) {
                    Text(
                        day.year,
                        Modifier.alignByBaseline().padding(end = YEAR_END).graphicsLayer { translationX = -(CheckMarkSize + YEAR_TO_CHECK).toPx() * aside },
                        style = LtTheme.typography.meta,
                        color = LtTheme.colors.inkMuted,
                    )
                }
            }
            // 丸（22）は行の高さに数えない（出たときに行が伸び、下の写真が動かないように）
            Box(Modifier.height(0.dp).wrapContentHeight(unbounded = true)) {
                androidx.compose.animation.AnimatedVisibility(allSelected != null, enter = fadeIn(tween(LtMotion.STANDARD)), exit = fadeOut(tween(LtMotion.EXIT))) {
                    CheckMark(allSelected == true, Modifier.pressCircle(press, LtTheme.dimens.touchTarget))
                }
            }
        }
        HorizontalDivider(Modifier.background(LtTheme.colors.background).graphicsLayer { alpha = push.alpha }, thickness = LtTheme.dimens.hairline, color = LtTheme.colors.divider)
        // 線の下の空きは塗らない（留まっているあいだ、写真は線のすぐ下から流れる）
        Spacer(Modifier.height(SectionHeaderDefaults.LineBottom))
    }
}

object SectionHeaderDefaults {
    /** 見出しの左の余白 */
    val Start = 16.dp

    /**
     * 見出しの右端の丸（22）の右の余白。ヘッダーの右端のアイコン（右の余白 4、タップ領域 44）の真下に置く：4 + 22 − 11 = 15。
     * 写真の印は写真の右上や右下に付くので、縦長の写真では内側へ寄り、そろえる線にならない（2026-11-15 に利用者が決めた）
     */
    val CheckEnd = 15.dp

    /** 線の下の空き（一覧の写真の間隔 2〜3 が足される） */
    val LineBottom = 6.dp
}

/** 見出しの上の空き（一覧の上に留まっているあいだは、そのうち [PinnedDayTuck] が隠れる）と、文字と線の間、月日と曜日の間 */
private val DAY_TOP = 20.dp
private val DAY_BOTTOM = 10.dp
private val DAY_TO_WEEKDAY = 8.dp

/** 年の右の余白（左と同じ 16 にそろえる分。丸の余白 15 に足す）と、丸が出たときの年と丸の間 */
private val YEAR_END = 1.dp
private val YEAR_TO_CHECK = 12.dp

@Preview(widthDp = 412)
@Composable
private fun DaySelectHeaderPreview() = LightTableTheme {
    Column(Modifier.background(LtTheme.colors.background)) {
        DaySelectHeader(DayHeading("2026.11.23 月", "11.23", "月", "2026"), allSelected = null, onToggle = {})
        DaySelectHeader(DayHeading("2026.11.23 月", "11.23", "月", "2026"), allSelected = false, onToggle = {})
        DaySelectHeader(DayHeading("2026.11.22 日", "11.22", "日", null), allSelected = true, onToggle = {})
    }
}

/**
 * 選択中の日付の行を、その日の写真をまとめて選ぶ・外すチェックにする（一覧の見出し・縦と横のギャラリーの区切りで同じ。棚卸し G-9）。
 * [allSelected] が null（選択モードでない）なら何もしない。押したときの影は行に出さず、[press] を丸の pressCircle に渡して丸にだけ出す。
 * [label] は読み上げの名前（cd_select_day に日付を入れたもの。どの日かが伝わるように。I-21）
 */
fun Modifier.selectDay(allSelected: Boolean?, press: MutableInteractionSource, label: String, onToggle: () -> Unit): Modifier =
    if (allSelected == null) this
    else this.toggleable(allSelected, press, indication = null, role = Role.Checkbox, onValueChange = { onToggle() }).semantics { contentDescription = label }

