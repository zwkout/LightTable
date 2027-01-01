package io.github.lighttable.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.rememberAnimationsEnabled
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest

/**
 * 時間のかかる処理のあいだ、全幅の細い進捗バー（アクセント。MASTER 3.1・4.1）を出す。文字は出さない。
 * 短い処理では出さない（busy が delayMs 続いたときだけ出す。一瞬だけ光らないように）。終わったらすぐ消す。
 * 出入りは薄く（LtMotion の enter・exit）。高さを動かさないので、重ねて置けば周りの配置は動かない。
 * アニメーションを切った設定では、流れる動きの代わりに、動かない帯を出す（流れる動きは止まると見えなくなるため）。
 * 使う場所：ライブラリのヘッダーの下（索引を作っているあいだ。SPEC 4.1）
 */
@Composable
fun DelayedProgressBar(busy: Boolean, modifier: Modifier = Modifier, delayMs: Long = SHOW_DELAY_MS) {
    val current by rememberUpdatedState(busy)
    val shown by remember(delayMs) { snapshotFlow { current }.shownAfter(delayMs) }.collectAsState(false)
    val animations = rememberAnimationsEnabled()
    AnimatedVisibility(
        shown,
        modifier,
        enter = fadeIn(tween(LtMotion.ENTER, easing = LtMotion.enterEasing)),
        exit = fadeOut(tween(LtMotion.EXIT, easing = LtMotion.exitEasing)),
    ) {
        val bar = Modifier.fillMaxWidth().height(LtTheme.dimens.progressBar)
        if (animations) {
            LinearProgressIndicator(bar, color = LtTheme.colors.accent, trackColor = LtTheme.colors.surfaceVariant)
        } else {
            LinearProgressIndicator(progress = { 1f }, modifier = bar, color = LtTheme.colors.accent, trackColor = LtTheme.colors.surfaceVariant, drawStopIndicator = {})
        }
    }
}

/**
 * 出すかどうか：true が delayMs 続いたら true、false になったらすぐ false。
 * 待つあいだに false に戻れば、何も出さない
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<Boolean>.shownAfter(delayMs: Long): Flow<Boolean> =
    distinctUntilChanged()
        .transformLatest { busy ->
            if (busy) delay(delayMs)
            emit(busy)
        }
        .distinctUntilChanged()

/** 出すまで待つ時間（ミリ秒）。索引は MediaStore の変化から 0.5 秒待って始まり、変化がなければすぐ終わる */
private const val SHOW_DELAY_MS = 600L
