package io.github.lighttable.edit

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 切り抜き枠。単位は、元の写真を正立させたときの高さを 1 とした長さ。原点は写真の中心、y は下向き。
 * 枠は画面に対してまっすぐで、写真のほうが角度ぶん回る。
 */
data class CropRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2
    val centerY: Float get() = (top + bottom) / 2

    fun scaledAround(cx: Float, cy: Float, k: Float) = CropRect(cx + (left - cx) * k, cy + (top - cy) * k, cx + (right - cx) * k, cy + (bottom - cy) * k)
    fun offset(dx: Float, dy: Float) = CropRect(left + dx, top + dy, right + dx, bottom + dy)
    fun lerp(to: CropRect, t: Float) = CropRect(left + (to.left - left) * t, top + (to.top - top) * t, right + (to.right - right) * t, bottom + (to.bottom - bottom) * t)

    companion object {
        fun centered(width: Float, height: Float, cx: Float = 0f, cy: Float = 0f) = CropRect(cx - width / 2, cy - height / 2, cx + width / 2, cy + height / 2)
    }
}

/**
 * 平面のアフィン変換。(x, y) → (a·x + c·y + e, b·x + d·y + f)。y は下向き。
 * android.graphics.Matrix には values の並び（setValues）で渡す
 */
data class Affine(val a: Float = 1f, val b: Float = 0f, val c: Float = 0f, val d: Float = 1f, val e: Float = 0f, val f: Float = 0f) {
    fun map(x: Float, y: Float): Pair<Float, Float> = (a * x + c * y + e) to (b * x + d * y + f)

    /** この変換のあとに o を行う変換 */
    fun then(o: Affine) = Affine(
        a = o.a * a + o.c * b, b = o.b * a + o.d * b,
        c = o.a * c + o.c * d, d = o.b * c + o.d * d,
        e = o.a * e + o.c * f + o.e, f = o.b * e + o.d * f + o.f,
    )

    fun translated(dx: Float, dy: Float) = then(Affine(e = dx, f = dy))
    fun scaled(sx: Float, sy: Float = sx) = then(Affine(a = sx, d = sy))

    /** 時計回りに degrees 度回す（原点が軸） */
    fun rotated(degrees: Float): Affine {
        val r = Math.toRadians(degrees.toDouble())
        val cos = cos(r).toFloat()
        val sin = sin(r).toFloat()
        return then(Affine(a = cos, b = sin, c = -sin, d = cos))
    }

    /** android.graphics.Matrix.setValues の並び */
    fun values(): FloatArray = floatArrayOf(a, c, e, b, d, f, 0f, 0f, 1f)
}

/** 比率のチップ（SPEC 4.3.3）。縦長と横長の両方を最初から並べる */
enum class EditRatio(val w: Int, val h: Int) {
    Free(0, 0),
    Original(0, 0),
    Square(1, 1),
    Portrait4x5(4, 5),
    Landscape5x4(5, 4),
    Landscape16x9(16, 9),
    Portrait9x16(9, 16),
    ;

    /** 幅 / 高さ。自由なら null。元の比率は、90° 回したあとの写真の比率 */
    fun value(imageAspect: Float): Float? = when (this) {
        Free -> null
        Original -> imageAspect
        else -> w.toFloat() / h
    }

    /** 90° 回したときの相手（4:5 ⇄ 5:4、16:9 ⇄ 9:16） */
    fun turned(): EditRatio = when (this) {
        Portrait4x5 -> Landscape5x4
        Landscape5x4 -> Portrait4x5
        Landscape16x9 -> Portrait9x16
        Portrait9x16 -> Landscape16x9
        else -> this
    }
}

/** 切り抜き枠のつまみ（四隅と四辺） */
enum class CropHandle(val sx: Int, val sy: Int) {
    TopLeft(-1, -1), Top(0, -1), TopRight(1, -1), Right(1, 0), BottomRight(1, 1), Bottom(0, 1), BottomLeft(-1, 1), Left(-1, 0);

    val isCorner: Boolean get() = sx != 0 && sy != 0
}

/**
 * 編集の状態。
 * @param aspect 元の写真を正立させたときの幅 / 高さ
 * @param quarterTurns 90° 回転の回数（時計回り。左へ回すと 1 減る）
 * @param angle 角度（度。時計回りが正。−45〜+45）
 */
