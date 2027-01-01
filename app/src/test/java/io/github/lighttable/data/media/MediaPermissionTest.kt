package io.github.lighttable.data.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 写真の許可を求めるか、端末の設定へ案内するか（初回の説明とライブラリで共用。棚卸し J-6・J-14） */
class MediaPermissionTest {

    private fun forGood(access: MediaAccess = MediaAccess.Denied, rationale: Boolean = false, deniedBefore: Boolean = false, askedNow: Int = 0) =
        MediaPermission.deniedForGood(access, rationale, deniedBefore, askedNow)

    @Test
    fun まだ求めていなければ_求める() {
        assertFalse(forGood())
    }

    @Test
    fun 一度断られたあとは_もう一度求める() {
        assertFalse(forGood(rationale = true, deniedBefore = true, askedNow = 1))
    }

    @Test
    fun 前の起動で_2_回断られていたら_はじめから設定へ案内する() {
        assertTrue(forGood(deniedBefore = true, askedNow = 0))
    }

    @Test
    fun 断られた印がなくても_この画面で_2_回求めて出なければ_設定へ案内する() {
        assertFalse(forGood(askedNow = 1))
        assertTrue(forGood(askedNow = 2))
    }

    @Test
    fun 許可があれば_一部だけでも_設定へは案内しない() {
        assertFalse(forGood(access = MediaAccess.Partial, deniedBefore = true, askedNow = 2))
        assertFalse(forGood(access = MediaAccess.Full, deniedBefore = true, askedNow = 2))
    }
}
