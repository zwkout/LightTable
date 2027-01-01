package io.github.lighttable.ui.navigation

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap

/**
 * ビューアの下に敷く、開く前の写真一覧の見た目（写した絵）。
 * ビューアは別の画面なので、開いているあいだ一覧は組み立てられていない。上下のスワイプで閉じようとしたとき、
 * この絵をうっすら見せて、下に一覧があることを伝える（2026-11-14）。一覧に戻ってきたら捨てる
 */
@Stable
class ViewerBackdrop {
    var image by mutableStateOf<ImageBitmap?>(null)
}

val LocalViewerBackdrop = staticCompositionLocalOf { ViewerBackdrop() }
