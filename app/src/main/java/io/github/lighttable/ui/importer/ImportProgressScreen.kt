package io.github.lighttable.ui.importer

import io.github.lighttable.ui.theme.readingWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lighttable.R
import io.github.lighttable.data.db.ImportItemStatus
import io.github.lighttable.data.db.ImportJobStatus
import io.github.lighttable.importer.ImportTally
import io.github.lighttable.importer.SourceState
import io.github.lighttable.ui.appContainer
import io.github.lighttable.ui.components.LtPrimaryButton
import io.github.lighttable.ui.components.LtSubHeader
import io.github.lighttable.ui.components.LtTextAction
import io.github.lighttable.ui.components.ThumbSource
import io.github.lighttable.ui.format.formatCount
import io.github.lighttable.ui.theme.LtTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 取り込みの進捗と完了（デザインはないのでトークンと部品で作る）。
 * 進行中：取り込む写真のベタ焼き（コピーが済んだ写真から色が入る。ImportContactSheet）と「12 / 36」、中止。ヘッダーに戻るの矢印は置かない（中止と意味が重なるため）。終わったら：ベタ焼きはそのままで、取り込んだ枚数、位置を付けた枚数、SD に残ったもの、失敗分の再試行、アルバムを開く。
 * 中止：取り込みそのものを取り消す（コピーした分を消す。ImportProcess）。取り消し終えたら onCancelled で、押す前のインポートの画面に戻る（SPEC 4.2、2026-11-18）。
 * 「閉じる」は onClose、端末の戻る操作は標準の戻る（どちらも取り込みは続けたまま、ライブラリへ戻る）。
 */
@Composable
fun ImportProgressScreen(jobId: Long, onClose: () -> Unit, onOpenAlbum: (Long) -> Unit, onCancelled: () -> Unit) {
    val c = appContainer()
    // 写真の並びがそろってから出す（文字だけが先に出て、あとから下へ動かないように）
    val progress by remember(jobId) { c.db.imports().observeProgress(jobId) }.collectAsStateWithLifecycle(null)
    val scope = rememberCoroutineScope()
    // 「中止」を押したか。押したら、取り消し終えるまで「中止」を押せなくする（効いたことが分かるように。F-11）
    var cancelling by remember(jobId) { mutableStateOf(c.importRunner.cancelledByUser(jobId)) }
    // 戻る操作は受けない。すぐ下はライブラリ（インポートの画面の中に出すときも、ライブラリから入り直したときも）なので、
    // 標準の予測型の戻るで、ライブラリが指に付いて見えながら閉じる（取り込みは続けたまま。2026-12-03 に利用者が決めた。SPEC 4.2）
    // 中止を頼んだ仕事が、取り消し終えて「中止」になったら、インポートの画面へ戻る
    val status = progress?.job?.status
    LaunchedEffect(status) {
        if (status == ImportJobStatus.Cancelled && c.importRunner.cancelledByUser(jobId)) onCancelled()
    }
    val (j, items) = progress ?: return

    val total = items.count { it.status != ImportItemStatus.Skipped }
    val done = items.count { it.status == ImportItemStatus.Done }
    val running = j.status == ImportJobStatus.Queued || j.status == ImportJobStatus.Running
    // RAW+JPG は 1 枚と数える
    val tally = remember(items) { ImportTally.of(items) }
    val failed = tally.failedFiles
    // 位置を付けた写真（位置ログを選んだときだけ出す。SPEC 8）
    val geoRequested = items.any { it.latitude != null }
    val frames = remember(items) { importFrames(items) }
    // 機種ごとに分けて入れたときは 2 つ以上になる
    val albums = remember(j, items) { items.map { it.destAlbumId ?: j.destAlbumId }.distinct() }
    val context = LocalContext.current
    val seen by produceState(emptyMap<Long, ThumbSource>(), jobId) {
        val files = (c.importSession.state.value as? SourceState.Ready)?.files.orEmpty()
        value = withContext(Dispatchers.IO) { seenThumbs(context, frames, files) }
    }

    // 地は不透明（インポートの中身と入れ替わる動きのあいだに、下の文字が透けないように）
    Column(Modifier.fillMaxSize().background(LtTheme.colors.background).statusBarsPadding().navigationBarsPadding()) {
        // 戻るの矢印は出さない。進行中は「中止」、終わったら「閉じる」で閉じる（端末の戻る操作では、取り込みを続けたまま閉じる）
        LtSubHeader(stringResource(R.string.import_title), onBack = null)
        // 大画面では、進捗とボタンを幅 640 までにして中央に置く（ヘッダーは全幅。SPEC 4.10）
        BoxWithConstraints(Modifier.weight(1f).readingWidth().padding(horizontal = LtTheme.dimens.listGutter)) {
            // 数と完了の文の高さは決めておく（終わったときに、ベタ焼きの大きさと位置が変わらないように）
            val textMin = with(LocalDensity.current) { TEXT_MIN.toDp() }
            val sheetMax = maxHeight - SHEET_TO_TEXT - textMin
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                if (frames.isNotEmpty() && sheetMax >= SHEET_MIN_CELL) {
                    ImportContactSheet(frames, sourceOf = { seen[it.key] ?: copiedThumb(it, j.createdAt) }, follow = running, maxHeight = sheetMax)
                    Spacer(Modifier.height(SHEET_TO_TEXT))
                }
                Column(Modifier.heightIn(min = textMin)) {
                    if (running) {
                        Text(
                            stringResource(R.string.import_progress, done, total),
                            // 進み具合は読み上げにも伝える
                            Modifier.progressSemantics(if (total == 0) 0f else done.toFloat() / total),
                            style = LtTheme.typography.progressCount,
                            color = LtTheme.colors.ink,
                        )
                    } else {
                        DoneLines(tally, geoRequested, j.leftCount, j.leftLabel)
                    }
                }
            }
        }
        // 進行中（中止だけ）と終わったあと（ボタン 2 つ）で高さを変えない。変えると、上のベタ焼きが動く
        val buttonsMin = LtTheme.dimens.buttonLarge + BUTTON_GAP + LtTheme.dimens.touchTarget
        Column(
            // 幅は、主ボタンのない進行中も画面いっぱいにとる（とらないと「中止」の幅になり、左に寄る）
            Modifier.readingWidth().fillMaxWidth().padding(start = LtTheme.dimens.cardGutter, end = LtTheme.dimens.cardGutter, bottom = BUTTONS_BOTTOM).heightIn(min = buttonsMin),
            verticalArrangement = Arrangement.spacedBy(BUTTON_GAP, Alignment.Bottom),
            // 「中止」「閉じる」は、幅いっぱいの主ボタンの下で中央にそろえる（2026-12-29 に利用者が決めた）
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when {
                // 中止を頼んだあとは、取り消し終えるまで無効にする（コピー中の 1 枚と後始末を待つあいだ。大きな RAW なら数秒）
                running -> LtTextAction(
                    stringResource(R.string.import_cancel),
                    {
                        if (!cancelling && !c.importRunner.cancelledByUser(jobId)) {
                            cancelling = true
                            scope.launch { c.importRunner.cancel(jobId) }
                        }
                    },
                    enabled = !cancelling,
                )
                failed > 0 -> LtPrimaryButton(
                    stringResource(R.string.import_retry),
                    { scope.launch { c.importRunner.retry(jobId) } },
                    Modifier.fillMaxWidth(),
                )
                // 2 つ以上のアルバムに分けて入れたら、開くアルバムが 1 つに決まらないので、閉じる（ライブラリに戻る）だけにする
                albums.size > 1 -> LtPrimaryButton(stringResource(R.string.import_close), onClose, Modifier.fillMaxWidth())
                else -> LtPrimaryButton(stringResource(R.string.import_open_album), { onOpenAlbum(albums.firstOrNull() ?: j.destAlbumId) }, Modifier.fillMaxWidth())
            }
            if (!running && (failed > 0 || albums.size <= 1)) LtTextAction(stringResource(R.string.import_close), onClose)
        }
    }
}

