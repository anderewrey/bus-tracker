// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.portal

import io.github.anderewrey.bustracker.net.LoginFailed
import io.github.anderewrey.bustracker.net.LoginUnavailable
import io.github.anderewrey.bustracker.net.SessionExpired
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test

/** The app's client against the made-up portal: the login, the bus position, a lost session. */
class PortalSessionTest {
    @get:Rule
    val portal = FakePortal()

    private fun position() = portal.client.refresh("child").let { it.busLat to it.busLon }

    @Test
    fun eachRefreshBringsTheNewPosition() {
        portal.login()
        assertEquals(44.7384 to -63.3055, position())
        portal.buses = mapOf(FakePortal.CHILD to (44.7379 to -63.3051))
        portal.updated = "7:25:00 AM"
        assertEquals(44.7379 to -63.3051, position())
        assertEquals("7:25:00 AM", portal.client.refresh("child").updated)
        assertEquals(1, portal.logins)
    }

    @Test
    fun wrongPasswordIsRefused() {
        assertThrows(LoginFailed::class.java) { portal.client.login(FakePortal.USER, "wrong") }
    }

    /** The parent sees that it isn't about the password. */
    @Test
    fun anUnusualRefusalSaysItsCode() {
        portal.tooManyLogins = true
        assertEquals("BusPlanner did not accept the login (HTTP 429)", assertThrows(LoginFailed::class.java) { portal.login() }.message)
    }

    /** A portal that is down says nothing about the password. */
    @Test
    fun aPortalThatIsDownRefusesNothing() {
        portal.down = true
        assertThrows(LoginUnavailable::class.java) { portal.login() }
        portal.down = false
        portal.login()
        assertEquals(1, portal.logins)
    }

    @Test
    fun aDroppedSessionWorksAgainAfterALogin() {
        portal.login()
        position()
        portal.dropSession()
        assertThrows(SessionExpired::class.java) { position() }
        portal.login()
        assertEquals(44.7384 to -63.3055, position())
    }

    /** Showing the page's old position would look like a bus standing still. */
    @Test
    fun anAnswerWithNoUpdateIsALostSession() {
        portal.login()
        portal.refreshIsEmpty = true
        assertThrows(SessionExpired::class.java) { position() }
    }
}
