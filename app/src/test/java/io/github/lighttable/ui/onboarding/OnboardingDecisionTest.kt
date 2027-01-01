package io.github.lighttable.ui.onboarding

import io.github.lighttable.data.media.MediaAccess
import org.junit.Assert.assertEquals
import org.junit.Test

/** 初回の説明から先へ進むか（J-17。SPEC 4.1） */
class OnboardingDecisionTest {

    @Test
    fun すべて許可なら_ライブラリへ進み_フォルダを選んでもらう() {
        assertEquals(OnboardingNext.LibraryAndFolders, onboardingNext(MediaAccess.Full))
    }

    @Test
    fun 選んだ写真だけの許可でも_ライブラリへ進む_お知らせですべて許可を求める() {
        assertEquals(OnboardingNext.Library, onboardingNext(MediaAccess.Partial))
    }

    @Test
    fun 許可がなければ_初回の説明に留まる() {
        assertEquals(OnboardingNext.Stay, onboardingNext(MediaAccess.Denied))
    }
}
