package io.github.lighttable.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.lighttable.R
import io.github.lighttable.ui.components.CollapsingHeaderColumn
import io.github.lighttable.ui.components.LtSubHeader
import io.github.lighttable.ui.components.SettingsRow
import io.github.lighttable.ui.components.SettingsSectionTitle
import io.github.lighttable.ui.theme.LtTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.lazy.rememberLazyListState
import io.github.lighttable.ui.components.canScroll

/** 同梱しているもの。file は assets/licenses の中のライセンス文 */
data class LicenseItem(@StringRes val name: Int, @StringRes val license: Int, val file: String)

private const val OFL = "OFL"
private const val APACHE = "Apache-2.0.txt"

/** Google Play services（地図）に含まれるオープンソースのライセンス文。各 AAR の third_party_licenses から作った（J-12） */
private const val PLAY_SERVICES = "PlayServices-notices.txt"

private val fonts = listOf(
    LicenseItem(R.string.license_noto_sans_jp, R.string.license_ofl, "$OFL-NotoSansJP.txt"),
    LicenseItem(R.string.license_jetbrains_mono, R.string.license_ofl, "$OFL-JetBrainsMono.txt"),
    LicenseItem(R.string.license_shippori_mincho, R.string.license_ofl, "$OFL-ShipporiMincho.txt"),
)

/**
 * アプリに入るライブラリ（推移的に入るものも。./gradlew :app:dependencies --configuration releaseRuntimeClasspath で洗った。J-12）。
 * 依存を足したら、ここも見直す
 */
private val libraries = listOf(
    LicenseItem(R.string.license_androidx, R.string.license_apache, APACHE),
    LicenseItem(R.string.license_kotlin, R.string.license_apache, APACHE),
    LicenseItem(R.string.license_compose_multiplatform, R.string.license_apache, APACHE),
    LicenseItem(R.string.license_coil, R.string.license_apache, APACHE),
    LicenseItem(R.string.license_okio, R.string.license_apache, APACHE),
    LicenseItem(R.string.license_accompanist, R.string.license_apache, APACHE),
    LicenseItem(R.string.license_maps_compose, R.string.license_apache, APACHE),
    LicenseItem(R.string.license_maps_utils, R.string.license_apache, APACHE),
    LicenseItem(R.string.license_guava, R.string.license_apache, APACHE),
    LicenseItem(R.string.license_jspecify, R.string.license_apache, APACHE),
    LicenseItem(R.string.license_jetbrains_annotations, R.string.license_apache, APACHE),
    LicenseItem(R.string.license_play_services, R.string.license_open_source, PLAY_SERVICES),
)

/** ライセンスの一覧：書体とライブラリ。行を開くとライセンス文 */
@Composable
fun LicensesScreen(onBack: () -> Unit, onOpen: (name: String, file: String) -> Unit) {
    // 行が少なく一覧がスクロールできないときは、ヘッダーを畳まない（I-17）
    val list = rememberLazyListState()
    CollapsingHeaderColumn(Modifier.fillMaxSize().statusBarsPadding(), canScroll = { list.canScroll() }, header = { LtSubHeader(stringResource(R.string.settings_licenses), onBack = onBack) }) {
        // 大画面では中身を幅 640 までにして中央に置く（SPEC 4.10）
        LazyColumn(Modifier.weight(1f).navigationBarsPadding(), state = list, contentPadding = PaddingValues(horizontal = LtTheme.window.readingInset)) {
            item(key = "fonts") { SettingsSectionTitle(stringResource(R.string.license_fonts)) }
            items(fonts, key = { "font:" + it.file }) { LicenseRow(it, onOpen) }
            item(key = "libraries") { SettingsSectionTitle(stringResource(R.string.license_libraries)) }
            items(libraries, key = { "lib:" + it.name }) { LicenseRow(it, onOpen) }
        }
    }
}

@Composable
private fun LicenseRow(item: LicenseItem, onOpen: (String, String) -> Unit) {
    val name = stringResource(item.name)
    SettingsRow(name, subtitle = stringResource(item.license), onClick = { onOpen(name, item.file) })
}

/** ライセンス文。assets の文を段落ごとに並べる（画面の幅で折り返す） */
@Composable
fun LicenseTextScreen(title: String, file: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val paragraphs by produceState(emptyList<String>(), file) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.assets.open("licenses/$file").bufferedReader().use { reflowParagraphs(it.readText()) } }.getOrDefault(emptyList())
        }
    }
    // 文が短く一覧がスクロールできないときは、ヘッダーを畳まない（I-17）
    val list = rememberLazyListState()
    CollapsingHeaderColumn(Modifier.fillMaxSize().statusBarsPadding(), canScroll = { list.canScroll() }, header = { LtSubHeader(title, onBack = onBack) }) {
        LazyColumn(
            Modifier.weight(1f).navigationBarsPadding(),
            state = list,
            // 大画面では、文を幅 640 までにして中央に置く（SPEC 4.10）
            contentPadding = PaddingValues(
                start = LtTheme.dimens.listGutter + LtTheme.window.readingInset,
                end = LtTheme.dimens.listGutter + LtTheme.window.readingInset,
                top = TEXT_TOP,
                bottom = TEXT_BOTTOM,
            ),
        ) {
            items(paragraphs) { p ->
                Text(p, Modifier.padding(bottom = PARAGRAPH_GAP), style = LtTheme.typography.body, color = LtTheme.colors.ink)
            }
        }
    }
}

/**
 * 固定の幅で折り返したライセンス文を、段落ごとの 1 行にする。
 * 空行で段落を分け、段落の中の改行と行頭の字下げは空白 1 つにする。「----」だけの行は捨てる。
 * 大文字だけの行（「PREAMBLE」などの見出し）は、それだけで 1 段落にする。
 */
fun reflowParagraphs(text: String): List<String> =
    text.replace("\r\n", "\n")
        .split(Regex("\n\\s*\n"))
        .flatMap { block ->
            val out = mutableListOf<String>()
            val current = mutableListOf<String>()
            fun flush() {
                if (current.isNotEmpty()) out += current.joinToString(" ")
                current.clear()
            }
            block.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.all { ch -> ch == '-' } }.forEach { line ->
                if (line.any { it.isLetter() } && line.none { it.isLowerCase() }) {
                    flush()
                    out += line
                } else {
                    current += line
                }
            }
            flush()
            out
        }

/** ライセンス文の上下の余白と、段落の間（J-11） */
private val TEXT_TOP = 8.dp
private val TEXT_BOTTOM = 24.dp
private val PARAGRAPH_GAP = 12.dp