data class EditState(
    val aspect: Float,
    val quarterTurns: Int = 0,
    val angle: Float = 0f,
    val crop: CropRect,
    val ratio: EditRatio = EditRatio.Original,
) {
    /** 90° 回したあとの写真の幅と高さ（単位は上と同じ） */
    val imageWidth: Float get() = if (quarterTurns % 2 == 1) 1f else aspect
    val imageHeight: Float get() = if (quarterTurns % 2 == 1) aspect else 1f
    val imageAspect: Float get() = imageWidth / imageHeight

    /** 開いたときと同じか（保存できるか、閉じるときに確かめるかの判定） */
    fun sameAs(other: EditState): Boolean =
        quarterTurns == other.quarterTurns && abs(angle - other.angle) < 0.01f &&
            listOf(crop.left - other.crop.left, crop.top - other.crop.top, crop.right - other.crop.right, crop.bottom - other.crop.bottom).all { abs(it) < 1e-4f }
}

/**
 * 編集の計算（SPEC 4.3.3）。画面にも書き出しにも依らない、純粋な計算だけを置く。
 * 枠が写真の中にあるか：枠の四隅を、角度ぶん逆に回して写真の座標に戻し、写真の外へ出ていないかを見る。
 */
object EditGeometry {

    const val MIN_ANGLE = -45f
    const val MAX_ANGLE = 45f
    /** 角度の刻み（1° をいくつに分けるか。0.1° 刻み） */
    const val ANGLE_DIVISIONS = 10

    /** 0° に吸い付く幅（度） */
    const val ANGLE_SNAP = 0.3f

    /** 枠の短い辺の下限（写真の短い辺に対する割合） */
    const val MIN_SIDE = 0.1f

    private const val EPS = 1e-4f

    /** 開いたときの状態：90° 回転なし、角度 0、写真の全体、比率は元の比率 */
    fun initial(aspect: Float): EditState = EditState(aspect, crop = CropRect.centered(aspect, 1f))

