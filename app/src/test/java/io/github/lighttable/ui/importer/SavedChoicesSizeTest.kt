package io.github.lighttable.ui.importer

import android.app.Application
import android.net.Uri
import android.os.Bundle
import android.os.Parcel
import androidx.lifecycle.SavedStateHandle
import io.github.lighttable.data.repo.RawJpgMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * F-18：選んだ写真の URI を残すと、保存の大きさの上限（約 1 MB）を超えることがある。
 * 典型的な SAF の文書の URI（121 字）は、Bundle を Parcel にすると 1 本あたり約 316 バイト（3,000 本で約 950 KB）
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class SavedChoicesSizeTest {

    private fun uri(i: Int) = Uri.parse(
        "content://com.android.externalstorage.documents/tree/1411-C46D%3ADCIM/document/1411-C46D%3ADCIM%2F100LEICA%2FL" + (1_000_000 + i) + ".JPG",
    )

    private fun uris(n: Int) = (0 until n).map(::uri).toSet()

    /** SavedStateHandle の中身を Bundle にして Parcel にした大きさ（プロセスの外へ渡すときの大きさ） */
    private fun parcelBytes(h: SavedStateHandle): Int {
        val b = Bundle()
        h.keys().forEach { k ->
            when (val v = h.get<Any?>(k)) {
                is ArrayList<*> -> b.putParcelableArrayList(k, ArrayList(v.map { it as Uri }))
                is Boolean -> b.putBoolean(k, v)
                is String -> b.putString(k, v)
                is Long -> b.putLong(k, v)
                is LongArray -> b.putLongArray(k, v)
                null -> b.putString(k, null)
                else -> error("想定していない型 $k")
            }
        }
        val p = Parcel.obtain()
        try {
            b.writeToParcel(p, 0)
            return p.dataSize()
        } finally {
            p.recycle()
        }
    }

    private fun restarted(h: SavedStateHandle) = SavedStateHandle(h.keys().associateWith { h.get<Any?>(it) })

    @Test
    fun 見積もりは実際の大きさより小さくならない() {
        listOf(1, 100, 1000).forEach { n ->
            val h = SavedStateHandle()
            h["import.selected"] = ArrayList(uris(n))
            assertTrue("$n 本", SavedChoices.selectedBytes(uris(n)) >= parcelBytes(h) - 64)
        }
    }

    @Test
    fun 数百枚なら選んだ写真も残す() {
        val ch = ImportChoices(selected = uris(500), destAlbumId = 7, destChosen = true)
        val h = SavedStateHandle()
        SavedChoices.write(h, ch)

        assertTrue(parcelBytes(h) <= SavedChoices.MAX_BYTES)
        assertEquals(ch, SavedChoices.read(restarted(h), ImportChoices()))
    }

    @Test
    fun 上限を超える枚数なら_選んだ写真だけ残さず_ほかは残す() {
        val ch = ImportChoices(
            selected = uris(3000), newOnly = true, mode = RawJpgMode.JpgOnly,
            destAlbumId = 7, destChosen = true, tagIds = setOf(3), camera = "M",
        )
        val h = SavedStateHandle()
        SavedChoices.write(h, ch)

        assertTrue("保存の大きさ ${parcelBytes(h)}", parcelBytes(h) <= SavedChoices.MAX_BYTES)
        assertEquals(ch.copy(selected = emptySet()), SavedChoices.read(restarted(h), ImportChoices()))
    }

    @Test
    fun 上限を超えたあと減らせば_また残す() {
        val h = SavedStateHandle()
        SavedChoices.write(h, ImportChoices(selected = uris(3000)))
        SavedChoices.write(h, ImportChoices(selected = uris(10)))

        assertEquals(uris(10), SavedChoices.read(restarted(h), ImportChoices()).selected)
    }
}
