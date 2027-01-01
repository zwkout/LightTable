package io.github.lighttable.ui.importer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.offset
import androidx.compose.ui.util.lerp
import io.github.lighttable.R
import io.github.lighttable.data.db.AlbumSummary
import io.github.lighttable.data.media.ImageFolders
import io.github.lighttable.ui.components.AddRow
import io.github.lighttable.ui.components.LtBottomSheet
import io.github.lighttable.ui.components.LtSheetHandleHeight
import io.github.lighttable.ui.components.LtSubHeader
import io.github.lighttable.ui.components.SettingsRow
import io.github.lighttable.ui.components.SettingsSegment
import io.github.lighttable.ui.components.SheetPeek
import io.github.lighttable.ui.components.SheetRow
import io.github.lighttable.ui.components.SheetTitle
import io.github.lighttable.ui.components.peekHead
import io.github.lighttable.ui.components.peekRow
import io.github.lighttable.ui.components.rememberSheetPeek
import io.github.lighttable.ui.components.rememberSheetPick
import io.github.lighttable.ui.components.LtTextFieldDialog
import io.github.lighttable.ui.format.formatCount
import io.github.lighttable.ui.theme.LtMotion
import io.github.lighttable.ui.theme.LtTheme

/**
 * 取り込み先に出すアルバム。DCIM・Pictures の外に登録したアルバムには取り込めないので出さない
 * （F-3。2026-12-03 に利用者が決めた。判定は編集の書き出し先と同じ ImageFolders）
 */
internal fun importDestinations(albums: List<AlbumSummary>): List<AlbumSummary> = albums.filter { ImageFolders.accepts(it.relativePath) }

/**
 * 取り込み先を選ぶシート。取り込める場所の登録済みのフォルダと、「新しいフォルダ」（DCIM の中に作る）。
 * 行を選んだとき・新しいフォルダを作ったときは、シートが閉じる動き（背景の暗さも一緒に薄くなる）を
 * してから onDismiss を呼ぶ（Material 3 の標準。F-21・K-14）。新しいフォルダをキャンセルしたら、このシートに戻る（K-17）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DestinationSheet(
    albums: List<AlbumSummary>,
    selected: Long?,
    onPick: (Long) -> Unit,
    onCreate: suspend (String) -> Boolean,
    onDismiss: () -> Unit,
) {
    val sheet = rememberSheetPick()
    LtBottomSheet(onDismiss, sheet.sheetState, sheet.gestures) {
        val peek = rememberSheetPeek()
        Box(Modifier.peekHead(peek)) { SheetTitle(stringResource(R.string.destination_title)) }
        FolderRows(albums, selected, peek, onPick = { if (sheet.pick(onDismiss)) onPick(it) }, onCreate = onCreate, onCreated = { sheet.pick(onDismiss) })
    }
}

/** 全部の機種を並べているときの、1 つの機種の取り込み先。count は選んだ枚数（選んでいなければ 0） */
data class CameraFolder(val camera: String?, val count: Int, val album: AlbumSummary?)

