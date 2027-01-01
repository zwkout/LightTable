package io.github.lighttable.ui.navigation

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import io.github.lighttable.ui.theme.LtMotion

// 写真一覧（グリッド・ギャラリー）の写真と、ビューアの写真をつなぐ動き（共有要素）。
// 一覧で押した写真がそのまま広がってビューアになり、閉じると一覧の位置へ戻る。

/** LtNavHost の SharedTransitionLayout。プレビューやカタログでは null（動きなし） */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransition = compositionLocalOf<SharedTransitionScope?> { null }

/** 今の画面の遷移（NavHost の composable の AnimatedContentScope） */
val LocalNavAnimation = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** 写真の共有要素。key は写真の id。一覧とビューアで同じ id の写真がつながる */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedPhoto(photoId: Long): Modifier {
    val shared = LocalSharedTransition.current ?: return this
    val anim = LocalNavAnimation.current ?: return this
    return with(shared) {
        this@sharedPhoto.sharedElement(
            rememberSharedContentState(key = "photo-$photoId"),
            animatedVisibilityScope = anim,
            boundsTransform = { _, _ -> tween(LtMotion.ENTER, easing = LtMotion.standardEasing) },
        )
    }
}

/**
 * 写真が広がる・縮む動き（共有要素）のあいだも、写真より上に描く（ビューアの上下の表示）。
 * 共有要素の写真は動きのあいだ画面のいちばん上に描かれるので、そのままだと縦長の写真が一瞬、下の撮影情報に重なる。
 * 上に描くあいだは画面の遷移の薄くなる動きが届かないので、同じ長さで自分で薄くする
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.aboveSharedPhotos(): Modifier {
    val shared = LocalSharedTransition.current ?: return this
    val anim = LocalNavAnimation.current ?: return this
    val alpha by anim.transition.animateFloat(transitionSpec = { tween(LtMotion.ENTER) }, label = "aboveShared") { state ->
        if (state == EnterExitState.Visible) 1f else 0f
    }
    return with(shared) { this@aboveSharedPhotos.renderInSharedTransitionScopeOverlay(zIndexInOverlay = 1f) }
        .graphicsLayer { this.alpha = alpha }
}
