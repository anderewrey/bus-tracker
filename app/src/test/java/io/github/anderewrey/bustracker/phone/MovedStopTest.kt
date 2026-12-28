// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import io.github.anderewrey.bustracker.MainActivity
import io.github.anderewrey.bustracker.Session
import io.github.anderewrey.bustracker.data.Zone
import io.github.anderewrey.bustracker.data.ZoneRole
import io.github.anderewrey.bustracker.net.StopRow
import io.github.anderewrey.bustracker.portal.FakePortal
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * BusPlanner moved the stop of B101 AM out of Home zone. The app finds it when watching starts, at
 * 7:03, and asks the parent on the Changes page: where the alarm rings depends on the answer.
 */
@RunWith(RobolectricTestRunner::class)
class MovedStopTest {
    @get:Rule
    val screen = createEmptyComposeRule()
    @get:Rule(order = 0)
    val portal = FakePortal()
    @get:Rule(order = 1)
    val phone = SchoolMorning(portal)
    private var app: ActivityScenario<MainActivity>? = null

    private val run = morningRun()
    private val newStop = 44.7421 to -63.3012
    /** Around the new stop: the parent drew it for another child, for example. */
    private val corner = Zone("corner", "Corner zone", ZoneRole.MAIN, listOf(44.7412 to -63.3025, 44.7430 to -63.3025, 44.7430 to -63.3000, 44.7412 to -63.3000))

    private val nothing = emptyList<String>()

    @Test
    fun withoutAnAnswerTheAlarmKeepsItsZone() {
        theStopMoves(home, corner)
        phone.check("7:32", atTheStop)
        assertEquals(listOf("B101 entered Home zone"), phone.ringing)
        assertEquals("still asked", 1, Session.changes.value.size)
    }

    @Test
    fun theSameConfigurationKeepsItsZone() {
        theStopMoves(home, corner)
        answer("Keep same configuration")
        openSetup()
        screen.onNodeWithText("Home zone: the alarm rings when the bus enters it.").performScrollTo()
        phone.check("7:32", atTheStop)
        assertEquals(listOf("B101 entered Home zone"), phone.ringing)
    }

    @Test
    fun aNewConfigurationRingsAtTheNewStop() {
        theStopMoves(home, corner)
        answer("New configuration")
        openSetup()
        screen.onNodeWithText("Corner zone: the alarm rings when the bus enters it.").performScrollTo()
        phone.check("7:30", atTheStop)
        assertEquals("the past stop", nothing, phone.ringing)
        phone.check("7:32", newStop)
        assertEquals(listOf("B101 entered Corner zone"), phone.ringing)
    }

    /** No zone is around the new stop yet: the run list says that no alarm will ring. */
    @Test
    fun aNewConfigurationWithoutAZoneHasNoAlarm() {
        theStopMoves(home)
        answer("New configuration")
        screen.tap("No alarm: set a main zone ›")
        screen.onNodeWithText("None: no alarm for this run.").performScrollTo()
        phone.check("7:30", atTheStop)
        phone.check("7:32", newStop)
        assertEquals(nothing, phone.ringing)
    }

    @After
    fun close() {
        app?.close()
    }

    /** Watching starts, and the day's rescan finds the new stop. */
    private fun theStopMoves(vararg zones: Zone) {
        phone.prepare(listOf(run), zones.toList())
        phone.startsWithNewStop("7:03", StopRow("AM Pickup", "7:33 AM", "THAT ST & THE OTHER ST", "B101", newStop.first, newStop.second), onItsWay)
        assertEquals("THAT ST & THE OTHER ST", Session.runs.value.single().address)
    }

    private fun openSetup() {
        screen.tap("Pickup 7:33 AM")
        screen.tap("Run setup ›")
    }

    /** The parent opens the notification, taps [button], then goes back to the run list. */
    private fun answer(button: String) {
        app = ActivityScenario.launch(phone.opens("Bus schedule changed"))
        assertEquals("Changes", screen.page())
        screen.tap(button)
        assertEquals("Bus runs", screen.tap("Back"))
    }
}
