package io.github.lighttable.data

import android.app.Application
import androidx.room.Room
import io.github.lighttable.data.db.LtDatabase
import io.github.lighttable.data.repo.CameraRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 機種の表示名（ライブラリのカメラのタブの見出し。2026-12-10） */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class CameraNameTest {
    private lateinit var db: LtDatabase
    private lateinit var cameras: CameraRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LtDatabase::class.java).allowMainThreadQueries().build()
        cameras = CameraRepository(db)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun 付けた名前を前後の空白を除いて覚え_付け直すと置き換える() = runTest {
        cameras.rename("NIKON Z f", "  Z f ")
        assertEquals(mapOf("NIKON Z f" to "Z f"), cameras.observeNames().first())

        cameras.rename("NIKON Z f", "Zf")
        assertEquals(mapOf("NIKON Z f" to "Zf"), cameras.observeNames().first())
    }

    @Test
    fun 空か機種名と同じ名前にすると_機種名に戻る() = runTest {
        cameras.rename("LEICA TL2", "TL2")
        cameras.rename("NIKON Z f", "Z f")
        cameras.rename("LEICA TL2", "   ")
        cameras.rename("NIKON Z f", "NIKON Z f")
        assertEquals(emptyMap<String, String>(), cameras.observeNames().first())
    }
}