/**
 * 全部の機種を並べているときの取り込み先のシート（2026-12-31 に利用者が決めた）。機種ごとに選ぶか、1 つのフォルダにまとめるかを選ぶ。
 * - カメラごとに選択：設定の「機種と取り込み先」と同じ行。押すと、同じシートの中でその機種のフォルダを選び、選んだら行の並びに戻る
 * - 1 つのフォルダ：[DestinationSheet] と同じ。選んだらシートを閉じる
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraDestinationSheet(
    albums: List<AlbumSummary>,
    folders: List<CameraFolder>,
    onPickFor: (camera: String?, albumId: Long) -> Unit,
    onCreateFor: suspend (camera: String?, name: String) -> Boolean,
    oneAlbum: Boolean,
    onOneAlbum: (Boolean) -> Unit,
    selected: Long?,
    onPick: (Long) -> Unit,
    onCreate: suspend (String) -> Boolean,
    onDismiss: () -> Unit,
) {
    // フォルダを選んでいる機種。null は機種の並び
    var editing by remember { mutableStateOf<CameraFolder?>(null) }
    val sheet = rememberSheetPick()
    LtBottomSheet(onDismiss, sheet.sheetState, sheet.gestures) {
        BackHandler(editing != null) { editing = null }
        val toFolder by animateFloatAsState(if (editing != null) 1f else 0f, SwapSpec, label = "destinationFolder")
        val toOne by animateFloatAsState(if (oneAlbum) 1f else 0f, SwapSpec, label = "destinationOne")
        // 閉じる動きのあいだも、直前の機種のまま描く
        var shown by remember { mutableStateOf<CameraFolder?>(null) }
        editing?.let { shown = it }
        val peek = rememberSheetPeek()
        val folderPeek = rememberSheetPeek()
        val half = LocalWindowInfo.current.containerSize.height / 2 - with(LocalDensity.current) { LtSheetHandleHeight.roundToPx() } + PAST_HALF
        // 出している中身が、半分の高さに収まっているか（引き上げても見せるものがない）
        var short by remember { mutableStateOf(false) }
        val state = sheet.sheetState
        val still = toFolder == (if (editing != null) 1f else 0f) && toOne == (if (oneAlbum) 1f else 0f)
        // 半分の高さに収まる中身では、「半分」と「いちばん上」がほぼ同じ位置になる。いちばん上で止まっていたら半分に戻しておく（見た目は動かない）。
        // 戻さないと、フォルダの多い中身に切り替えたとき、引き上げていないのに上まで伸びる
        LaunchedEffect(short, still, state.currentValue) {
            if (short && still && state.currentValue == SheetValue.Expanded && state.targetValue == SheetValue.Expanded && state.hasPartiallyExpandedState) state.partialExpand()
        }
        Layout(
            content = {
                Column(Modifier.peekHead(peek)) {
                    SheetTitle(stringResource(R.string.destination_title))
                    SettingsSegment(null, listOf(stringResource(R.string.destination_by_camera), stringResource(R.string.destination_one)), if (oneAlbum) 1 else 0, { onOneAlbum(it == 1) })
                }
                LazyColumn(Modifier.navigationBarsPadding()) {
                    items(folders, key = { "camera:" + it.camera.orEmpty() }) { f ->
                        SettingsRow(
                            f.camera ?: stringResource(R.string.camera_unknown),
                            Modifier.peekRow(peek, folders.size),
                            subtitle = f.album?.relativePath?.trimEnd('/') ?: stringResource(R.string.import_destination_choose),
                            value = if (f.count > 0) pluralStringResource(R.plurals.photo_count, f.count, formatCount(f.count)) else null,
                            attention = f.album == null,
                            onClick = { editing = f },
                        )
                    }
                }
                // FolderRows は「新しいフォルダ」の窓も持つので、1 つの箱に入れて数をそろえる
                Box {
                    FolderRows(
                        albums, selected, peek,
                        onPick = { if (sheet.pick(onDismiss)) onPick(it) },
                        onCreate = onCreate,
                        onCreated = { sheet.pick(onDismiss) },
                    )
                }
                shown?.let { target ->
                    Column {
                        LtSubHeader(target.camera ?: stringResource(R.string.camera_unknown), onBack = { editing = null }, modifier = Modifier.peekHead(folderPeek))
                        FolderRows(
                            // 選ぶと、消える動きのあいだに印が新しい行へ移る
                            albums, (folders.firstOrNull { it.camera == target.camera } ?: target).album?.id, folderPeek,
                            onPick = { onPickFor(target.camera, it); editing = null },
                            onCreate = { onCreateFor(target.camera, it) },
                            onCreated = { editing = null },
                        )
                    }
                }
            },
        ) { parts, constraints ->
            val loose = constraints.copy(minHeight = 0)
            val head = parts[0].measure(loose)
            val below = loose.offset(vertical = -head.height)
            val cameras = parts[1].measure(below)
            val one = parts[2].measure(below)
            val folder = parts.getOrNull(3)?.measure(loose)
            val heights = swapHeights(head.height + cameras.height, head.height + one.height, folder?.height ?: 0, half)
            short = heights.isShort(oneAlbum, editing != null)
            layout(constraints.maxWidth, heights.at(toOne, toFolder)) {
                fun Placeable.show(y: Int, alpha: Float) = if (alpha > 0f) placeWithLayer(0, y) { this.alpha = alpha } else Unit
                // 見えないものは置かない（押せず、読み上げもしない）
                val back = outgoing(toFolder)
                head.show(0, back)
                cameras.show(head.height, back * outgoing(toOne))
                one.show(head.height, back * incoming(toOne))
                folder?.show(0, incoming(toFolder))
            }
        }
    }
}

/** 半分より少しだけ（px）高くして、「半分」の位置をいつも持たせる */
private const val PAST_HALF = 2

