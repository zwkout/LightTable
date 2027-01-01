package io.github.lighttable.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 下から出るシート。アプリのシートはすべてこれを使う（つまみと地の色をそろえる）。
 * Material 3 のシートは、いちばん上まで開いたところでさらに上へ引くと、指が動いても固まったままで、速く払うと 1 コマで跳ねてから戻る。
 * 引いた分に少しだけ付いて伸び、離すとなめらかに戻るようにする（[SheetPull]。2027-01-01 に利用者の指摘で直した。MASTER 3.7）。
 * gestures は ModalBottomSheet の sheetGesturesEnabled（[SheetPick.gestures]）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LtBottomSheet(
    onDismiss: () -> Unit,
    state: SheetState = rememberModalBottomSheetState(),
    gestures: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val enabled by rememberUpdatedState(gestures)
    val window by rememberUpdatedState(LocalWindowInfo.current.containerSize.height)
    val pull = remember(state, scope, density) { SheetPull(state, scope, with(density) { PULL_LIMIT.toPx() }, { window }) { enabled } }
    // 題名やつまみなど、一覧でない所を引いたときも、一覧と同じ道（入れ子のスクロール）を通す。自分では何もスクロールしない
    val still = rememberScrollableState { 0f }
    val follow = Modifier.nestedScroll(pull.connection).scrollable(still, Orientation.Vertical, enabled = gestures)
    val color = LtTheme.colors.background
    ModalBottomSheet(
        onDismiss,
        modifier = Modifier
            .onSizeChanged { pull.height = it.height }
            .graphicsLayer { translationY = -pull.shift }
            // 上へずれた分、シートの下に背景が見えないよう、同じ色を足す
            .drawBehind {
                val shift = pull.shift
                if (shift > 0f) drawRect(color, Offset(0f, state.requireOffset() + size.height - 1f), Size(size.width, shift + 2f))
            },
        sheetState = state,
        sheetGesturesEnabled = gestures,
        containerColor = color,
        dragHandle = { Column(follow) { LtSheetHandle() } },
    ) {
        Column(follow, content = content)
    }
}

/** いちばん上まで開いたシートを、さらに上へ引いた分 */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
internal class SheetPull(
    private val state: SheetState,
    private val scope: CoroutineScope,
    private val limit: Float,
    private val window: () -> Int,
    private val enabled: () -> Boolean,
) {
    /** 指が引いた分（px。シートが動いた分ではない） */
    private var raw by mutableFloatStateOf(0f)
    private var back: Job? = null

    /** シートを上へずらす分（px） */
    val shift: Float get() = if (raw <= 0f) 0f else rubberBand(raw, room)

    /** 上へずらせる分。画面の上まで届いているシートは 0（ずらさず、一覧の標準の伸びに任せる） */
    private val room: Float get() = minOf(limit, state.requireOffset())

    /** シートの高さ（px） */
    internal var height = 0

    /**
     * いちばん上まで開いているか。シートの下の端が、画面の下の端に付いているかで見る
     * （SheetState の currentValue は、指を離して収まるまで前の値のままなので使わない）
     */
    private val full: Boolean get() = enabled() && room > 0f && state.requireOffset() + height <= window() + BOTTOM_SLACK

    val connection = object : NestedScrollConnection {
        /** 引いてから下げるときは、引いた分を戻してから、シートや一覧を動かす */
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || raw <= 0f) return Offset.Zero
            back?.cancel()
            if (available.y <= 0f) return Offset.Zero
            val used = minOf(raw, available.y)
            raw -= used
            return Offset(0f, used)
        }

        /** シートも一覧も、もう動けなかった分を受ける */
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y >= 0f || !full) return Offset.Zero
            back?.cancel()
            raw -= available.y
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (raw <= 0f) return Velocity.Zero
            // 下へ払ったときは、勢いをシートに渡す（引いた分も戻しながら、下がっていく）
            if (available.y > 0f) {
                release(0f)
                return Velocity.Zero
            }
            release(-available.y)
            return available
        }

        /** 一覧を払って、端まで来て余った勢い。シートに渡すと 1 コマで跳ねるので、ここで受ける */
        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            if (available.y >= 0f || !full) return Velocity.Zero
            release(-available.y)
            return available
        }
    }

    private fun release(velocity: Float) {
        back?.cancel()
        back = scope.launch {
            animate(raw, 0f, velocity.coerceAtMost(limit * MAX_VELOCITY), spring(Spring.DampingRatioNoBouncy, LtMotion.ZOOM_BOUNCE_STIFFNESS)) { v, _ -> raw = v.coerceAtLeast(0f) }
        }
    }
}

/** 引いた分 pull に対して、付いて動く分。引くほど重くなり、limit より先へは行かない */
internal fun rubberBand(pull: Float, limit: Float): Float = if (limit <= 0f) 0f else (1f - 1f / (pull * RUBBER / limit + 1f)) * limit

/** 下の端が付いているとみなすずれ（px）。半分の高さに収まる中身のシートは、半分より少しだけ高くしてある（ImportSheets の PAST_HALF） */
private const val BOTTOM_SLACK = 3f

/** 引き始めに付いてくる割合（iOS と同じ） */
private const val RUBBER = 0.55f

/** いちばん引いたときにずれる分の上限 */
private val PULL_LIMIT = 96.dp

/** 払った勢いの上限（1 秒に limit の何倍か）。速く払っても、少しだけ行き過ぎて戻る */
private const val MAX_VELOCITY = 12f
