package io.github.lighttable.ui.theme

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/**
 * 窓の大きさと、それで決まる並べ方（SPEC 4.10）。端末ではなく窓の大きさで決めるので、分割画面・折りたたみの開閉・回転で、
 * その場で変わる（画面は作り直さない。値が変わると、読んでいる所だけが描き直される）。LtTheme.window から取る。
 *
 * @property width 窓の幅
 * @property height 窓の高さ
 * @property isLarge 短い辺が largeWindowMin（600）以上。大画面として扱う（スマホを横にしたギャラリー・ビューアは含めない）
 * @property isLandscape 横長の窓（幅 > 高さ）
 * @property gutter 左右の余白。600 未満は listGutter（20）のまま、600〜839 は 24、840 以上は 32
 */
@Immutable
data class LtWindow(
    val width: Dp,
    val height: Dp,
    val isLarge: Boolean,
    val isLandscape: Boolean,
    val gutter: Dp,
    /** 文章とリストの幅の上限（大画面だけ。スマホは Dp.Unspecified） */
    val readingMaxWidth: Dp,
    /** 下の操作バーのボタンを寄せる幅（大画面だけ。スマホは Dp.Unspecified） */
    val actionBarMaxWidth: Dp,
    /** 行の部品の中の余白（listGutter）に足して、左右の余白を gutter にする分。スマホは 0 */
    val extraGutter: Dp,
    /**
     * 幅の広い窓（幅 largeWindowMin 以上）。大画面でなくても（タブレットの上下の分割など、短い辺は 600 未満で幅が広い窓）、
     * 写真一覧の列数とライブラリのサムネイルの形は幅で決める（2026-12-05 に利用者が決めた）
     */
    val isWide: Boolean,
) {
    /** 大画面の横長の窓。写真を左、操作のまとまりを右の列に置く */
    val isLargeLandscape: Boolean get() = isLarge && isLandscape


    /** 中央の列（幅 readingMaxWidth まで）を窓の真ん中に置くときの、左右の空き。スマホと、窓が狭いときは 0 */
    val readingInset: Dp
        get() = if (isLarge) ((width - readingMaxWidth) / 2).coerceAtLeast(0.dp) else 0.dp

    companion object {
        /** 窓の大きさから決める（純粋な計算。単体テストで確かめる） */
        fun of(width: Dp, height: Dp, d: LtDimens = LtDimens()): LtWindow {
            val large = isLarge(width, height, d)
            // スマホは今のまま（スマホを横にして幅が 600 を超えても、大画面でなければ変えない）
            val gutter = when {
                !large -> d.listGutter
                width >= d.expandedWindowMin -> d.gutterExpanded
                // 大画面なら短い辺が largeWindowMin 以上なので、幅も必ずそれ以上
                else -> d.gutterMedium
            }
            return LtWindow(
                width = width,
                height = height,
                isLarge = large,
                isLandscape = width > height,
                gutter = gutter,
                readingMaxWidth = if (large) d.readingMaxWidth else Dp.Unspecified,
                actionBarMaxWidth = if (large) d.actionBarMaxWidth else Dp.Unspecified,
                extraGutter = (gutter - d.listGutter).coerceAtLeast(0.dp),
                isWide = width >= d.largeWindowMin,
            )
        }

        /**
         * 大画面か：窓の外枠の短い辺が largeWindowMin 以上。並べ方と画面の向き（ScreenRotation）の両方がこれで決める。
         * 端数は丸めない（599.5dp はスマホ。I-32）
         */
        fun isLarge(width: Dp, height: Dp, d: LtDimens = LtDimens()): Boolean = minOf(width, height) >= d.largeWindowMin

        /** 窓の大きさが分からないとき（プレビューの既定など）。デザインの基準のスマホ 412×915 */
        val Phone: LtWindow = of(412.dp, 915.dp)
    }
}

internal val LocalLtWindow = compositionLocalOf { LtWindow.Phone }

/**
 * 写真一覧のグリッドの列数（SPEC 4.3・4.10）。
 * スマホは標準 3 列で 2〜6 列。大画面は 1 枚が gridCellMax（160）を超えない最少の列数を標準にする。
 * 大画面でない窓も、幅が広ければ（タブレットの上下の分割など）同じく幅から決め、3 列より少なくしない
 * （幅 480 までは 3 列のまま。2026-12-05 に利用者が決めた）
 * （1 枚が約 140：タブレット横 1219dp で 8 列、縦 813dp で 6 列、折りたたみ 690dp で 5 列）。
 * ピンチで変えた分は「標準からの段の差」として覚え、窓の大きさが変わっても同じ差で並べる。
 * 範囲は標準の半分（2 列より少なくはしない）から、標準＋3 列まで（スマホの 2〜6 列と同じ決め方）。
 */
object GridColumns {
    /** スマホの標準の列数 */
    const val PHONE_BASE = 3

    /** 列数の下限（どの窓でも） */
    const val MIN = 2

    /** 標準から増やせる段の数 */
    const val MAX_EXTRA = 3

    /** 窓の大きさから決める標準の列数 */
    fun base(window: LtWindow, cellMax: Dp = LtDimens().gridCellMax): Int =
        if (!window.isLarge) maxOf(PHONE_BASE, forWidth(window.width, cellMax)) else forWidth(window.width, cellMax)

    /** 幅 [width] に、1 枚が [cellMax] を超えない最少の列数（大画面のインポートも、写真の欄の幅からこれで決める） */
    fun forWidth(width: Dp, cellMax: Dp = LtDimens().gridCellMax): Int = ceil(width / cellMax).toInt().coerceAtLeast(MIN)

    /** インポートのスマホの列数 */
    const val IMPORT_PHONE = 4

    /**
     * インポートの列数。大画面は写真の欄の幅 [width] から（forWidth）。大画面でない窓も、幅が広ければ同じく幅から決め、
     * スマホの 4 列より少なくしない（スマホの縦 412dp は 4 列のまま。幅の広い窓は 2026-12-05 に利用者が決めた）
     */
    fun forImport(window: LtWindow, width: Dp, cellMax: Dp = LtDimens().gridCellMax): Int =
        if (window.isLarge) forWidth(width, cellMax) else maxOf(IMPORT_PHONE, forWidth(width, cellMax))

    fun range(base: Int): IntRange = maxOf(MIN, base / 2)..base + MAX_EXTRA

    /** 標準からの段の差 step で並べる列数 */
    fun columns(base: Int, step: Int): Int = (base + step).coerceIn(range(base))
}

/**
 * 中身を幅 readingMaxWidth（640）までにして、窓の中央に置く（大画面の設定・フォルダを表示・初回・取り込みの進捗。SPEC 4.10）。
 * スマホでは何もしない。LazyColumn には、押せる範囲を全幅に残すため、この代わりに contentPadding で readingInset を空ける
 */
@Composable
@ReadOnlyComposable
fun Modifier.readingWidth(): Modifier {
    val w = LtTheme.window
    return if (w.isLarge) this.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = w.readingMaxWidth).fillMaxWidth() else this
}