/**
 * 取り込み先のシートの、3 つの中身（機種の並び・1 つのフォルダ・機種のフォルダ）の高さ。
 * 半分までの高さは、どれを出していても変えない（切り替えるたびにシートが跳ねないように。2026-12-31 に利用者の指摘で直した）。
 * 半分を超える分は、出している中身の分だけにする（少ない中身のシートを、多い中身の高さまで引き上げられないように。2027-01-01 に利用者の指摘で直した）
 */
internal data class SwapHeights(val cameras: Int, val one: Int, val folder: Int, val floor: Int) {
    /** 入れ替わりの途中は、高さもなめらかにつなぐ */
    fun at(toOne: Float, toFolder: Float): Int {
        val back = lerp(maxOf(cameras, floor), maxOf(one, floor), FastOutSlowInEasing.transform(toOne))
        return lerp(back, maxOf(folder, floor), FastOutSlowInEasing.transform(toFolder))
    }

    fun isShort(oneAlbum: Boolean, choosing: Boolean): Boolean = (if (choosing) folder else if (oneAlbum) one else cameras) <= floor
}

internal fun swapHeights(cameras: Int, one: Int, folder: Int, half: Int) = SwapHeights(cameras, one, folder, minOf(maxOf(cameras, one), half))

/** 中身の入れ替え：先に消し、消えてから出す（文字を重ねない。MASTER 3.7） */
private val SwapSpec = tween<Float>(LtMotion.ENTER, easing = LinearEasing)

/** 入れ替えの進み具合（0〜1）のうち、消し終えるところ */
private const val SWAP_OUT = 0.35f

internal fun outgoing(progress: Float): Float = (1f - progress / SWAP_OUT).coerceIn(0f, 1f)
internal fun incoming(progress: Float): Float = ((progress - SWAP_OUT) / (1f - SWAP_OUT)).coerceIn(0f, 1f)

/** 取り込めるフォルダの行と「新しいフォルダ」。作れたら、名前の欄を閉じてから onCreated を呼ぶ */
@Composable
private fun FolderRows(
    albums: List<AlbumSummary>,
    selected: Long?,
    peek: SheetPeek,
    onPick: (Long) -> Unit,
    onCreate: suspend (String) -> Boolean,
    onCreated: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var creating by remember { mutableStateOf(false) }
    var created by remember { mutableStateOf(false) }
    val invalid = stringResource(R.string.destination_invalid)
    val folders = importDestinations(albums)
    // 「新しいフォルダ」も 1 行。続きがあるときは、半分まで開いたシートの端で行が途中で切れるようにそろえる
    val row = Modifier.peekRow(peek, folders.size + 1, tight = true)
    LazyColumn(modifier.navigationBarsPadding()) {
        items(folders, key = { it.id }) { a ->
            SheetRow(a.title, a.relativePath.trimEnd('/'), checked = a.id == selected, onClick = { onPick(a.id) }, modifier = row, single = true)
        }
        item(key = "new") { AddRow(stringResource(R.string.destination_new), row) { creating = true } }
    }
    if (creating) {
        LtTextFieldDialog(
            title = stringResource(R.string.destination_new),
            confirmLabel = stringResource(R.string.action_create),
            initial = "",
            label = stringResource(R.string.destination_new_label),
            onConfirm = {
                created = onCreate(it)
                if (created) null else invalid
            },
            onDismiss = {
                creating = false
                if (created) onCreated()
            },
        )
    }
}