/** 終わったあとの文：取り込んだ枚数（失敗があれば、失敗したことを先に伝えて「n 枚のうち m 枚」。2026-12-29 に利用者が決めた）、位置を付けた枚数（位置ログを選んだときだけ）、SD に残ったもの（あれば） */
@Composable
private fun DoneLines(tally: ImportTally, geoRequested: Boolean, leftCount: Int, leftLabel: String) {
    if (tally.failedFiles > 0) {
        Text(stringResource(R.string.import_failed), style = LtTheme.typography.screenTitle, color = LtTheme.colors.ink)
        Text(
            stringResource(R.string.import_failed_done, formatCount(tally.complete), formatCount(tally.total)),
            Modifier.padding(top = DONE_LINE_GAP),
            style = LtTheme.typography.body,
            color = LtTheme.colors.inkMuted,
        )
    } else {
        Text(pluralStringResource(R.plurals.import_done, tally.imported, formatCount(tally.imported)), style = LtTheme.typography.screenTitle, color = LtTheme.colors.ink)
    }
    if (geoRequested) {
        Row(Modifier.padding(top = DONE_TO_GEO), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ICON_TO_TEXT)) {
            Icon(painterResource(R.drawable.ic_pin), null, Modifier.size(LtTheme.dimens.iconSmall), tint = LtTheme.colors.inkMuted)
            Text(pluralStringResource(R.plurals.geo_done, tally.located, formatCount(tally.located)), style = LtTheme.typography.body, color = LtTheme.colors.inkMuted)
        }
    }
    if (leftCount > 0) {
        Text(
            stringResource(R.string.import_left_on_card, leftLabel, formatCount(leftCount)),
            Modifier.padding(top = DONE_LINE_GAP),
            style = LtTheme.typography.body,
            color = LtTheme.colors.inkMuted,
        )
    }
}

// 進捗の画面の並べ方の空き（役割の合うトークンがないので、画面の中の値。F-15）
/** ベタ焼きと、下の数・完了の文の間 */
private val SHEET_TO_TEXT = 24.dp
/** 数・完了の文に取っておく高さ（「n 枚を取り込みました」、位置、「SD に残っています」の 3 行ぶん。失敗したときは 4 行になりうるので、そのときだけ超える。文字の倍率に合わせる） */
private val TEXT_MIN = 96.sp
/** 「n 枚を取り込みました」と位置の行の間 */
private val DONE_TO_GEO = 10.dp
/** ピンのアイコンと文字の間 */
private val ICON_TO_TEXT = 8.dp
/** 完了の行と「SD に残っています」の間 */
private val DONE_LINE_GAP = 8.dp
/** 下のボタンと画面の下端の間、ボタンどうしの間 */
private val BUTTONS_BOTTOM = 20.dp
private val BUTTON_GAP = 8.dp
