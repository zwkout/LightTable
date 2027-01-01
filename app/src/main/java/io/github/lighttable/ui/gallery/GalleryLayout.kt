package io.github.lighttable.ui.gallery

/**
 * ギャラリーの配置（SPEC 4.4、DESIGN 4.4）。Android に依存しない。
 * 次の 5 つの型を順に繰り返し、写真の縦横比に合う型を選ぶ。合わなければ、順番で次の型を試す。
 *  1. 横長を、左右の余白を残して全幅で
 *  2. 縦長を、左に寄せて大きく
 *  3. 縦長 2 枚を横に並べる
 *  4. 横長を、画面の端まで全面で
 *  5. 小さめに、右に寄せる（どの比率でも入る。切り取らない）
 * 撮影日ごとに 1 から始める。
 */
object GalleryLayout {

    sealed interface Block {
        /** 並ぶ写真の番号（入力の位置） */
        val items: List<Int>

        data class FullWidth(val index: Int) : Block { override val items get() = listOf(index) }
        data class PortraitLeft(val index: Int) : Block { override val items get() = listOf(index) }
        data class Pair(val first: Int, val second: Int) : Block { override val items get() = listOf(first, second) }
        data class FullBleed(val index: Int) : Block { override val items get() = listOf(index) }
        data class SmallRight(val index: Int) : Block { override val items get() = listOf(index) }
    }

    /** 縦長とみなす比率（幅 / 高さ）の上限 */
    private const val PORTRAIT_BELOW = 0.95f

    /** 全面に出す横長の比率の下限（正方形に近いものは全面にしない） */
    private const val WIDE_FROM = 1.2f

    fun layout(aspects: List<Float>): List<Block> {
        val out = ArrayList<Block>()
        var slot = 0
        var i = 0
        while (i < aspects.size) {
            val a = aspects[i]
            val next = aspects.getOrNull(i + 1)
            var placed: Block? = null
            for (tries in 0 until SLOTS) {
                val s = (slot + tries) % SLOTS
                placed = when (s) {
                    0 -> if (a >= PORTRAIT_BELOW) Block.FullWidth(i) else null
                    1 -> if (a < PORTRAIT_BELOW) Block.PortraitLeft(i) else null
                    2 -> if (a < PORTRAIT_BELOW && next != null && next < PORTRAIT_BELOW) Block.Pair(i, i + 1) else null
                    3 -> if (a >= WIDE_FROM) Block.FullBleed(i) else null
                    else -> Block.SmallRight(i)
                }
                if (placed != null) {
                    slot = (s + 1) % SLOTS
                    break
                }
            }
            out += placed!!
            i += placed.items.size
        }
        return out
    }

    private const val SLOTS = 5
}
