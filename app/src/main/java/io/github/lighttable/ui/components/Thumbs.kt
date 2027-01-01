package io.github.lighttable.ui.components

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.exif.RawPairing
import io.github.lighttable.ui.preview.SampleData
import io.github.lighttable.ui.theme.LightTableTheme
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import io.github.lighttable.ui.theme.animatedColor
import io.github.lighttable.ui.theme.animatedFloat

/** インポートのサムネイルの状態 */
enum class SelectState {
    Unselected,
    Selected,
    Imported,

    /** v1 では取り込めない形式（CR3 だけの写真など）。バッジに形式を出す */
    Unavailable,
}

/**
 * インポートの選択できるサムネイル（正方形）。DESIGN.md 3 章。
 * 右下に丸い印（24、白の縁 2）。
 * - 未選択：中が少し暗い、空の丸（写真一覧の選択モードと同じ。チェックは出さない。2026-11-13 にそろえた）
 * - 選択中：アクセント色の丸に白いチェック。写真を白く薄くする
 * - 取込済：緑の丸に白いチェック（薄くしない）。選択できない
 * - 取り込めない形式：印は出さず、左下にラベルで形式（badge、例：CR3）を出す。選択できない
 * 動画は左下に再生アイコンと再生時間を出す。
 * 長押しで大きく表示する（onLongClick。取込済でも開ける。長押しのあとは選択を切り替えない。SPEC 4.2）。
 * 写真の上には押したときの影を出さない。代わりに、押しているあいだ写真が少し縮み、選ぶと縮んだまま止まる（MASTER 4.1。selectScale）。
 */
@Composable
fun SelectableThumb(
    source: ThumbSource,
    state: SelectState,
    label: String,
    onToggle: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    videoDuration: String? = null,
    badge: String? = null,
) {
    val colors = LtTheme.colors
    val disabledState = state == SelectState.Imported || state == SelectState.Unavailable
    val stateText = stringResource(
        when (state) {
            SelectState.Selected -> R.string.cd_selected
            SelectState.Unselected -> R.string.cd_not_selected
            SelectState.Imported -> R.string.import_badge_imported
            SelectState.Unavailable -> R.string.cd_unavailable
        },
    )
    val longClickLabel = stringResource(R.string.action_view_large)
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    Box(
        modifier
            .aspectRatio(1f)
            // 取込済でも長押しは効くので、押せる状態のまま。選べないことは stateDescription で伝える
            .combinedClickable(
                interactionSource = press,
                indication = photoFocusRing(),
                role = Role.Checkbox,
                onLongClickLabel = longClickLabel,
                onLongClick = onLongClick,
                onClick = { if (!disabledState) onToggle() },
            )
            .semantics {
                toggleableState = ToggleableState(state == SelectState.Selected)
                contentDescription = label
                stateDescription = stateText
            },
    ) {
        // 写真と、写真に付くラベルはいっしょに縮む。選ぶ印の丸は、押す場所が動いて見えないように元の位置のまま
        Box(Modifier.fillMaxSize().selectScale(selected = state == SelectState.Selected, pressed = pressed && !disabledState)) {
            ThumbImage(source, Modifier.fillMaxSize())
            val overlay = animatedFloat(if (state == SelectState.Selected) 1f else 0f, label = "selectedOverlay")
            if (overlay > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = overlay }.background(colors.selectedOverlay))
            if (state == SelectState.Unavailable) {
                // 動画の時間と同じ黒い札（写真の上の文字は scrimLabel のピル。MASTER 3.1。2026-12-05 に利用者が決めた。前は白い札）
                Text(
                    badge.orEmpty(),
                    Modifier.align(Alignment.BottomStart).padding(LABEL_INSET)
                        .clip(LtTheme.shapes.badge).background(colors.scrimLabel).padding(horizontal = LABEL_PADDING_H, vertical = LABEL_PADDING_V),
                    style = LtTheme.typography.badge,
                    color = colors.onAccent,
                )
            }
            if (videoDuration != null && state != SelectState.Unavailable) {
                VideoLabel(videoDuration, Modifier.align(Alignment.BottomStart).padding(LABEL_INSET))
            }
        }
        if (state != SelectState.Unavailable) {
            // 選ぶと丸の色が、なめらかに変わる
            val fill = animatedColor(
                when (state) {
                    SelectState.Selected -> colors.accent
                    SelectState.Imported -> colors.importedMark
                    else -> colors.selectHint
                },
                "badgeFill",
            )
            RoundCheckBadge(fill, checked = state != SelectState.Unselected, Modifier.align(Alignment.BottomEnd).padding(SELECT_BADGE_INSET))
        }
    }
}

