package io.github.lighttable.ui.navigation

import android.content.Intent
import io.github.lighttable.MainActivity

/** アプリの外（通知）から開いたときの行き先。MainActivity が Intent から作り、LtNavHost が開く */
sealed interface OpenRequest {
    /** SD の接続の通知から：ライブラリの上にインポート */
    data object Import : OpenRequest

    /** 取り込み中の通知から：その取り込みの進み具合（K-16） */
    data object ImportProgress : OpenRequest

    companion object {
        fun from(intent: Intent?): OpenRequest? = when (intent?.getStringExtra(MainActivity.EXTRA_OPEN)) {
            MainActivity.OPEN_IMPORT -> Import
            MainActivity.OPEN_IMPORT_PROGRESS -> ImportProgress
            else -> null
        }
    }
}
