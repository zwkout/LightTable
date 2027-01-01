package io.github.lighttable.ui.library

import android.app.Application
import android.net.Uri
import io.github.lighttable.data.repo.RawJpgMode
import io.github.lighttable.importer.ImportCatalog
import io.github.lighttable.importer.ImportJudge.FileStatus
import io.github.lighttable.importer.ImportJudge.Shot
import io.github.lighttable.importer.ImportJudge.ShotStatus
import io.github.lighttable.importer.SourceState
import io.github.lighttable.importer.sd.ImportSource
import io.github.lighttable.importer.sd.SdFile
import io.github.lighttable.importer.sd.SdMeta
import io.github.lighttable.ui.components.thumbSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** ライブラリの SD の通知カード：新規の数え方と、数え直すきっかけ（棚卸し J-3・J-14） */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class SdSummaryTest {

    private fun file(name: String, size: Long) = SdFile(Uri.parse("content://sd/$name"), name, "100TEST/$name", null, size, 1)

    private fun shot(vararg files: Pair<SdFile, FileStatus>): Shot<SdFile> {
        val status = if (files.all { it.second == FileStatus.Imported }) ShotStatus.Imported else ShotStatus.New
        return Shot(files.map { it.first }, files.first().first, status, files.toMap())
    }

    private fun catalog(vararg shots: Shot<SdFile>, cameras: List<String> = listOf("M")) = ImportCatalog(
        source = ImportSource("1411-C46D", "SD", Uri.parse("content://sd/tree")), shots = shots.toList(),
        takenAt = emptyMap(), durations = emptyMap(), cameraKey = cameras.firstOrNull(), existingNames = emptyMap(), metaDone = true,
        cameras = cameras,
    )

    /** JPG は取り込み済みで、DNG だけが SD に残っている写真と、まだ何も取り込んでいない JPG だけの写真 */
    private val cat = catalog(
        shot(file("L1.JPG", 10) to FileStatus.Imported, file("L1.DNG", 300) to FileStatus.New),
        shot(file("L2.JPG", 20) to FileStatus.New),
    )

    @Test
    fun 取り込み方で入れるファイルが残っている写真を新規と数える() {
        assertEquals(SdSummary("SD", "M", newShots = 2), sdSummaryOf("SD", cat, RawJpgMode.Both).copy(newest = emptyList()))
    }

    @Test
    fun JPG_のみなら_JPG_を取り込んだ写真は新規に数えない() {
        assertEquals(SdSummary("SD", "M", newShots = 1), sdSummaryOf("SD", cat, RawJpgMode.JpgOnly).copy(newest = emptyList()))
    }

    @Test
    fun カードに重ねる写真は_新規のうち新しい順に_3_枚まで() {
        val files = (1..5).map { file("L$it.JPG", it.toLong()) }
        val shots = files.map { shot(it to if (it.name == "L2.JPG") FileStatus.Imported else FileStatus.New) }
        val sd = sdSummaryOf("SD", catalog(*shots.toTypedArray()), RawJpgMode.Both)
        assertEquals(listOf(files[0], files[2], files[3]).map { it.thumbSource() }, sd.newest)
    }

    @Test
    fun ほかの機種もあれば_ほかを付ける() {
        assertEquals(1, sdSummaryOf("SD", catalog(cameras = listOf("M", "Z")), RawJpgMode.Both).moreCameras)
    }

    @Test
    fun 撮影情報を読んでいるあいだは_カードを作り直さない() = runTest {
        val source = ImportSource("1411-C46D", "SD", Uri.parse("content://sd/tree"))
        val files = (1..3).map { file("L$it.JPG", it.toLong()) }
        fun ready(n: Int) = SourceState.Ready(source, files, files.take(n).associate { it.uri to SdMeta(1, "M") }, 3)
        val state = MutableStateFlow<SourceState>(SourceState.Scanning(source, 0))
        val seen = ArrayList<SourceState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { sdCardStates(state).toList(seen) }
        (0..3).forEach { state.value = ready(it) }
        assertEquals(listOf(SourceState.Scanning(source, 0), ready(0), ready(3)), seen)
    }

    @Test
    fun SD_の状態が同じでも_取り込み方などが変わったら数え直す() = runTest {
        val state = MutableStateFlow("SD")
        val inputs = MutableStateFlow(RawJpgMode.Both)
        val seen = ArrayList<SdSummary?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            sdSummaries(state, inputs) { s, mode -> sdSummaryOf(s, cat, mode) }.toList(seen)
        }
        inputs.value = RawJpgMode.JpgOnly
        assertEquals(listOf(2, 1), seen.map { it?.newShots })
    }
}
