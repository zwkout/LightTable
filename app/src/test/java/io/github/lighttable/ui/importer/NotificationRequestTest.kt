package io.github.lighttable.ui.importer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 取り込みのときの通知の許可は、一度だけ求める（SPEC 4.2・11 章、2026-11-12 に決定） */
class NotificationRequestTest {

    @Test
    fun まだ求めていなくて許可がなければ求める() {
        assertTrue(shouldRequestNotifications(granted = false, alreadyAsked = false))
    }

    @Test
    fun 一度求めたら_断られていても二度は求めない() {
        assertFalse(shouldRequestNotifications(granted = false, alreadyAsked = true))
    }

    @Test
    fun 許可があれば求めない() {
        assertFalse(shouldRequestNotifications(granted = true, alreadyAsked = false))
    }
}
