package io.github.lighttable.ui.theme

import android.animation.ValueAnimator
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 動きのトークン（MASTER 3.7）。長さはミリ秒。
 * 端末の「アニメーションを削除」は、Compose のアニメーションと画面遷移が自分で従う（長さが 0 になる）。
 */
object LtMotion {
    /** 押したときの反応、チェックの出入り */
    const val QUICK = 120

    /** セグメント・チップの切り替え、表示の切り替え */
    const val STANDARD = 220

    /** 画面・シート・全画面表示が現れる */
    const val ENTER = 300

    /** 消える（現れるより短く） */
    const val EXIT = 200

    /** 主ボタンが、押しているあいだ少し縮む・戻る */
    const val PRESS = 160

    /** 丸の中のチェックが、線で書かれる・消える */
    const val CHECK_DRAW = 200

    /** SD の通知カードで、新しい写真が 1 枚ずつ上から収まる */
    const val DROP = 420

    val standardEasing = FastOutSlowInEasing
    val enterEasing = LinearOutSlowInEasing
    val exitEasing = FastOutLinearInEasing

    /** 押す・選ぶ・収まる動きの強い減速。すぐ応えて、弾まずに止まる（2026-12-27 に利用者が決めた） */
    val strongDecelerate: Easing = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

    /** 選んだ写真・押しているあいだの写真（未選択・選択中）・押しているあいだの主ボタンの大きさ（1 に対して） */
    const val SELECTED_SCALE = 0.84f
    const val PRESSED_SCALE = 0.95f
    const val SELECTED_PRESSED_SCALE = 0.8f
    const val BUTTON_PRESSED_SCALE = 0.96f

    /**
     * 全画面表示で写真をめくったあと、次の写真に収まる動き。指の速さを引き継ぐばね。
     * Compose の既定（やわらかいばね）だと収まるまで 0.5 秒ほどかかり、標準のギャラリーより鈍く感じるため、硬めにする
     */
    val pageSettle: AnimationSpec<Float> = spring(stiffness = Spring.StiffnessMedium, visibilityThreshold = 1f)

    /** インポートの全画面表示で、下の列が離れた写真まで流れる動き。pageSettle と同じ硬さ（値は写真の枚数なので、しきい値だけ細かい） */
    val stripGlide: AnimationSpec<Float> = spring(stiffness = Spring.StiffnessMedium, visibilityThreshold = 0.005f)

    /** 全画面表示で、拡大・縮小の限りを越えてつまんだ写真が、離したあと限りへ戻るばねの硬さ（揺り返さない） */
    const val ZOOM_BOUNCE_STIFFNESS = Spring.StiffnessMediumLow

    // ギャラリーで、写真・文字・線が画面に入ったときに 1 回だけ現れる動き（design-system/pages/gallery.md 4 章。案 2「紙」）。
    // 速めにスクロールしても動きが見えるように、はじめの値（560 / 640 / 480ms）より長くした

    /** 写真・キャプション・期間 · 機種が、薄く現れる */
    const val REVEAL = 800

    /** 題名と日付が、行の枠の中からせり上がる */
    const val TEXT_RISE = 720

    /** 日付の区切りの罫線を、左から右へ引く */
    const val LINE_DRAW = 560

    /** 振り付けの 1 段ぶんの間隔 */
    const val STAGGER = 70

    /** 始めに速く、終わりをゆっくり長く（Material 3 の emphasized decelerate）。せり上がりと線に使う */
    val emphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    /** 期間 · 機種が、薄く出ながら上がる量 */
    val gallerySubRise: Dp = 6.dp

    // 戻る（戻るジェスチャー・画面上の ←・戻るキー）で、今の画面がカードになって退く動き（SPEC 4.8。2026-12-28 に利用者が決めた）。
    // 値は新しい X の画面録画を測ったもの。計算は ui/navigation/BackPreview.kt の dragFrame・flyFrame・settleFrame

    /** 離して戻りが決まったあと、カードが右の外へ飛んでいく長さ */
    const val BACK_FLY = 200

    /** 取り消したあと、カードが全画面へ戻る長さ */
    const val BACK_SETTLE = 220

    /** NavHost が、戻りが決まったあと退く画面を片付けるまでの長さ（引いた分だけ短くなる）。見た目には出ない */
    const val BACK_HOLD = 300

    /** 指の動きに対して、カードが付いて動く割合（1 で指と同じだけ動く） */
    const val BACK_FOLLOW = 0.5f

    /** 今の画面がいちばん小さくなる率（Material 3 の予測型の戻る：全画面の面は 90% まで） */
    const val BACK_MIN_SCALE = 0.9f

    /** 縮んだ画面の角丸。端末の画面の角が丸くないときに使う（丸ければ画面の角と同じ半径。標準と同じ） */
    val backCorner: Dp = 28.dp

    /** 縮みの速さ：引いた距離がこの長さになると、縮む量の約 63% に届く（1 − e^(−距離 / これ)） */
    val backShrink: Dp = 28.dp

    /** 引く向きへの寄り：90% に縮んだとき、寄った側の画面の端に残す余白（指に付く分を除く） */
    val backEdgeGap: Dp = 8.dp

    /** 縮みがこの割合に届くまでに、角丸と後ろの暗さを出しきる（X では最初のコマからほぼ全部出ている） */
    const val BACK_CARD_AT = 0.15f

    /** 飛んでいく緩急。離した瞬間から速く、あとで緩む */
    val backFlyEasing: Easing = Easing { t -> 1f - (1f - t) * (1f - t) }
}

/**
 * 端末の設定でアニメーションが無効（アニメーターの再生時間が 0）なら false。
 * 画面を出したまま設定を切り替えても、すぐに受け取って変わる（I-18）
 */
@Composable
fun rememberAnimationsEnabled(): Boolean {
    var enabled by remember { mutableStateOf(ValueAnimator.getDurationScale() > 0f) }
    DisposableEffect(Unit) {
        val listener = ValueAnimator.DurationScaleChangeListener { scale -> enabled = scale > 0f }
        ValueAnimator.registerDurationScaleChangeListener(listener)
        // 登録するまでのあいだに変わった分も拾う
        enabled = ValueAnimator.getDurationScale() > 0f
        onDispose { ValueAnimator.unregisterDurationScaleChangeListener(listener) }
    }
    return enabled
}

/** 全画面表示のページめくり（LtMotion.pageSettle で収まる） */
@Composable
fun ltPagerFling(state: PagerState): TargetedFlingBehavior = PagerDefaults.flingBehavior(state, snapAnimationSpec = LtMotion.pageSettle)

/** 状態で変わる色を、standard（220ms）でなめらかに変える（選択の地・文字など） */
@Composable
fun animatedColor(target: Color, label: String = "color"): Color =
    animateColorAsState(target, tween(LtMotion.STANDARD, easing = LtMotion.standardEasing), label = label).value

/** 状態で変わる数（不透明度・割合など）を、なめらかに変える。長さの既定は standard */
@Composable
fun animatedFloat(target: Float, durationMillis: Int = LtMotion.STANDARD, label: String = "float"): Float =
    animateFloatAsState(target, tween(durationMillis, easing = LtMotion.standardEasing), label = label).value
