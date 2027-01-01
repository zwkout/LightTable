package io.github.lighttable.ui.onboarding

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import io.github.lighttable.data.media.MediaAccess
import io.github.lighttable.data.media.MediaPermission
import io.github.lighttable.data.repo.SettingsRepository

/**
 * 写真の許可を求めても Android がもうダイアログを出さないか（初回の説明とライブラリのお知らせで共用。J-6）。
 * 一度断られたこと（理由の説明を勧められたこと）を端末に覚えておき、開き直したあとも「許可する」が何もしないまま終わらないようにする。
 * すべて許可されたら印を消す（あとで端末の設定で取り消したら、また求めるところから）。askedNow はこの画面で求めて返ってきた回数
 */
fun mediaDeniedForGood(context: Context, settings: SettingsRepository, askedNow: Int): Boolean {
    val access = MediaPermission.access(context)
    val rationale = (context as? Activity)?.let { a -> MediaPermission.read.any { a.shouldShowRequestPermissionRationale(it) } } ?: false
    val before = settings.current.mediaReadDenied
    when {
        rationale && !before -> settings.update { it.copy(mediaReadDenied = true) }
        access == MediaAccess.Full && before -> settings.update { it.copy(mediaReadDenied = false) }
    }
    return MediaPermission.deniedForGood(access, rationale, before || rationale, askedNow)
}

/** このアプリの、端末の設定の画面を開く（許可をもう求められないとき） */
fun openAppSettings(context: Context) {
    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
}
