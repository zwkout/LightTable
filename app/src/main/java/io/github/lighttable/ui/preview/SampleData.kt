package io.github.lighttable.ui.preview

import androidx.compose.ui.graphics.Color
import io.github.lighttable.ui.components.ThumbSource

/**
 * プレビューと部品カタログ用の見本データ。
 * design/source の .dc.html の renderVals() と同じ値にして、PNG と見比べやすくしている。
 */
object SampleData {

    /** renderVals() の写真の色 P */
    val palette = listOf(
        0xFFC9B8A3, 0xFF8A9A8C, 0xFF5F6B73, 0xFFD8CFC0, 0xFFA3876A, 0xFF3E4A52, 0xFFB7C2C5, 0xFF7D6650,
        0xFFE2D6C4, 0xFF94A3A8, 0xFF6E7B5E, 0xFFC4A88A, 0xFF2F3438, 0xFFD9C3A5, 0xFF8B9BA9, 0xFFB9A493,
    ).map { Color(it) }

    data class Folder(val name: String, val count: Int, val path: String, val thumbs: List<ThumbSource>)

    /** Main.dc.html：アルバムのタブ */
    val folders: List<Folder> = listOf(
        Triple("Street", 1284, "DCIM/Street"),
        Triple("Camera", 2318, "DCIM/Camera"),
        Triple("Film Scans", 72, "Pictures/Film Scans"),
        Triple("Archive 2019–2024", 3210, "Pictures/Archive"),
    ).mapIndexed { i, (name, count, path) ->
        Folder(name, count, path, (0 until 5).map { j -> ThumbSource.Swatch(palette[(i * 5 + j * 3 + i * j) % palette.size]) })
    }

    /** Album.dc.html：比率そのまま表示の形（L 横長、P 縦長、S 正方形） */
    private val shapes = "LLPLSPLLPLLLPSL"

    fun albumAspect(section: Int, index: Int): Float = when (shapes[(section * 4 + index) % shapes.length]) {
        'L' -> 3f / 2f
        'P' -> 2f / 3f
        else -> 1f
    }

    fun albumColor(section: Int, index: Int): Color = palette[(section * 5 + index * 7 + index % 4) % palette.size]

    /** Import.dc.html：インポートの色 */
    fun importColor(section: Int, index: Int): Color = palette[(section * 7 + index * 5 + index % 3) % palette.size]

    val tags = listOf("すべて", "京都", "ベスト", "家族", "散歩")
}
