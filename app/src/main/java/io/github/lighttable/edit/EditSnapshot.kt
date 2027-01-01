package io.github.lighttable.edit

/**
 * 編集の状態の並びを、SavedStateHandle に入れられる数の並びにする（C-11。プロセスが終わっても、切り抜き・角度・履歴を戻す）。
 * 1 つの状態は 7 つの数：90° 回転の回数、角度、切り抜き枠の左・上・右・下、比率の番号。
 * 写真の比率（aspect）は、戻すときに読み直した写真から入れる
 */
object EditSnapshot {

    private const val SIZE = 7

    fun encode(states: List<EditState>): FloatArray {
        val out = FloatArray(states.size * SIZE)
        states.forEachIndexed { i, s ->
            val o = i * SIZE
            out[o] = s.quarterTurns.toFloat()
            out[o + 1] = s.angle
            out[o + 2] = s.crop.left
            out[o + 3] = s.crop.top
            out[o + 4] = s.crop.right
            out[o + 5] = s.crop.bottom
            out[o + 6] = s.ratio.ordinal.toFloat()
        }
        return out
    }

    /** 並びが壊れていれば（長さが合わない、比率の番号がない）空にする */
    fun decode(values: FloatArray?, aspect: Float): List<EditState> {
        if (values == null || values.size % SIZE != 0) return emptyList()
        return (0 until values.size / SIZE).map { i ->
            val o = i * SIZE
            val ratio = EditRatio.entries.getOrNull(values[o + 6].toInt()) ?: return emptyList()
            EditState(
                aspect = aspect,
                quarterTurns = values[o].toInt(),
                angle = values[o + 1],
                crop = CropRect(values[o + 2], values[o + 3], values[o + 4], values[o + 5]),
                ratio = ratio,
            )
        }
    }
}
