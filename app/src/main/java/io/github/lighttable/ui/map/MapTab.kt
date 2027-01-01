package io.github.lighttable.ui.map

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.CameraMoveStartedReason
import com.google.maps.android.compose.ComposeMapColorScheme
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.GoogleMapComposable
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import io.github.lighttable.R
import io.github.lighttable.data.media.MediaPermission
import io.github.lighttable.data.media.MediaStoreSource
import io.github.lighttable.geo.PlaceBounds
import io.github.lighttable.ui.appContainer
import io.github.lighttable.ui.components.thumbModel
import io.github.lighttable.ui.format.formatCount
import io.github.lighttable.ui.navigation.SourceKind
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme
import java.text.NumberFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * ライブラリの地図のタブ（SPEC 8.7）。位置のある写真を、近いものどうし 1 つのしるしにまとめて置く。
 * しるしを押すと、1 枚ならビューア、2 枚以上ならその範囲の写真一覧を開く。
 * 写真がなければ地図だけを出す（文は出さない）。API キーのないビルドでは、地図の絵が出ず、しるしだけが出る
 */
@Composable
fun MapTab(
    /** 地図のタブに止まっているか（スワイプの途中で横切っただけのときは false） */
    active: Boolean,
    /** 写真一覧を開く（kind は Place、id は範囲） */
    onOpen: (SourceKind, String) -> Unit,
    /** 1 枚の写真をビューアで開く */
    onOpenPhoto: (SourceKind, String, photoId: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = appContainer()
    val vm = viewModel { MapViewModel(container) }
    val photos = vm.photos.collectAsStateWithLifecycle().value
    // ほかのアプリの写真（スマホのカメラなど）の位置は、写真の位置を読む許可がないと伏せられて、地図に出ない。
    // 前の版で写真を許可した端末にはまだないので、地図のタブを開いたときに一度だけ求める（編集の保存と同じ印。SPEC 8.7）。
    // 許可されたら索引を頼み、位置のない写真を読み直させる（MediaIndexer.readExif）
    val locationContext = LocalContext.current
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) container.indexScheduler.request()
    }
    LaunchedEffect(active) {
        if (active && !MediaPermission.canReadLocation(locationContext) && !container.settings.current.mediaLocationAsked) {
            container.settings.update { it.copy(mediaLocationAsked = true) }
            locationLauncher.launch(MediaPermission.LOCATION)
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        // 写真を読み終えるまでは何も出さない（開いたときの範囲を、写真から決めるため）
        val list = photos ?: return@BoxWithConstraints
        val widthDp = maxWidth.value.toDouble()
        val heightDp = maxHeight.value.toDouble()
        val dimens = LtTheme.dimens
        val mapPhotos = remember(list) { list.map { MapPhoto(it.id, it.latitude!!, it.longitude!!, it.takenAt) } }
        val byId = remember(list) { list.associateBy { it.id } }
        // 写真がぜんぶ入る範囲
        val fit: () -> MapTarget? = {
            PlaceBounds.around(mapPhotos.map { it.lat to it.lon })
                ?.let { MapClusters.fit(it, widthDp, heightDp, dimens.mapFitPadding.value.toDouble()) }
        }
        // 開いたとき：指で動かしたことがあれば、見ていた範囲。なければ写真がぜんぶ入る範囲、写真がなければ世界
        val camera = rememberCameraPositionState {
            val start = MapMemory.camera.takeIf { MapMemory.touched } ?: fit() ?: MapMemory.camera ?: MapClusters.WORLD
            position = start.toCameraPosition()
        }
        // 写真が増えた・減ったとき（位置の読み直しの途中など）は、まだ指で動かしていなければ、ぜんぶが入る範囲へ合わせ直す。
        // 前は最初の 1 回だけ合わせていたので、読み直しの途中で開くと、そのとき分かっていた写真の範囲のままになっていた
        LaunchedEffect(mapPhotos) {
            if (MapMemory.touched) return@LaunchedEffect
            fit()?.let { camera.position = it.toCameraPosition() }
        }
        // 地図が止まった位置（settled）と、置くしるしを選んだ位置（view）。
        // 止まるたびに両方を覚え、拡大の段階が変わっていたら、しるしをまとめ直す。
        // 動いているあいだは、view から画面の 1/4 動くか、拡大の段階が 0.5 変わるたびに view を進め、まとめは前のまま置くしるしだけを選び直す
        // （画面の外から入るしるしが、入る前から置かれていて地図といっしょに滑り込む。前は止まってから急に現れていた）。
        // 止まったかだけでなく位置そのものも見る（プログラムで動かしたとき、止まったことが届かず、前の拡大率のまとめが残っていた）
        var settled by remember { mutableStateOf(camera.position.toTarget()) }
        var view by remember { mutableStateOf(settled) }
        LaunchedEffect(camera, widthDp, heightDp) {
            snapshotFlow { camera.position to camera.isMoving }.collect { (position, moving) ->
                val t = position.toTarget()
                if (moving) {
                    if (MapClusters.movedFar(view, t, widthDp, heightDp)) view = t
                    return@collect
                }
                settled = t
                view = t
                if (camera.cameraMoveStartedReason == CameraMoveStartedReason.GESTURE) MapMemory.touched = true
                MapMemory.camera = t
            }
        }
        // 写真を場所（30 m 以内）に束ねる。拡大の段階によらないので、写真が変わったときだけ
        val placed by produceState<Placed?>(null, mapPhotos) {
            value = withContext(Dispatchers.Default) { Placed(mapPhotos, MapClusters.places(mapPhotos)) }
        }
        val spacingDp = dimens.mapMarkerSpacing.value.toDouble()
        val clustered by produceState<Clustered?>(null, placed, settled.zoom) {
            val p = placed ?: return@produceState
            val zoom = settled.zoom
            value = withContext(Dispatchers.Default) { Clustered(p.photos, zoom, MapClusters.cluster(p.places, zoom, spacingDp)) }
        }
        // 置くしるしの組。拡大の段階が変わってまとめ直しが終わるまでは null（前の段階のまとめで、止まった位置の組を挟まない）。
        // ピンチの途中は settled が変わらないので、前の段階のまとめのまま、view で選び直す
        // 画面の中かは、しるしの絵（縁を含む）が少しでも入るかで見る
        val padDp = (dimens.mapMarker + dimens.mapMarkerBorder * 2).value / 2.0
        val target = remember(clustered, mapPhotos, settled.zoom, view, widthDp, heightDp) {
            clustered?.takeIf { it.photos === mapPhotos && it.zoom == settled.zoom }?.let { c ->
                val shown = MapClusters.visible(c.clusters, view, widthDp, heightDp)
                MarkerTarget(c.clusters, shown, MapClusters.visible(shown, view, widthDp, heightDp, margin = 0.0, padDp = padDp))
            }
        }
        val currentById by rememberUpdatedState(byId)
        val targetState = rememberUpdatedState(target)

        // 今出しているしるしと、その動き。まとめ直しのたびに、今見えている姿から新しい組へ移る動きを 1 回走らせる
        var run by remember { mutableStateOf(MarkerRun(emptyList(), clusters = null, start = 1f)) }
        // 出どころのないしるしの薄く出る濃さ（0→1）。絵ができてから PhotoMarker が進める
        val fades = remember { mutableStateMapOf<Long, Animatable<Float, AnimationVector1D>>() }
        // しるしごとに最後に出した絵。枚数が変わって新しい絵がまだないあいだは、これを出し続ける
        val lastIcon = remember { HashMap<Long, Bitmap>() }
        fun iconOf(c: PhotoCluster): Bitmap? = currentById[c.cover.id]?.let { vm.icons[MapViewModel.iconKey(it, c.count)] }
        fun hasNoIcon(s: MarkerSprite) = iconOf(s.cluster) == null && s.key !in lastIcon
        fun forgetOthers(sprites: List<MarkerSprite>) {
            val keys = sprites.mapTo(HashSet()) { it.key }
            lastIcon.keys.retainAll(keys)
            fades.keys.retainAll(keys)
        }
        LaunchedEffect(vm) {
            val effects = this
            var anim: Job? = null
            snapshotFlow { targetState.value }.filterNotNull().distinctUntilChangedBy { it.shown }.collectLatest { t ->
                val current = run
                if (t.clusters === current.clusters) {
                    // まとめは同じ：置くしるしだけを選び直す（画面の外で足し・外す。分かれる・まとまる動きは起こさない）
                    val onIds = t.onScreen.mapTo(HashSet()) { it.cover.id }
                    val r = MarkerTransitions.reselect(current.sprites, t.shown, t.clusters, onIds)
                    if (r.sprites === current.sprites) return@collectLatest
                    // 画面の中に足したもの・絵がまだないものは、薄く出す
                    for (s in r.added) if (s.fadeIn || hasNoIcon(s)) fades[s.key] = Animatable(0f)
                    forgetOthers(r.sprites)
                    current.sprites = r.sprites
                    return@collectLatest
                }
                // 画面に入るしるしの絵がそろうまでは、前の組のまま（空のコマを出さない）。遅いものは待ちきらずに始める
                withTimeoutOrNull(ICON_WAIT_MS) { snapshotFlow { t.onScreen.all { iconOf(it) != null } }.first { it } }
                // 動きの途中なら、そこで止めて今見えている姿から始める（跳ばない）
                anim?.cancel()
                val sprites = MarkerTransitions.build(current.now(fades), t.shown, t.clusters)
                // 今の薄さは now() で sprite の出どころに入ったので、出し直すもの（出どころがない・絵がまだない）だけ 0 から
                fades.clear()
                for (s in sprites) if (s.fadeIn || hasNoIcon(s)) fades[s.key] = Animatable(0f)
                forgetOthers(sprites)
                val next = MarkerRun(sprites, t.clusters, start = 0f)
                run = next
                anim = effects.launch {
                    next.progress.animateTo(1f, tween(LtMotion.ENTER, easing = LtMotion.standardEasing))
                    next.sprites = next.sprites.filter { it.clickable }
                }
            }
        }

        // しるしの絵を、画面に入るものから読む（読み終えたものから地図に置く）
        val context = LocalContext.current
        val density = LocalDensity.current
        val colors = LtTheme.colors
        val badgeStyle = LtTheme.typography.metaSmall
        val look = remember(density, colors, badgeStyle) {
            with(density) {
                MarkerLook(
                    thumbPx = dimens.mapMarker.roundToPx(),
                    borderPx = dimens.mapMarkerBorder.roundToPx(),
                    border = colors.background.toArgb(),
                    empty = colors.surfaceVariant.toArgb(),
                    badgeFill = colors.scrimLabel.toArgb(),
                    badgeText = colors.onViewer.toArgb(),
                    textSizePx = badgeStyle.fontSize.toPx(),
                    typeface = runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull(),
                    badgeHeightPx = badgeStyle.fontSize.toPx() * BADGE_HEIGHT,
                    badgePadPx = badgeStyle.fontSize.toPx() * BADGE_PAD,
                    badgeInsetPx = (dimens.mapMarkerBorder + BADGE_INSET).toPx(),
                )
            }
        }
        val locale = LocalConfiguration.current.locales[0]
        val numbers = remember(locale) { NumberFormat.getIntegerInstance(locale) }
        LaunchedEffect(target, look) {
            val t = target ?: return@LaunchedEffect
            val keys = HashSet<String>()
            // 今出しているしるし（消えていくもの・前の枚数の絵を含む）の絵は捨てない
            for (s in run.sprites) currentById[s.key]?.let { keys += MapViewModel.iconKey(it, s.cluster.count) }
            val onIds = t.onScreen.mapTo(HashSet()) { it.cover.id }
            for (c in t.onScreen + t.shown.filter { it.cover.id !in onIds }) {
                val cover = byId[c.cover.id] ?: continue
                val k = MapViewModel.iconKey(cover, c.count)
                keys += k
                if (k in vm.icons) continue
                val model = thumbModel(MediaStoreSource.contentUri(cover.mediaKind, cover.mediaStoreId), cover.fileKind, cover.dateModified, cover.sizeBytes)
                val thumb = loadMarkerThumb(context, model, look.thumbPx)
                val label = if (c.count >= 2) numbers.format(c.count) else null
                vm.icons[k] = withContext(Dispatchers.Default) { drawMarker(thumb, label, look) }
            }
            vm.trimIcons(keys)
        }

        val properties = remember {
            // 地図の色は res/raw の JSON（MapStyleOptions）だけで付ける。map ID を付けると有料の SKU に変わるので付けない
            MapProperties(
                mapStyleOptions = MapStyleOptions.loadRawResourceStyle(context, R.raw.map_style),
                isBuildingEnabled = false,
                isIndoorEnabled = false,
            )
        }
        val ui = remember {
            // 操作は標準のまま（ドラッグ・ピンチ・ダブルタップ）。回転・傾き・ボタン類は出さない（現在地は位置の権限が要るので持たない）
            MapUiSettings(
                compassEnabled = false,
                indoorLevelPickerEnabled = false,
                mapToolbarEnabled = false,
                myLocationButtonEnabled = false,
                rotationGesturesEnabled = false,
                tiltGesturesEnabled = false,
                zoomControlsEnabled = false,
            )
        }
        // map ID は渡さない（渡すと有料の Dynamic Maps の SKU になる）。地名は端末の Geocoder だけで引く（geo/PlaceNamer）
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = camera,
            properties = properties,
            uiSettings = ui,
            // Google のロゴを、ナビゲーションバーの上に出す
            contentPadding = WindowInsets.navigationBars.asPaddingValues(),
            // 今はライトだけ（ダークテーマは v1.1）
            mapColorScheme = ComposeMapColorScheme.LIGHT,
        ) {
            // 重ね順は sprite の zIndex（新しい写真のしるしほど上、消えていくしるしはいちばん下）
            val r = run
            r.sprites.forEach { s ->
                key(s.key) {
                    PhotoMarker(s, r, fades[s.key], iconOf(s.cluster), lastIcon) {
                        val c = s.cluster
                        val id = MapClusters.rangeOf(c, r.clusters.orEmpty()).encode()
                        if (c.count == 1) onOpenPhoto(SourceKind.Place, id, c.cover.id) else onOpen(SourceKind.Place, id)
                    }
                }
            }
        }
    }
}