/**
 * 動画の札：再生のアイコンと長さ（写真の左下。インポートと写真一覧で同じ形）。
 * 幅が足りないとき（列を増やした一覧の縦長の動画、文字を大きくしたとき）は、長さを切らずに、アイコンだけにする
 */
@Composable
private fun VideoLabel(duration: String, modifier: Modifier) {
    val colors = LtTheme.colors
    Layout(
        content = {
            Icon(painterResource(R.drawable.ic_play), null, Modifier.size(VIDEO_ICON), tint = colors.onAccent)
            Text(duration, style = LtTheme.typography.metaTiny, color = colors.onAccent, maxLines = 1, softWrap = false)
        },
        modifier.clip(LtTheme.shapes.badge).background(colors.scrimLabel).padding(horizontal = LABEL_PADDING_H, vertical = LABEL_PADDING_V),
    ) { measurables, constraints ->
        val icon = measurables[0].measure(Constraints())
        val text = measurables[1].measure(Constraints())
        val gap = VIDEO_ICON_GAP.roundToPx()
        val full = icon.width + gap + text.width
        val withText = full <= constraints.maxWidth
        val h = maxOf(icon.height, text.height)
        layout(if (withText) full else icon.width, h) {
            icon.placeRelative(0, (h - icon.height) / 2)
            if (withText) text.placeRelative(icon.width + gap, (h - text.height) / 2)
        }
    }
}

/**
 * 選べる写真の、押す・選ぶ動き（インポートと、写真一覧の選択モード）。押しているあいだ少し縮み、選ぶともう少し縮んで角が丸くなる。
 * 弾ませず、まわりの写真の位置も変えない（描く大きさだけを変える。MASTER 3.7・4.1。2026-12-27 に利用者が決めた）
 */
@Composable
private fun Modifier.selectScale(selected: Boolean, pressed: Boolean): Modifier {
    val spec = tween<Float>(LtMotion.STANDARD, easing = LtMotion.strongDecelerate)
    val scale by animateFloatAsState(
        when {
            selected && pressed -> LtMotion.SELECTED_PRESSED_SCALE
            selected -> LtMotion.SELECTED_SCALE
            pressed -> LtMotion.PRESSED_SCALE
            else -> 1f
        },
        spec,
        label = "selectScale",
    )
    val round by animateFloatAsState(if (selected) 1f else 0f, spec, label = "selectRound")
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
        clip = round > 0f
        shape = RoundedCornerShape(SELECTED_CORNER * round)
    }
}

/**
 * 写真の角の印（写真一覧の SelectBadge、インポートの印）の、写真の角からの内側の空き
 */
val SELECT_BADGE_INSET = 6.dp

/**
 * 選択モードの印（SPEC 4.3.5）：24 の丸、白の縁 2。未選択は selectHint、選択中はアクセント色に白いチェック（出入りは少し動く）。
 * 写真一覧のグリッドとギャラリーで使う
 */
@Composable
fun SelectBadge(selected: Boolean, modifier: Modifier = Modifier) {
    val colors = LtTheme.colors
    RoundCheckBadge(animatedColor(if (selected) colors.accent else colors.selectHint, "selectBadge"), checked = selected, modifier)
}

/**
 * 写真の角の丸い印（24、白の縁 2）。fill は中の色（未選択は少し暗く、選択中はアクセント、取込済は緑）。
 * チェックは checked のときだけ（出入りは少し動く）。写真一覧・ギャラリーの印（SelectBadge）とインポートの印で同じ形（I-12）
 */
