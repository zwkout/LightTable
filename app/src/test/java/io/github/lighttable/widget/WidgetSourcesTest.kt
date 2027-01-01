package io.github.lighttable.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 設定の画面で、いま一覧にないもの（見えないもの）を保存に残す（SPEC 4.5。2026-12-03 に利用者が決めた） */
class WidgetSourcesTest {
    // 一覧にあるのはアルバム 1・2、タグ 10、機種 A。登録を解除したアルバム 3、写真が 0 枚のタグ 11、写真が 0 枚の機種 B は一覧にない
    private val now = WidgetSources(
        albumIds = setOf(1L, 2L),
        tagIds = setOf(10L),
        cameraKeys = setOf("A"),
        unknownCamera = false,
        existingTagIds = setOf(10L, 11L),
    )

    private val saved = WidgetConfig(
        albumIds = listOf(1L, 3L),
        tagIds = listOf(10L, 11L, 12L),
        cameraKeys = listOf("A", "B"),
        unknownCamera = true,
        monochrome = true,
    )

    @Test
    fun 画面には今あるものだけを出す() {
        assertEquals(
            WidgetConfig(albumIds = listOf(1L), tagIds = listOf(10L), cameraKeys = listOf("A"), unknownCamera = false, monochrome = true),
            saved.visibleIn(now),
        )
    }

    @Test
    fun 見えないものは保存に残し_消したタグだけを外す() {
        assertEquals(
            "タグ 12 は消した（戻らないので、保存から片づける）",
            saved.copy(tagIds = listOf(10L, 11L)),
            saved.toSave(now),
        )
    }

    @Test
    fun 開いて何も変えずに閉じたら設定は変わっていない() {
        val applied = saved.copy(tagIds = listOf(10L, 11L))
        assertFalse(WidgetConfigActivity.needsApply(applied.toSave(now), applied, showsLogo = false))
    }

    @Test
    fun 選んだものが全部見えなくても保存には残る() {
        val hidden = WidgetConfig(albumIds = listOf(3L), cameraKeys = listOf("B"))
        assertFalse("画面では何も選んでいない", hidden.visibleIn(now).hasSource)
        assertEquals(hidden, hidden.toSave(now))
        assertTrue(hidden.toSave(now).hasSource)
    }

    @Test
    fun まとめて外すのは画面に出ているものだけ() {
        assertEquals(
            WidgetConfig(albumIds = listOf(3L), tagIds = listOf(11L, 12L), cameraKeys = listOf("B"), unknownCamera = true, monochrome = true),
            saved.clearedVisible(now),
        )
    }
}
