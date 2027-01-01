package io.github.lighttable.ui.map

import io.github.lighttable.ui.theme.LtMotion

/**
 * 今見えているしるし 1 つ（動きの途中なら、その時点の位置と不透明度）。
 * x・y は拡大の段階 0 の世界の座標（dp）。拡大の段階が変わっても比べられるよう、段階 0 にそろえる
 */
data class MarkerNow(val cluster: PhotoCluster, val x: Double, val y: Double, val alpha: Float)

/**
 * まとめ直しで、前のしるしの組から新しい組へ移るあいだの、しるし 1 つの動き。
 * 進み具合 t（0→1。イージングをかけたあとの値）で、位置は from から to へ世界の座標の上を直線に、
 * 不透明度は t = fadeEnd までに fromAlpha から toAlpha へ移る
 */
data class MarkerSprite(
    /** 新しい組のしるしならそのまとまり、消えていくしるしなら前のまとまり（絵と枚数はこれで決まる） */
    val cluster: PhotoCluster,
    val fromX: Double,
    val fromY: Double,
    val toX: Double,
    val toY: Double,
    val fromAlpha: Float,
    val toAlpha: Float,
    val fadeEnd: Float,
    /** 新しい組のしるし（押せる）。false は消えていく前のしるし（押せない。動きが終わったら外す） */
    val clickable: Boolean,
    /** 重ね順。新しい組は表紙の新しいものほど上、消えていくしるしは新しい組より下 */
    val zIndex: Float,
    /**
     * 出どころのないしるし（どのしるしにも含まれていなかった写真）。sprite の不透明度は 1 のままで、
     * 画面の側が MarkerTransitions.FADE_IN_MS かけて 0 から 1 へ薄く出す（分かれるしるしの、動きの前半で濃くなりきる出方とは別）
     */
    val fadeIn: Boolean = false,
) {
    /** 表紙の写真の id。新しい組と消えていくしるしで重ならない */
    val key: Long get() = cluster.cover.id

    /** 動きの途中で位置か不透明度が変わるか（変わらないしるしは、進み具合を読まずに済ませる） */
    val moves: Boolean get() = fromX != toX || fromY != toY || fromAlpha != toAlpha

    fun xAt(t: Float): Double = lerp(fromX, toX, t)

    fun yAt(t: Float): Double = lerp(fromY, toY, t)

    fun alphaAt(t: Float): Float {
        if (fadeEnd <= 0f || t >= fadeEnd) return toAlpha
        return fromAlpha + (toAlpha - fromAlpha) * (t / fadeEnd).coerceIn(0f, 1f)
    }

    /** 進み具合 t の時点で見えている姿。alphaScale は、絵が遅れて届いたしるしの薄く出る分 */
    fun now(t: Float, alphaScale: Float = 1f): MarkerNow = MarkerNow(cluster, xAt(t), yAt(t), alphaAt(t) * alphaScale)

    private fun lerp(a: Double, b: Double, t: Float): Double = if (t >= 1f) b else if (t <= 0f) a else a + (b - a) * t
}

/** 選び直し（MarkerTransitions.reselect）の結果。sprites は出すしるし全部、added はそのうち新しく置いたもの */
class Reselected(val sprites: List<MarkerSprite>, val added: List<MarkerSprite>)

/** まとめ直しのたびに、今見えているしるし（old）から新しい組（new）へ移る動きを組み立てる。Android に依存しない */
object MarkerTransitions {

    /** 分かれて現れるしるしが濃くなりきる進み具合（動きの前半） */
    const val APPEAR_END = 0.5f

    /**
     * 出どころのないしるし（画面の外から入る・初めて開く・絵があとからできた）が、0 から 1 へ薄く出る長さ（ミリ秒）。
     * 長さの全体を使う（緩急は LtMotion.enterEasing）
     */
    const val FADE_IN_MS = LtMotion.ENTER

    /** 消えるしるしが消えきる進み具合（動きの終わりまでかけて） */
    const val VANISH_END = 1f

    fun x(p: MapPhoto): Double = MapClusters.worldX(p.lon, 0f)

    fun y(p: MapPhoto): Double = MapClusters.worldY(p.lat, 0f)

