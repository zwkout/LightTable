package io.github.lighttable.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import io.github.lighttable.R

/**
 * アプリのアイコンの長押しのメニューの「ウィジェットを追加」（SPEC 4.5）。設定画面を開き、決めたらホーム画面に置いてもらう。
 * ホーム画面がウィジェットを置く要求に応じないと、押しても何も置かれないので、そのときは出さない。
 * マニフェストの固定のショートカットはアプリから消せないので、アプリが起きるたびに（LightTableApp.onCreate）付け外しする
 */
object WidgetShortcut {
    const val ID = "add_widget"
    private const val ACTION = "io.github.lighttable.action.ADD_WIDGET"

    fun update(context: Context) {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        val existing = manager.dynamicShortcuts.find { it.id == ID }
        if (!AppWidgetManager.getInstance(context).isRequestPinAppWidgetSupported) {
            if (existing != null) manager.removeDynamicShortcuts(listOf(ID))
            return
        }
        val label = context.getString(R.string.widget_add)
        // 裏から何度も足すと端末に回数を絞られるので、ないときと文言が変わったとき（端末の言語を変えた）だけ足す
        if (existing != null && existing.shortLabel == label) return
        val info = ShortcutInfo.Builder(context, ID)
            .setShortLabel(label)
            .setIcon(Icon.createWithResource(context, R.drawable.ic_shortcut_widget))
            .setIntent(Intent(ACTION).setClass(context, WidgetConfigActivity::class.java))
            .build()
        runCatching { manager.addDynamicShortcuts(listOf(info)) }
    }
}
