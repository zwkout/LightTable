package io.github.lighttable.ui.theme

import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo

private val LocalLtColors = staticCompositionLocalOf { lightLtColors() }
private val LocalLtTypography = staticCompositionLocalOf { LtTypography() }
private val LocalLtShapes = staticCompositionLocalOf { LtShapes() }
private val LocalLtDimens = staticCompositionLocalOf { LtDimens() }

/** 画面からトークンを取る入口：LtTheme.colors.ink など */
object LtTheme {
    val colors: LtColors
        @Composable @ReadOnlyComposable get() = LocalLtColors.current
    val typography: LtTypography
        @Composable @ReadOnlyComposable get() = LocalLtTypography.current
    val shapes: LtShapes
        @Composable @ReadOnlyComposable get() = LocalLtShapes.current
    val dimens: LtDimens
        @Composable @ReadOnlyComposable get() = LocalLtDimens.current
    /** 窓の大きさと、それで決まる並べ方（SPEC 4.10） */
    val window: LtWindow
        @Composable @ReadOnlyComposable get() = LocalLtWindow.current
}

/**
 * LightTable のテーマ。トークンは LtTheme から取る。
 * Material 3 の部品（ダイアログ・シートなど）も同じ色と書体になるよう、MaterialTheme にも写す。
 */
@Composable
fun LightTableTheme(
    accent: Color = LtAccent.Vermilion.color,
    content: @Composable () -> Unit,
) {
    val colors = remember(accent) { lightLtColors(accent) }
    val typography = remember { LtTypography() }
    val scheme = remember(colors) {
        lightColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            secondary = colors.ink,
            onSecondary = colors.background,
            background = colors.background,
            onBackground = colors.ink,
            surface = colors.background,
            onSurface = colors.ink,
            surfaceVariant = colors.surfaceVariant,
            onSurfaceVariant = colors.inkMuted,
            surfaceContainer = colors.surface,
            surfaceContainerLow = colors.surface,
            surfaceContainerHigh = colors.surfaceVariant,
            outline = colors.outline,
            outlineVariant = colors.divider,
            // 入力欄のエラー（枠・名前・エラー文・カーソル）はアクセントの朱。危険色は持たない（MASTER 3.1。
            // 2026-12-05 に利用者が決めた。前は M3 の既定の赤。I-19）
            error = colors.accent,
            onError = colors.onAccent,
            errorContainer = colors.surface,
            onErrorContainer = colors.accent,
        )
    }
    val materialType = remember {
        Typography(
            titleLarge = typography.screenTitle,
            titleMedium = typography.sectionTitle,
            bodyLarge = typography.body,
            bodyMedium = typography.body,
            labelLarge = typography.label,
            labelMedium = typography.label,
            // 入力欄の浮いた名前とエラー文（I-19）
            bodySmall = typography.fieldSupport,
        )
    }
    val shapes = remember { LtShapes() }
    // M3 のシートの上の角とダイアログの角（既定は 28）を、トークンの 24 にする（I-20）
    val materialShapes = remember(shapes) { Shapes(extraLarge = shapes.sheet) }
    // 窓の大きさ（分割画面・折りたたみの開閉・回転で変わる。画面は作り直さないので、ここで読み直して配る）
    val dimens = remember { LtDimens() }
    // 窓の大きさ（px）。測れないとき（0×0）はスマホとして扱う
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val window = remember(size, density, dimens) {
        with(density) { LtWindow.of(size.width.toDp(), size.height.toDp(), dimens) }
    }
    CompositionLocalProvider(
        LocalLtColors provides colors,
        LocalLtWindow provides window,
        LocalLtTypography provides typography,
        LocalLtShapes provides shapes,
        LocalLtDimens provides dimens,
        LocalTextSelectionColors provides TextSelectionColors(colors.accent, colors.accent.copy(alpha = 0.3f)),
    ) {
        MaterialTheme(colorScheme = scheme, shapes = materialShapes, typography = materialType, content = content)
    }
}
