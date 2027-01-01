package io.github.lighttable.data.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** 写真・動画を読む権限の状態 */
enum class MediaAccess {
    /** すべての写真と動画を読める */
    Full,

    /** Android 14 以降の「選んだ写真だけ許可」。登録フォルダの一部しか見えない */
    Partial,

    /** 許可されていない */
    Denied,
}

object MediaPermission {

    /** 写真・動画を読む権限。Android 14 以降は「一部だけ許可」も選べるよう、READ_MEDIA_VISUAL_USER_SELECTED も宣言している */
    val read: Array<String> = arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)

    /** 写真に埋め込まれた位置を読む権限（編集の書き出しに、元の位置を写すため） */
    const val LOCATION: String = Manifest.permission.ACCESS_MEDIA_LOCATION

    /** 最初に求める権限。位置も同じ 1 回のダイアログで求める（写真と同じまとまりなので、ダイアログは増えない） */
    val request: Array<String> = read + LOCATION

    /** 写真に埋め込まれた位置を読めるか */
    fun canReadLocation(context: Context): Boolean = context.checkSelfPermission(LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * 写真の許可を求めても、Android がもうダイアログを出さないか（2 回断られたあと）。そのときは端末の設定へ案内する（J-6）。
     * rationale は shouldShowRequestPermissionRationale（1 回断られたあとは true。まだ求めていないときと、2 回断られたあとは false）。
     * deniedBefore は前に 1 回断られたことがあるか（前の起動も含む。端末ごとの印）、askedNow はこの画面で求めて返ってきた回数。
     * 断られた印があるのに rationale が false なら、もう出ない。印がなくても（端末の設定で取り消したあとなど）、
     * この画面で 2 回求めて許可がなければ設定へ案内する（ダイアログを閉じただけの 1 回目では案内しない）
     */
    fun deniedForGood(access: MediaAccess, rationale: Boolean, deniedBefore: Boolean, askedNow: Int): Boolean =
        access == MediaAccess.Denied && !rationale && (deniedBefore || askedNow >= 2)

    fun access(context: Context): MediaAccess {
        fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        return when {
            granted(Manifest.permission.READ_MEDIA_IMAGES) -> MediaAccess.Full
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> MediaAccess.Partial
            else -> MediaAccess.Denied
        }
    }
}
