package io.github.lighttable.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 起動画面（MainActivity.exitSplash）が、アプリの画面を隠しているか。開いてすぐの動きを、起動画面の裏で終わらせないために使う。
 * 起動画面は、アプリの最初の画面ができてから、アイコンの動きを見せ終えるまで残る（640ms ほど）
 */
class SplashState {
    enum class Phase { Unknown, Covering, Leaving }

    val phase = MutableStateFlow(Phase.Unknown)

    /** 起動画面が消え始めるまで待つ。起動画面の出ない開き方（アプリが裏に残っていたときなど）では、少しだけ待って先へ進む */
    suspend fun awaitLeaving() {
        withTimeoutOrNull(NO_SPLASH_MS) { phase.first { it != Phase.Unknown } } ?: return
        phase.first { it == Phase.Leaving }
    }

    private companion object {
        /** 最初の画面ができてから、起動画面が終わりの知らせ（exitSplash）を受けるまでを待つ限り */
        const val NO_SPLASH_MS = 300L
    }
}

/** 起動画面のないところ（プレビュー、ウィジェットの設定）では null */
val LocalSplash = staticCompositionLocalOf<SplashState?> { null }
