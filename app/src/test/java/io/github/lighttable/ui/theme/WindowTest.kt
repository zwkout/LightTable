package io.github.lighttable.ui.theme

import androidx.compose.ui.unit.dp
import io.github.lighttable.data.repo.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 窓の大きさで決める並べ方（SPEC 4.10） */
class WindowTest {
    private val phone = LtWindow.of(412.dp, 915.dp)
    private val tabletPortrait = LtWindow.of(812.8.dp, 1219.2.dp)
    private val tabletLandscape = LtWindow.of(1219.2.dp, 812.8.dp)
    private val foldable = LtWindow.of(690.3.dp, 829.dp)

    @Test
    fun phoneStaysAsIs() {
        assertFalse(phone.isLarge)
        assertEquals(20.dp, phone.gutter)
        assertEquals(0.dp, phone.extraGutter)
        assertEquals(0.dp, phone.readingInset)
        // スマホを横にしても大画面にはしない（ギャラリー・ビューアは 4.4・4.9 のまま）
        val sideways = LtWindow.of(915.dp, 412.dp)
        assertFalse(sideways.isLarge)
        assertEquals(20.dp, sideways.gutter)
    }

    @Test
    fun gutterByWidth() {
        assertTrue(tabletPortrait.isLarge)
        assertFalse(tabletPortrait.isLandscape)
        assertEquals(24.dp, tabletPortrait.gutter)
        assertEquals(32.dp, tabletLandscape.gutter)
        assertTrue(tabletLandscape.isLargeLandscape)
        assertEquals(24.dp, foldable.gutter)
        assertEquals(12.dp, tabletLandscape.extraGutter)
    }

    @Test
    fun largeFromShortSide600() {
        // 境目ちょうどは大画面、その直前はスマホ（横向きでも短い辺で決める）
        assertTrue(LtWindow.of(600.dp, 960.dp).isLarge)
        assertFalse(LtWindow.of(599.9.dp, 960.dp).isLarge)
        assertTrue(LtWindow.of(960.dp, 600.dp).isLarge)
        assertFalse(LtWindow.of(960.dp, 599.9.dp).isLarge)
        assertEquals(20.dp, LtWindow.of(960.dp, 599.9.dp).gutter)
    }

    @Test
    fun expandedGutterFromWidth840() {
        assertEquals(24.dp, LtWindow.of(600.dp, 960.dp).gutter)
        assertEquals(24.dp, LtWindow.of(839.9.dp, 960.dp).gutter)
        assertEquals(32.dp, LtWindow.of(840.dp, 960.dp).gutter)
        assertEquals(12.dp, LtWindow.of(840.dp, 960.dp).extraGutter)
    }

    @Test
    fun readingColumnIsCentered() {
        assertEquals((1219.2f - 640f) / 2, tabletLandscape.readingInset.value, 0.01f)
        assertEquals(25.15f, foldable.readingInset.value, 0.01f)
    }

    @Test
    fun gridColumnsFromCellSize() {
        assertEquals(3, GridColumns.base(phone))
        assertEquals(8, GridColumns.base(tabletLandscape))
        assertEquals(6, GridColumns.base(tabletPortrait))
        assertEquals(5, GridColumns.base(foldable))
    }

    @Test
    fun wideButLowWindowUsesWidthForColumns() {
        // タブレットの上下の分割など：短い辺は 600 未満でスマホの並べ方だが、列数は幅から（2026-12-05 に利用者が決めた）
        val split = LtWindow.of(1219.2.dp, 400.dp)
        assertFalse(split.isLarge)
        assertTrue(split.isWide)
        assertEquals(8, GridColumns.base(split))
        // スマホの縦は 3 列のまま（幅 480 まで）
        assertEquals(3, GridColumns.base(LtWindow.of(360.dp, 780.dp)))
        assertEquals(3, GridColumns.base(LtWindow.of(480.dp, 900.dp)))
        assertFalse(phone.isWide)
        assertEquals(4, GridColumns.base(LtWindow.of(599.dp, 400.dp)))
    }

    @Test
    fun importColumnsOnWideButLowWindow() {
        // スマホの縦は 4 列のまま。タブレットの上下の分割などは幅から（2026-12-05 に利用者が決めた）
        assertEquals(4, GridColumns.forImport(phone, 412.dp))
        assertEquals(4, GridColumns.forImport(LtWindow.of(360.dp, 780.dp), 360.dp))
        assertEquals(8, GridColumns.forImport(LtWindow.of(1219.2.dp, 400.dp), 1219.2.dp))
        // 大画面は今までどおり写真の欄の幅から（折りたたみの横で 3 列）
        assertEquals(3, GridColumns.forImport(LtWindow.of(829.dp, 690.3.dp), 829.dp - 360.dp))
    }

    @Test
    fun importColumnsFromPhotoArea() {
        // インポートの横長の窓は、右の列 360 を除いた幅で決める（目安 6 列）
        assertEquals(6, GridColumns.forWidth(1219.2.dp - 360.dp))
        assertEquals(6, GridColumns.forWidth(812.8.dp))
        assertEquals(5, GridColumns.forWidth(690.3.dp))
        assertEquals(2, GridColumns.forWidth(100.dp))
    }

    @Test
    fun phoneRangeIsTwoToSix() {
        assertEquals(2..6, GridColumns.range(3))
        assertEquals(3, GridColumns.columns(3, 0))
        assertEquals(2, GridColumns.columns(3, -5))
        assertEquals(6, GridColumns.columns(3, 9))
    }

    @Test
    fun stepCarriesAcrossWindows() {
        // スマホで 4 列（標準 +1）にしていれば、タブレット横では 9 列
        assertEquals(9, GridColumns.columns(8, 1))
        assertEquals(4..11, GridColumns.range(8))
    }

    @Test
    fun oldColumnsBecomeSteps() {
        assertEquals(0, SettingsRepository.stepFromColumns(3))
        assertEquals(-1, SettingsRepository.stepFromColumns(2))
        assertEquals(3, SettingsRepository.stepFromColumns(6))
    }
}
