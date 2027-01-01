package io.github.lighttable.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * シートの行を選んだとき、シートの閉じる動き（背景の暗さも一緒に薄くなる）を待ってから、選んだことをする（Material 3 の標準。K-14）。
 * 待たずに画面から外すと、シートが背景ごと 1 コマで消える（F-21）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
class SheetPick(val sheetState: SheetState, private val scope: CoroutineScope) {
    private var closing by mutableStateOf(false)

    /**
     * ModalBottomSheet の sheetGesturesEnabled に渡す。選んで閉じているあいだは、シートの上の指で閉じる動きを止めない
     * （続けて押すと止まり、選んだことが起きずにシートが残る。I-34）
     */
    val gestures: Boolean get() = !closing

    /** 閉じる動きのあとで [action] を呼ぶ。動きの途中の 2 回目は無視して false を返し、戻るなどで先に閉じたときは呼ばない */
    fun pick(action: () -> Unit): Boolean {
        if (closing) return false
        closing = true
        scope.launch { sheetState.hide() }.invokeOnCompletion { cause -> if (cause == null) action() else closing = false }
        return true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberSheetPick(): SheetPick {
    val state = rememberModalBottomSheetState()
    val scope = rememberCoroutineScope()
    return remember(state, scope) { SheetPick(state, scope) }
}