    /** 角度ぶん回した写真（幅 w、高さ h、中心が原点）の中に、点 (x, y) があるか */
    fun contains(w: Float, h: Float, angle: Float, x: Float, y: Float): Boolean {
        val r = Math.toRadians(angle.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        val px = x * c + y * s
        val py = -x * s + y * c
        return abs(px) <= w / 2 + EPS && abs(py) <= h / 2 + EPS
    }

    fun fits(state: EditState, crop: CropRect = state.crop): Boolean = fits(state.imageWidth, state.imageHeight, state.angle, crop)

    fun fits(w: Float, h: Float, angle: Float, crop: CropRect): Boolean =
        contains(w, h, angle, crop.left, crop.top) && contains(w, h, angle, crop.right, crop.top) &&
            contains(w, h, angle, crop.left, crop.bottom) && contains(w, h, angle, crop.right, crop.bottom)

    /** 枠の短い辺の下限（単位は上と同じ） */
    fun minSide(state: EditState): Float = min(state.imageWidth, state.imageHeight) * MIN_SIDE

    private fun valid(state: EditState, crop: CropRect): Boolean {
        val m = minSide(state) - EPS
        return crop.width >= m && crop.height >= m && fits(state, crop)
    }

    /** 0 から 1 のうち、ok が成り立ついちばん大きい値（0 で成り立つ前提） */
    private inline fun largest(ok: (Float) -> Boolean): Float {
        if (ok(1f)) return 1f
        var lo = 0f
        var hi = 1f
        repeat(24) {
            val mid = (lo + hi) / 2
            if (ok(mid)) lo = mid else hi = mid
        }
        return lo
    }

    /**
     * 写真の中に入る、いちばん大きい枠（比率 ratio、中心は原点）。ratio が null なら写真の比率。
     * 傾けたときは、余白が出ないように小さくなる（画面では写真が大きく見える）
     */
    fun largestRect(w: Float, h: Float, angle: Float, ratio: Float?): CropRect {
        val r = ratio ?: (w / h)
        val base = if (r >= w / h) CropRect.centered(w, w / r) else CropRect.centered(h * r, h)
        return base.scaledAround(0f, 0f, largest { fits(w, h, angle, base.scaledAround(0f, 0f, it)) })
    }

    /**
     * 角度を変える。枠が写真からはみ出すなら、枠の中心を保って小さくする（＝写真を自動で拡大する）。
     * それでも小さくなりすぎるときは、枠を写真の中心へ寄せる
     */
    fun setAngle(state: EditState, angle: Float, snapZero: Boolean = true): EditState {
        val a = snapAngle(angle, snapZero)
        val next = state.copy(angle = a)
        if (fits(next)) return next
        val c = state.crop
        val k = if (contains(next.imageWidth, next.imageHeight, a, c.centerX, c.centerY)) {
            largest { fits(next, c.scaledAround(c.centerX, c.centerY, it)) }
        } else {
            0f
        }
        val shrunk = c.scaledAround(c.centerX, c.centerY, k)
        if (min(shrunk.width, shrunk.height) >= minSide(next)) return next.copy(crop = shrunk)
        val centered = CropRect.centered(c.width, c.height)
        return next.copy(crop = centered.scaledAround(0f, 0f, largest { fits(next, centered.scaledAround(0f, 0f, it)) }))
    }

    /** 角度を 0.1° 刻みにそろえ、範囲に収める。snapZero なら、0° の近くでは 0° に吸い付く */
    fun snapAngle(angle: Float, snapZero: Boolean = true): Float {
        val a = angle.coerceIn(MIN_ANGLE, MAX_ANGLE)
        if (snapZero && abs(a) < ANGLE_SNAP) return 0f
        return Math.round(a * ANGLE_DIVISIONS).toFloat() / ANGLE_DIVISIONS
    }

    /** 左へ 90° 回す。枠も一緒に回り、比率のチップは縦横が入れ替わる */
    fun rotateLeft(state: EditState): EditState {
        val c = state.crop
        // 左回り（y は下向き）：(x, y) → (y, −x)
        val crop = CropRect(c.top, -c.right, c.bottom, -c.left)
        return state.copy(quarterTurns = (state.quarterTurns + 3) % 4, crop = crop, ratio = state.ratio.turned())
    }

    /** 比率を選ぶ。その比率で入るいちばん大きい枠にする（中心は写真の中心） */
    fun setRatio(state: EditState, ratio: EditRatio): EditState {
        if (ratio == EditRatio.Free) return state.copy(ratio = ratio)
        val crop = largestRect(state.imageWidth, state.imageHeight, state.angle, ratio.value(state.imageAspect))
        return state.copy(crop = crop, ratio = ratio)
    }

    /**
     * つまみを (dx, dy) だけ動かす（単位は上と同じ）。比率が決まっていれば保つ。
     * 写真からはみ出す・小さくなりすぎるときは、動かせるところまで動かす
     */
    fun dragHandle(state: EditState, handle: CropHandle, dx: Float, dy: Float): EditState {
        val ratio = state.ratio.value(state.imageAspect)
        fun moved(t: Float): CropRect = moveHandle(state.crop, handle, dx * t, dy * t, ratio)
        val t = largest { valid(state, moved(it)) }
        return state.copy(crop = moved(t))
    }

    private fun moveHandle(c: CropRect, handle: CropHandle, dx: Float, dy: Float, ratio: Float?): CropRect {
        if (ratio == null) {
            return CropRect(
                if (handle.sx < 0) c.left + dx else c.left,
                if (handle.sy < 0) c.top + dy else c.top,
                if (handle.sx > 0) c.right + dx else c.right,
                if (handle.sy > 0) c.bottom + dy else c.bottom,
            )
        }
        if (handle.isCorner) {
            // 横の動きと縦の動きから見積もった幅の、平均だけ広げる。向かいの角は動かさない
            val w = (c.width + (handle.sx * dx + handle.sy * dy * ratio) / 2).coerceAtLeast(0f)
            val h = w / ratio
            val ax = if (handle.sx < 0) c.right else c.left
            val ay = if (handle.sy < 0) c.bottom else c.top
            return CropRect(
                if (handle.sx < 0) ax - w else ax,
                if (handle.sy < 0) ay - h else ay,
                if (handle.sx < 0) ax else ax + w,
                if (handle.sy < 0) ay else ay + h,
            )
        }
        // 辺：動かした向きの長さを変え、もう一方は中心を保って比率どおりにする
        return if (handle.sx != 0) {
            val w = (c.width + handle.sx * dx).coerceAtLeast(0f)
            val h = w / ratio
            val left = if (handle.sx < 0) c.right - w else c.left
            CropRect(left, c.centerY - h / 2, left + w, c.centerY + h / 2)
        } else {
            val h = (c.height + handle.sy * dy).coerceAtLeast(0f)
            val w = h * ratio
            val top = if (handle.sy < 0) c.bottom - h else c.top
            CropRect(c.centerX - w / 2, top, c.centerX + w / 2, top + h)
        }
    }

    /**
     * 2 本指で写真を拡大・移動する。写真を zoom 倍に広げると、枠は 1/zoom 倍になる（点 (px, py) を中心に）。
     * 写真を (panX, panY) 動かすと、枠は逆へ動く。はみ出すときは、動かせるところまで
     */
    fun transform(state: EditState, zoom: Float, px: Float, py: Float, panX: Float, panY: Float): EditState {
        val target = state.crop.scaledAround(px, py, 1f / zoom).offset(-panX, -panY)
        val t = largest { valid(state, state.crop.lerp(target, it)) }
        return state.copy(crop = state.crop.lerp(target, t))
    }

    /** 書き出しの大きさ（ピクセル）。uprightHeightPx は元の写真を正立させたときの高さ */
    fun outputSize(state: EditState, uprightHeightPx: Int): Pair<Int, Int> =
        max(1, Math.round(state.crop.width * uprightHeightPx)) to max(1, Math.round(state.crop.height * uprightHeightPx))

    /** 回転の合計（度。時計回り）。保存されたファイルの向き（Exif）、90° 回転、角度を足したもの */
    fun totalRotation(state: EditState, exifRotation: Int): Float = exifRotation + state.quarterTurns * 90f + state.angle

    /**
     * 書き出しで元のファイルから読む範囲（ピクセル。元のファイルの保存された向きのまま）。
     * 枠の四隅を、回転の合計ぶん逆に回し（反転していれば左右を戻し）て元のファイルの座標に戻し、それを囲む四角を、ファイルの範囲に収めたもの。
     * @param exifFlipped 保存された向きが反転を含むか（Exif の向き 2・4・5・7）。正立させるには、先に左右を反転してから exifRotation だけ回す
     * @return left, top, right, bottom
     */
    fun sourceRegion(state: EditState, rawWidth: Int, rawHeight: Int, exifRotation: Int, exifFlipped: Boolean = false): IntArray {
        val uprightHeight = if (exifRotation % 180 == 0) rawHeight else rawWidth
        val r = Math.toRadians(-totalRotation(state, exifRotation).toDouble())
        val c = cos(r)
        val s = sin(r)
        val crop = state.crop
        var minX = Double.MAX_VALUE
        var minY = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE
        for ((x, y) in listOf(crop.left to crop.top, crop.right to crop.top, crop.left to crop.bottom, crop.right to crop.bottom)) {
            val fx = x.toDouble() * uprightHeight
            val fy = y.toDouble() * uprightHeight
            // 時計回りに −θ 回す（y は下向き）
            val rx = (fx * c - fy * s) * (if (exifFlipped) -1 else 1) + rawWidth / 2.0
            val ry = fx * s + fy * c + rawHeight / 2.0
            minX = min(minX, rx); maxX = max(maxX, rx)
            minY = min(minY, ry); maxY = max(maxY, ry)
        }
        return intArrayOf(
            floor(minX).toInt().coerceIn(0, rawWidth - 1),
            floor(minY).toInt().coerceIn(0, rawHeight - 1),
            ceil(maxX).toInt().coerceIn(1, rawWidth),
            ceil(maxY).toInt().coerceIn(1, rawHeight),
        )
    }

    /**
     * 切り抜いて回した絵を描く変換（書き出しと、保存したあとにビューアへ先に出す絵で使う）。
     * 読んだ絵の点 → srcScale 倍して origin だけずらす（元の絵の中心が原点）→ （flipped なら）左右を反転 → rotation 度回す
     * → 枠の左上が原点 → outScale 倍
     * @param rotation 回転の合計（度。時計回り。totalRotation）
     * @param originX 読んだ絵の左上の、元の絵の中心からの位置（px）
     * @param srcScale 読んだ絵の 1 px が、元の絵の何 px か（縮めて読んだときは 2、4…）
     * @param unit 元の絵を正立させたときの高さ（px。枠の単位 1 の長さ）
     */
    fun cropTransform(
        state: EditState, rotation: Float, flipped: Boolean,
        originX: Float, originY: Float, srcScale: Float, unit: Float, outScale: Float,
    ): Affine {
        var t = Affine().scaled(srcScale).translated(originX, originY)
        if (flipped) t = t.scaled(-1f, 1f)
        return t.rotated(rotation).translated(-state.crop.left * unit, -state.crop.top * unit).scaled(outScale)
    }

    /** 読み込みの縮小（1、2、4…）。読む範囲と書き出しの 2 枚が、使えるメモリ budget バイトに収まるように */
    fun sampleSize(regionWidth: Int, regionHeight: Int, outWidth: Int, outHeight: Int, budget: Long): Int {
        var s = 1
        while (s < 64) {
            val bytes = 4L * (regionWidth.toLong() / s * (regionHeight / s) + outWidth.toLong() / s * (outHeight / s))
            if (bytes <= budget) break
            s *= 2
        }
        return s
    }
}
