package io.github.lighttable.ui.catalog

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.lighttable.data.db.PhotoEntity
import io.github.lighttable.data.repo.PhotoQuery
import io.github.lighttable.ui.appContainer
import io.github.lighttable.ui.components.LtSubHeader
import io.github.lighttable.ui.components.LtTagChip
import io.github.lighttable.ui.components.LtTextAction
import io.github.lighttable.ui.gallery.GalleryContent
import io.github.lighttable.ui.gallery.GalleryMotionSpec
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.flowOf

/**
 * 部品カタログの「ギャラリーの動き」（design-system/pages/gallery.md 6 章）。デバッグビルドだけ。
 * 登録したアルバムの写真で、値をスライダーで変え、「もう一度」で冒頭から見直す。
 * ここで決めた値は Motion.kt と gallery.md 4 章に書き戻す（本番の画面へは渡さない）。文言は見本なので直書き。
 */
@Composable
fun GalleryMotionLab(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val c = appContainer()
    val albums by remember { c.albums.observeSummaries() }.collectAsState(emptyList())
    var albumId by remember { mutableStateOf<Long?>(null) }
    val id = albumId ?: albums.firstOrNull()?.id
    val photos: List<PhotoEntity>? by remember(id) { id?.let { c.photos.observe(PhotoQuery.Album(it)) } ?: flowOf(null) }.collectAsState(null)

    var tuning by remember { mutableStateOf(false) }
    var replay by remember { mutableIntStateOf(0) }
    var reveal by remember { mutableFloatStateOf(LtMotion.REVEAL.toFloat()) }
    var textRise by remember { mutableFloatStateOf(LtMotion.TEXT_RISE.toFloat()) }
    var lineDraw by remember { mutableFloatStateOf(LtMotion.LINE_DRAW.toFloat()) }
    var stagger by remember { mutableFloatStateOf(LtMotion.STAGGER.toFloat()) }
    var riseFraction by remember { mutableFloatStateOf(1f) }
    var subRise by remember { mutableFloatStateOf(LtMotion.gallerySubRise.value) }
    val spec = GalleryMotionSpec(
        reveal = reveal.roundToInt(),
        textRise = textRise.roundToInt(),
        lineDraw = lineDraw.roundToInt(),
        stagger = stagger.roundToInt(),
        textRiseFraction = riseFraction,
        subRise = subRise.dp,
    )

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        LtSubHeader("ギャラリーの動き", onBack = onBack) {
            LtTextAction(if (tuning) "閉じる" else "調整", { tuning = !tuning })
            LtTextAction("もう一度", { replay++ })
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            albums.forEach { a -> LtTagChip(a.title, a.id == id, { albumId = a.id; replay++ }) }
        }
        AnimatedVisibility(tuning) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Tune("現れる", reveal, 0f..1200f, "ms") { reveal = it }
                Tune("文字のせり上がり", textRise, 0f..1200f, "ms") { textRise = it }
                Tune("線を引く", lineDraw, 0f..1200f, "ms") { lineDraw = it }
                Tune("間隔", stagger, 0f..200f, "ms") { stagger = it }
                Tune("文字のせり上がり量", riseFraction, 0f..1f, "行") { riseFraction = it }
                Tune("期間 · 機種のずれ", subRise, 0f..24f, "dp") { subRise = it }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val list = photos
            if (id == null) {
                Text("アルバムを登録すると、ここで見られます", Modifier.padding(16.dp), style = LtTheme.typography.body, color = LtTheme.colors.inkMuted)
            } else if (list != null) {
                val title = albums.firstOrNull { it.id == id }?.title.orEmpty()
                // 「もう一度」で作り直し、現れたものの覚えを消す
                key(replay) {
                    GalleryContent(title, list, onOpen = {}, modifier = Modifier.fillMaxSize(), motion = spec)
                }
            }
        }
    }
}

@Composable
private fun Tune(label: String, value: Float, range: ClosedFloatingPointRange<Float>, unit: String, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val shown = if (range.endInclusive <= 2f) "%.2f".format(value) else value.roundToInt().toString()
        Text("$label $shown$unit", Modifier.width(150.dp), style = LtTheme.typography.meta, color = LtTheme.colors.ink)
        val c = LtTheme.colors
        Slider(
            value, onChange, Modifier.weight(1f), valueRange = range,
            colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent, inactiveTrackColor = c.surfaceVariant),
        )
    }
}