@Composable
private fun RoundCheckBadge(fill: Color, checked: Boolean, modifier: Modifier) {
    Box(
        modifier.size(BADGE_SIZE)
            // 中の色は縁の中ほどまで塗る。縁の外側まで塗ると、縮んだ写真の外（白い地）にかかる所で、丸の外に色がにじむ
            .drawBehind { drawCircle(fill, radius = (size.minDimension - BADGE_RING.toPx()) / 2) }
            .border(BADGE_RING, LtTheme.colors.background, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        RevealCheck(checked, BADGE_CHECK)
    }
}

/**
 * 写真一覧のサムネイル。正方形のマスに描く。
 * fit = true（比率そのまま）：マスの中に、元の比率のまま収める（長い辺がマスいっぱい。まわりは地の白）。
 * fit = false（正方形）：中央を切り取って、マスいっぱいに描く。
 */
@Composable
fun FitThumb(
    source: ThumbSource,
    fit: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    /** 選択モードの印。null は選択モードでない */
    selected: Boolean? = null,
    /**
     * 組（RAW+JPG、編集の書き出しと元）の印の読み上げ。null でなければ、右下に小さな重なりの印を出す
     * （文字・枚数は出さない。全部の写真に付くことが多いので、小さく薄くする）。[PairBadge] の [pairBadgeLabel] で作る
     */
    stack: String? = null,
    /** 動画の長さ。null でなければ、左下に再生のアイコンと長さの札を出す（2026-12-29 に利用者が決めた） */
    videoDuration: String? = null,
    /** 写真そのものに付ける Modifier（ビューアへ広がる共有要素など） */
    imageModifier: Modifier = Modifier,
) {
    val colors = LtTheme.colors
    val overlay = animatedFloat(if (selected == true) 1f else 0f, label = "selectedOverlay")
    val stateText = selected?.let { stringResource(if (it) R.string.cd_selected else R.string.cd_not_selected) }
    // 押す操作の名前（読み上げで「ダブルタップして開く」）。写真の名前は contentDescription で読む
    val openLabel = stringResource(R.string.action_open)
    // 選択モードのあいだは、読み上げで選択の状態が伝わるよう Checkbox の toggleable にする（MASTER 8 章）。
    // 写真の上には押したときの影を出さない（MASTER 4.1。開く動きと、選択モードでは写真が縮む動きで反応が伝わる）。
    // 長押し（となぞり）は、呼ぶ側のグリッド（dragSelect）と読み上げの操作で受ける
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val interaction = if (selected == null) {
        Modifier.clickable(interactionSource = null, indication = photoFocusRing(), role = Role.Image, onClickLabel = openLabel, onClick = onClick)
    } else {
        Modifier.toggleable(value = selected, interactionSource = press, indication = photoFocusRing(), role = Role.Checkbox, onValueChange = { onClick() })
    }
    Box(
        modifier
            .aspectRatio(1f)
            .then(interaction)
            .semantics {
                if (label != null) contentDescription = label
                if (stateText != null) stateDescription = stateText
            },
        contentAlignment = Alignment.Center,
    ) {
        // 比率そのまま ⇄ 正方形は、写真の枠がなめらかに伸び縮みする（中は常に切り取りなので、比率そのままの枠では写真の全体が見える）
        val (fw, fh) = fitFractions(source.aspect)
        val w = animatedFloat(if (fit) fw else 1f, LtMotion.ENTER, "fitW")
        val h = animatedFloat(if (fit) fh else 1f, LtMotion.ENTER, "fitH")
        // 印は写真の角に付ける（比率そのままでも、白い余白に浮かないように）
        Box(Modifier.fillMaxWidth(w).fillMaxHeight(h)) {
            // 選択モードでは、押す・選ぶと写真が縮む。組の印と動画の札は写真といっしょに縮み、選ぶ印の丸は元の位置のまま
            Box(Modifier.fillMaxSize().selectScale(selected = selected == true, pressed = selected != null && pressed)) {
                // 選択中は写真を白く薄くする（SPEC 4.3.5）
                ThumbImage(source, Modifier.fillMaxSize().then(imageModifier).drawWithContent {
                    drawContent()
                    if (overlay > 0f) drawRect(colors.selectedOverlay.copy(alpha = colors.selectedOverlay.alpha * overlay))
                })
                if (videoDuration != null) VideoLabel(videoDuration, Modifier.align(Alignment.BottomStart).padding(LABEL_INSET))
                if (stack != null) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(STACK_INSET).clip(LtTheme.shapes.badge).background(colors.photoMark).padding(STACK_PADDING),
                    ) {
                        Icon(painterResource(R.drawable.ic_stack), stack, Modifier.size(STACK_ICON), tint = colors.onAccent)
                    }
                }
            }
            if (selected != null) SelectBadge(selected, Modifier.align(Alignment.TopEnd).padding(SELECT_BADGE_INSET))
        }
    }
}

