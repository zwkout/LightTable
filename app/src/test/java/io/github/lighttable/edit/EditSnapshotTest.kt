package io.github.lighttable.edit

import org.junit.Assert.assertEquals
import org.junit.Test

/** C-11：編集の状態と履歴を、プロセスが終わっても戻せる形（数の並び）にする */
class EditSnapshotTest {

    private val aspect = 1.5f

    @Test
    fun 状態の並びを書いて読むと同じになる() {
        val a = EditGeometry.setRatio(EditGeometry.rotateLeft(EditGeometry.setAngle(EditGeometry.initial(aspect), 2.5f)), EditRatio.Portrait4x5)
        val b = EditGeometry.initial(aspect).copy(crop = CropRect(-0.5f, -0.25f, 0.25f, 0.4f), ratio = EditRatio.Free)
        val states = listOf(a, b, EditGeometry.initial(aspect))

        assertEquals(states, EditSnapshot.decode(EditSnapshot.encode(states), aspect))
    }

    @Test
    fun 空や壊れた並びは空にする() {
        assertEquals(emptyList<EditState>(), EditSnapshot.decode(null, aspect))
        assertEquals(emptyList<EditState>(), EditSnapshot.decode(EditSnapshot.encode(emptyList()), aspect))
        assertEquals(emptyList<EditState>(), EditSnapshot.decode(floatArrayOf(1f, 2f, 3f), aspect))
    }
}