/** 写真を場所に束ねたもの。どの写真の一覧から作ったかを持つ */
private class Placed(val photos: List<MapPhoto>, val places: List<PhotoPlace>)

/** 拡大の段階ごとのまとめ。どの写真の一覧・拡大の段階から作ったかを持つ */
private class Clustered(val photos: List<MapPhoto>, val zoom: Float, val clusters: List<PhotoCluster>)

/** 置くしるしの組。clusters はまとまり全部、shown は画面とそのまわり、onScreen は画面の中（絵がそろうのを待つもの・薄く出すもの） */
private class MarkerTarget(val clusters: List<PhotoCluster>, val shown: List<PhotoCluster>, val onScreen: List<PhotoCluster>)

/**
 * 1 回のまとめ直しの動き。進み具合 progress（0→1）を、しるしみんなで共有する。
 * clusters はこの動きの行き先のまとまり全部（同じまとめのまま選び直すときは、同じ run の sprites を差し替える）
 */
private class MarkerRun(sprites: List<MarkerSprite>, val clusters: List<PhotoCluster>?, start: Float) {
    /** 出すしるし。動きが終わったら、消えていくしるしを外す。選び直しで足し・外す */
    var sprites by mutableStateOf(sprites)
    val progress = Animatable(start)

    /** 今見えている姿（次の動きの出どころ）。fades は薄く出ている途中のしるしの濃さ */
    fun now(fades: Map<Long, Animatable<Float, AnimationVector1D>>): List<MarkerNow> =
        sprites.map { it.now(progress.value, fades[it.key]?.value ?: 1f) }
}

