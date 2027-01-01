package io.github.lighttable.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import java.util.regex.Pattern
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ベースラインプロファイルを作る。アプリを起動し、よく通る道（ライブラリ → 写真一覧 → ビューア）を一度なぞって、
 * そこで使われたコードを記録する。記録したコードは、入れた直後から事前にコンパイルされる。
 *
 * 画面の部品は、文言ではなく形で探す（端末の言語に左右されないように）：
 * - ライブラリの行：画面の幅いっぱいに近い、押せる部品
 * - 写真：読み上げの名前がファイル名（拡張子で終わる）の部品
 * 登録したフォルダや写真がない端末では、見つからない所から先を飛ばす（起動の分だけ記録する）。
 * 写真の削除・移動・取り込みなど、データを変える操作はしない。
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
        device.waitForIdle()
        library()
        if (openFirstRow()) {
            photoList()
            if (openFirstPhoto()) viewer()
            device.pressBack()
            device.waitForIdle()
        }
    }

    /** ライブラリ：一覧を上下に流し、タブを左右にめくる */
    private fun MacrobenchmarkScope.library() {
        val w = device.displayWidth
        val h = device.displayHeight
        device.swipe(w / 2, h * 3 / 4, w / 2, h / 3, 12)
        device.waitForIdle()
        device.swipe(w / 2, h / 3, w / 2, h * 3 / 4, 12)
        device.waitForIdle()
        repeat(2) {
            device.swipe(w * 4 / 5, h * 2 / 3, w / 5, h * 2 / 3, 12)
            device.waitForIdle()
        }
        repeat(2) {
            device.swipe(w / 5, h * 2 / 3, w * 4 / 5, h * 2 / 3, 12)
            device.waitForIdle()
        }
        // めくりが止まる前に行を探すと、探した部品が消えて落ちる（waitForIdle は Compose の惰性を待たない）
        Thread.sleep(SETTLE_MS)
    }

    /** ライブラリのいちばん上の行（アルバム）を開く。なければ false */
    private fun MacrobenchmarkScope.openFirstRow(): Boolean {
        val w = device.displayWidth
        val h = device.displayHeight
        val row = device.findObjects(By.pkg(PACKAGE).clickable(true))
            .filter { it.wide(w) && it.visibleBounds.top > h * 2 / 5 && it.visibleBounds.height() > h / 12 }
            .minByOrNull { it.visibleBounds.top } ?: return false
        row.click()
        device.waitForIdle()
        Thread.sleep(800)
        return true
    }

    /**
     * 写真一覧：上下に流し、止まるのを待つ。
     * 流れているあいだに写真をタップすると、流れが止まるだけで写真は開かない（waitForIdle は Compose の惰性を待たない）
     */
    private fun MacrobenchmarkScope.photoList() {
        val w = device.displayWidth
        val h = device.displayHeight
        repeat(2) {
            device.swipe(w / 2, h * 3 / 4, w / 2, h / 4, 10)
            device.waitForIdle()
        }
        repeat(2) {
            device.swipe(w / 2, h / 4, w / 2, h * 3 / 4, 10)
            device.waitForIdle()
        }
        // 最後はゆっくり戻して（惰性を付けない）、止まるのを待つ
        device.swipe(w / 2, h / 3, w / 2, h * 3 / 4, 60)
        Thread.sleep(SETTLE_MS)
    }

    /** 見えている写真を 1 枚開く。なければ false */
    private fun MacrobenchmarkScope.openFirstPhoto(): Boolean {
        val photo = device.findObject(By.pkg(PACKAGE).desc(FILE_NAME)) ?: return false
        photo.click()
        device.waitForIdle()
        // 開く動きと、大きい絵の読み込みを待つ
        Thread.sleep(SETTLE_MS)
        return true
    }

    /** ビューア：左右にめくって、戻る */
    private fun MacrobenchmarkScope.viewer() {
        val w = device.displayWidth
        val h = device.displayHeight
        repeat(2) {
            device.swipe(w * 4 / 5, h / 2, w / 5, h / 2, 10)
            device.waitForIdle()
            Thread.sleep(600)
        }
        device.swipe(w / 5, h / 2, w * 4 / 5, h / 2, 10)
        device.waitForIdle()
        Thread.sleep(600)
        // タップで上下の表示を出し入れする
        device.click(w / 2, h / 2)
        Thread.sleep(400)
        device.click(w / 2, h / 2)
        Thread.sleep(400)
        device.pressBack()
        device.waitForIdle()
        Thread.sleep(600)
    }

    private fun UiObject2.wide(screenWidth: Int): Boolean = visibleBounds.width() > screenWidth * 4 / 5

    private companion object {
        const val PACKAGE = "io.github.lighttable"

        /** 流れや開く動きが止まるまで待つ時間（ミリ秒） */
        const val SETTLE_MS = 1500L

        /** サムネイルの読み上げの名前（ファイル名）。「L1004195.JPG」など */
        val FILE_NAME: Pattern = Pattern.compile(".+\\.[A-Za-z0-9]{2,5}")
    }
}