/**
 * 組の中身（印の読み上げ）。一覧に出るのは組の代表なので、代表のファイル名だけで決まる：代表が編集の書き出しなら編集の組
 * （編集の書き出しは組に入ると代表になる）、そうでなければ RAW と代表の形式の組（C-20）
 */
sealed interface PairBadge {
    data object Edited : PairBadge
    data class Raw(val format: String) : PairBadge

    companion object {
        fun of(primaryFileName: String): PairBadge =
            if (RawPairing.editNumber(primaryFileName) != null) Edited else Raw(RawPairing.formatLabel(listOf(primaryFileName)))
    }
}

/** 組の印の読み上げ（「RAW と JPG」「編集した写真と元の写真」） */
@Composable
fun pairBadgeLabel(primaryFileName: String): String = when (val b = PairBadge.of(primaryFileName)) {
    PairBadge.Edited -> stringResource(R.string.cd_shot_edited)
    is PairBadge.Raw -> stringResource(R.string.cd_shot_pair, b.format)
}

/** 比率そのまま表示で、マスに対する幅と高さの割合（長い辺をマスいっぱいにする） */
internal fun fitFractions(aspect: Float): Pair<Float, Float> =
    if (aspect >= 1f) 1f to 1f / aspect else aspect to 1f

/** 写真の上のラベル（形式・動画の時間）の、角からの空きと、中の左右・上下の余白。動画のアイコンと時間の間 */
private val LABEL_INSET = 6.dp
private val LABEL_PADDING_H = 6.dp
private val LABEL_PADDING_V = 2.dp
private val VIDEO_ICON = 9.dp
private val VIDEO_ICON_GAP = 3.dp

/** 選んだ写真の角丸 */
private val SELECTED_CORNER = 4.dp

/** 写真の角の丸い印の直径、白の縁、中のチェック */
private val BADGE_SIZE = 24.dp
private val BADGE_RING = 2.dp
private val BADGE_CHECK = 13.dp

/** 組の印の、角からの空き、中の余白、アイコン */
private val STACK_INSET = 5.dp
private val STACK_PADDING = 2.dp
private val STACK_ICON = 10.dp

@Preview(widthDp = 412)
@Composable
private fun SelectableThumbPreview() = LightTableTheme {
    Row(Modifier.background(LtTheme.colors.background), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        val m = Modifier.weight(1f)
        SelectableThumb(ThumbSource.Swatch(SampleData.palette[0]), SelectState.Selected, "L1004120.DNG", {}, {}, m)
        SelectableThumb(ThumbSource.Swatch(SampleData.palette[2]), SelectState.Unselected, "L1004121.DNG", {}, {}, m)
        SelectableThumb(ThumbSource.Swatch(SampleData.palette[4]), SelectState.Imported, "L1004122.DNG", {}, {}, m)
        SelectableThumb(ThumbSource.Swatch(SampleData.palette[5]), SelectState.Unselected, "L1004123.MOV", {}, {}, m, videoDuration = "0:42")
    }
}

@Preview(widthDp = 412)
@Composable
private fun FitThumbPreview() = LightTableTheme {
    Row(Modifier.background(LtTheme.colors.background), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        listOf(3f / 2f, 2f / 3f, 1f).forEachIndexed { i, a ->
            FitThumb(ThumbSource.Swatch(SampleData.palette[i * 4], a), fit = true, onClick = {}, modifier = Modifier.width(136.dp))
        }
    }
}