/**
 * 1 つのしるし。絵の真ん中を写真の位置に置き、まとめ直しの動きのあいだは run の進み具合で位置と不透明度を補う。
 * 絵（bitmap）がまだなければ、同じしるしで前に出した絵を出し、それもなければ出さない。
 * fade があれば（出どころのないしるし・絵があとからできたしるし）、絵を出せるようになってから FADE_IN_MS かけて薄く出す
 */
@Composable
@GoogleMapComposable
private fun PhotoMarker(
    sprite: MarkerSprite,
    run: MarkerRun,
    fade: Animatable<Float, AnimationVector1D>?,
    bitmap: Bitmap?,
    lastIcon: HashMap<Long, Bitmap>,
    onClick: () -> Unit,
) {
    val shownBitmap = bitmap ?: lastIcon[sprite.key] ?: return
    SideEffect { lastIcon[sprite.key] = shownBitmap }
    if (fade != null) {
        LaunchedEffect(fade) { fade.animateTo(1f, tween(MarkerTransitions.FADE_IN_MS, easing = LtMotion.enterEasing)) }
    }
    // 動かないしるしは進み具合を読まない（動きのあいだも毎コマ組み直さない）
    val t = if (sprite.moves) run.progress.value else 1f
    val alpha = sprite.alphaAt(t) * (fade?.value ?: 1f)
    // BitmapDescriptor は地図の準備ができてから作る（地図の中身の中なら、できている）
    val icon = remember(shownBitmap) { BitmapDescriptorFactory.fromBitmap(shownBitmap) }
    val state = rememberUpdatedMarkerState(LatLng(MapClusters.latOf(sprite.yAt(t), 0f), MapClusters.lonOf(sprite.xAt(t), 0f)))
    val count = sprite.cluster.count
    Marker(
        state = state,
        contentDescription = pluralStringResource(R.plurals.photo_count, count, formatCount(count)),
        alpha = alpha,
        anchor = Offset(0.5f, 0.5f),
        icon = icon,
        zIndex = sprite.zIndex,
        // 消えていくしるしは押しても何もしない（地図の既定の動きも止める）
        onClick = {
            if (sprite.clickable) onClick()
            true
        },
    )
}

private fun MapTarget.toCameraPosition(): CameraPosition = CameraPosition.fromLatLngZoom(LatLng(lat, lon), zoom)

private fun CameraPosition.toTarget(): MapTarget = MapTarget(target.latitude, target.longitude, zoom)

/** 枚数のピルの高さと左右の余白（文字の大きさに対して）、写真の角からの距離 */
private const val BADGE_HEIGHT = 1.45f
private const val BADGE_PAD = 0.45f
private val BADGE_INSET = 3.dp

/** まとめ直しで、画面に入るしるしの絵がそろうのを待つ上限（ミリ秒）。過ぎたら、そろったものだけで動きを始める */
private const val ICON_WAIT_MS = 600L
