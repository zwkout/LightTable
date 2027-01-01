package io.github.lighttable.data

import android.app.Application
import androidx.room.Room
import io.github.lighttable.data.db.AlbumEntity
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.repo.DestinationRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 機種ごとの前回の取り込み先 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class DestinationRepositoryTest {
    private lateinit var db: LtDatabase
    private lateinit var destinations: DestinationRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LtDatabase::class.java).allowMainThreadQueries().build()
        destinations = DestinationRepository(db) { 1_000L }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun 登録を解除したアルバムは_取り込み先として返さない() = runTest {
        val a = db.albums().insert(AlbumEntity(bucketId = 1, relativePath = "DCIM/A/", createdAt = 1))
        destinations.remember("cam", a)
        assertEquals(a, destinations.get("cam"))

        db.albums().update(db.albums().get(a)!!.copy(isRegistered = false))
        assertNull(destinations.get("cam"))

        // 登録し直せば、覚えていた取り込み先に戻る
        db.albums().update(db.albums().get(a)!!.copy(isRegistered = true))
        assertEquals(a, destinations.get("cam"))
    }

    /** F-3：DCIM・Pictures の外のアルバムには取り込めないので、覚えていても取り込み先に入れない（2026-12-03 に利用者が決めた） */
    @Test
    fun DCIM_と_Pictures_の外のアルバムは_取り込み先として返さない() = runTest {
        val a = db.albums().insert(AlbumEntity(bucketId = 2, relativePath = "Download/LtC6/", createdAt = 1))
        destinations.remember("cam", a)
        assertNull(destinations.get("cam"))
    }

    /** 覚えている取り込み先を、全部の機種の分まとめて引いても、1 つずつ引いたのと同じになる（2027-01-01 に、いつも空になる不具合があった） */
    @Test
    fun 覚えている取り込み先を_機種ごとにまとめて返す() = runTest {
        val a = db.albums().insert(AlbumEntity(bucketId = 1, relativePath = "DCIM/A/", createdAt = 1))
        val b = db.albums().insert(AlbumEntity(bucketId = 2, relativePath = "Pictures/B/", createdAt = 1))
        val hidden = db.albums().insert(AlbumEntity(bucketId = 3, relativePath = "DCIM/C/", isRegistered = false, createdAt = 1))
        destinations.remember("camA", a)
        destinations.remember("camB", b)
        destinations.remember("camC", hidden)
        assertEquals("登録を解除したアルバムは入れない", mapOf<String?, Long>("camA" to a, "camB" to b), destinations.importable(destinations.observeAll().first()))
    }
}