    /**
     * old から shown（新しい組のうち画面に出すもの。表紙の新しい順）へ移る動き。
     * all は新しい組のまとまり全部（消えるしるしの行き先を、画面の外まで含めて探す）。
     *
     * - new の表紙が old にもあれば、その今の位置・不透明度から自分の位置・1 へ（表紙が同じなら位置も同じなので、枚数だけが変わる）
     * - なければ、new の表紙の写真を含んでいた old（いちばん濃く見えているもの）の位置から自分の位置へ動き、0 から 1 へ濃くなる
     * - どの old にも含まれていなければ、その場に置き、出し方は画面の側に任せる（fadeIn。FADE_IN_MS かけて薄く出す）
     * - new に表紙のない old は、自分の表紙の写真を含む new の位置へ動きながら消える（行き先がなければその場で）。押せず、new より下に重ねる
     */
    fun build(old: List<MarkerNow>, shown: List<PhotoCluster>, all: List<PhotoCluster>): List<MarkerSprite> {
        val newCovers = shown.mapTo(HashSet()) { it.cover.id }
        val oldByCover = HashMap<Long, MarkerNow>()
        // 写真 → それを含む old のうち、いちばん濃く見えているもの
        val oldByPhoto = HashMap<Long, MarkerNow>()
        for (o in old) {
            oldByCover[o.cluster.cover.id] = o
            for (p in o.cluster.photos) {
                val prev = oldByPhoto[p.id]
                if (prev == null || o.alpha > prev.alpha) oldByPhoto[p.id] = o
            }
        }
        val out = ArrayList<MarkerSprite>(shown.size + old.size)
        val z = zIndexes(all)
        for (c in shown) {
            val toX = x(c.cover)
            val toY = y(c.cover)
            val zi = z[c.cover.id] ?: 0f
            val same = oldByCover[c.cover.id]
            val parent = oldByPhoto[c.cover.id]
            out += when {
                same != null -> MarkerSprite(c, same.x, same.y, toX, toY, same.alpha, 1f, APPEAR_END, true, zi)
                parent != null -> MarkerSprite(c, parent.x, parent.y, toX, toY, 0f, 1f, APPEAR_END, true, zi)
                else -> placed(c, zi, fadeIn = true)
            }
        }
        val leaving = old.filter { it.cluster.cover.id !in newCovers && it.alpha > 0f }
        if (leaving.isEmpty()) return out
        // 消えるしるしの行き先：その表紙の写真を含む new のまとまり
        val wanted = leaving.mapTo(HashSet()) { it.cluster.cover.id }
        val dest = HashMap<Long, PhotoCluster>()
        for (c in all) {
            for (p in c.photos) if (p.id in wanted) dest[p.id] = c
            if (dest.size == wanted.size) break
        }
        leaving.forEachIndexed { i, o ->
            val to = dest[o.cluster.cover.id]?.cover
            val toX = to?.let { x(it) } ?: o.x
            val toY = to?.let { y(it) } ?: o.y
            out += MarkerSprite(o.cluster, o.x, o.y, toX, toY, o.alpha, 0f, VANISH_END, clickable = false, zIndex = -(i + 1).toFloat())
        }
        return out
    }

    /**
     * まとめは同じまま、置くしるし（shown。表紙の新しい順）だけを選び直す（地図を動かしているあいだ）。分かれる・まとまる動きは起こさない。
     * - shown にあって今出しているしるしは、そのまま（動きの途中なら、その動きを続ける）
     * - shown になく今出しているしるし（新しい組のもの）は外す（画面の外）。消えていく途中のしるしは、その動きを続ける
     * - shown にあって出していないしるしは、自分の位置に不透明度 1 で置く。画面の中（onScreen）に置くものは fadeIn にして、画面の側で薄く出す
     * all は今のまとまり全部（重ね順に使う）
     */
    fun reselect(current: List<MarkerSprite>, shown: List<PhotoCluster>, all: List<PhotoCluster>, onScreen: Set<Long>): Reselected {
        val want = shown.mapTo(HashSet()) { it.cover.id }
        // 消えていく途中のしるしと同じ表紙を置き直すときは、消えていくほうを外す（同じしるしを 2 つ出さない）
        val kept = current.filter { if (it.clickable) it.key in want else it.key !in want }
        val have = kept.filter { it.clickable }.mapTo(HashSet()) { it.key }
        val missing = shown.filter { it.cover.id !in have }
        if (missing.isEmpty() && kept.size == current.size) return Reselected(current, emptyList())
        val z = zIndexes(all)
        val added = missing.map { placed(it, z[it.cover.id] ?: 0f, fadeIn = it.cover.id in onScreen) }
        return Reselected(kept + added, added)
    }

    /** 動かずに自分の位置に置くしるし */
    private fun placed(c: PhotoCluster, zIndex: Float, fadeIn: Boolean): MarkerSprite {
        val px = x(c.cover)
        val py = y(c.cover)
        return MarkerSprite(c, px, py, px, py, 1f, 1f, 0f, clickable = true, zIndex = zIndex, fadeIn = fadeIn)
    }

    /** 重ね順：表紙の新しいまとまりほど上（all は表紙の新しい順）。選び直しで足したしるしとも、順がそろう */
    private fun zIndexes(all: List<PhotoCluster>): HashMap<Long, Float> {
        val out = HashMap<Long, Float>(all.size * 2)
        all.forEachIndexed { i, c -> out[c.cover.id] = (all.size - i).toFloat() }
        return out
    }
}
