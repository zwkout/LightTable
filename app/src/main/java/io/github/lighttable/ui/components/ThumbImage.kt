package io.github.lighttable.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import io.github.lighttable.R
import io.github.lighttable.ui.theme.LtTheme

/** サムネイルに描くもの */
@Immutable
sealed interface ThumbSource {
    /** 写真の縦横比（幅 / 高さ） */
    val aspect: Float

    /** デザインと同じ単色の四角（プレビューと見本用） */
    data class Swatch(val color: Color, override val aspect: Float = 3f / 2f) : ThumbSource

    /** 実際の写真。model は Coil に渡すもの（MediaThumbnail、RawPreview、URI など） */
    data class Image(val model: Any, override val aspect: Float) : ThumbSource
}

/** 写真を読み込んでいるあいだの四角、その中央のロゴ、読めなかったときのアイコンの色 */
@Immutable
data class PlaceholderColors(val ground: Color, val mark: Color, val icon: Color) {
    companion object {
        /** 白地 */
        @Composable
        fun onLight() = LtTheme.colors.run { PlaceholderColors(surfaceVariant, placeholderMark, inkMuted) }

        /** 黒地（インポートの全画面表示）。明るい四角だと、写真が出るまで光って見えるため */
        @Composable
        fun onDark() = LtTheme.colors.run { PlaceholderColors(viewerPlaceholder, viewerPlaceholderMark, onViewerMuted) }
    }
}

/**
 * サムネイルの中身を描く。大きさは呼ぶ側の modifier で決め、中身は中央を切り取って埋める。
 * 読み込み中は placeholder の色（ふつうは surfaceVariant）の四角、読めなかったときはそこに線のアイコンを 1 つ（MASTER 4.1）。
 * onReady は、写真（読めなかったときはそのアイコン）が出たときに呼ぶ。出てから動かすもの（SD の通知カードの写真）が使う
 */
@Composable
fun ThumbImage(source: ThumbSource, modifier: Modifier = Modifier, placeholder: PlaceholderColors = PlaceholderColors.onLight(), onReady: (() -> Unit)? = null) {
    when (source) {
        is ThumbSource.Swatch -> Box(modifier.background(source.color))
        is ThumbSource.Image -> {
            var failed by remember(source.model) { mutableStateOf(false) }
            Box(modifier.background(placeholder.ground), contentAlignment = Alignment.Center) {
                val context = LocalContext.current
                val request = remember(source.model) {
                    ImageRequest.Builder(context).data(source.model).memoryCacheKey(thumbCacheKey(source.model)).build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                    onError = { failed = true; onReady?.invoke() },
                    onSuccess = { failed = false; onReady?.invoke() },
                )
                if (failed) {
                    Icon(painterResource(R.drawable.ic_image_off), stringResource(R.string.cd_unreadable), Modifier.size(LtTheme.dimens.icon), tint = placeholder.icon)
                }
            }
        }
    }
}
