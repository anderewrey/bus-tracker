// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import io.github.anderewrey.bustracker.portal.FakePortal
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Whole mornings of B101 AM, planned at 7:33 and so watched from 7:03 to 8:03, from the automatic start to the end. */
@RunWith(RobolectricTestRunner::class)
class SchoolMorningTest {
    @get:Rule(order = 0)
    val portal = FakePortal()
    @get:Rule(order = 1)
    val phone = SchoolMorning(portal)

    private val run = morningRun()

    private val alarm = "B101 entered Home zone"
    private val tracking = "B101 AM"
    private val noVehicle = "B101: BusPlanner reports no vehicle"
    private val refused = "Watching stopped: BusPlanner login refused"
    private val nothing = emptyList<String>()
    private val late15 = "Delayed 15 minutes from original time"
    private val late30 = "Delayed 30 minutes from original time"

    @Before
    fun theEveningBefore() = phone.prepare(listOf(run), listOf(home))

    @Test
    fun aNormalMorning() {
        assertEquals("today 07:03", phone.nextStart)
        phone.startsAt("7:03", onItsWay)
        assertEquals(listOf(tracking), phone.shown)
        assertEquals("tomorrow 07:03", phone.nextStart)

        phone.check("7:32", atTheStop)
        assertEquals(listOf(alarm), phone.ringing)
        phone.tap("Silence", alarm)
        assertEquals(listOf(tracking), phone.shown)
        phone.check("7:33", atTheStop)
        assertEquals("silenced for good", nothing, phone.ringing)

        phone.check("7:35", pastTheStop)
        for (time in listOf("7:45", "7:46", "7:47")) {
            assertEquals(setOf(run.key), phone.watching)
            phone.check(time, atSchool)
        }
        assertEquals(emptySet<String>(), phone.watching)
        assertEquals(nothing, phone.shown)
    }

    /** The phone is in another room. */
    @Test
    fun nobodyAnswersTheAlarm() {
        phone.startsAt("7:03", onItsWay)
        phone.check("7:32", atTheStop)
        phone.check("7:33", atTheStop)
        assertEquals("still ringing", listOf(alarm), phone.ringing)
        phone.check("7:35", pastTheStop)
        assertEquals(listOf(tracking), phone.shown)
        assertEquals(nothing, phone.ringing)
        phone.check("8:04", pastTheStop)
        assertEquals(emptySet<String>(), phone.watching)
        assertEquals(nothing, phone.shown)
    }

    @Test
    fun theAlarmRingsThoughBusPlannerDroppedTheLogin() {
        phone.startsAt("7:03", onItsWay)
        portal.dropSession()
        phone.check("7:32", atTheStop)
        assertEquals(listOf(alarm), phone.ringing)
        assertEquals(2, portal.logins)
    }

    /** BusPlanner is down when watching starts, and back before the bus comes. */
    @Test
    fun theAlarmRingsThoughBusPlannerWasDownAtTheStart() {
        portal.down = true
        phone.startsAt("7:03", onItsWay)
        phone.check("7:10", onItsWay)
        assertEquals(setOf(run.key), phone.watching)
        assertEquals("nothing to do for the parent", listOf(tracking), phone.shown)
        portal.down = false
        phone.check("7:20", onItsWay)
        phone.check("7:32", atTheStop)
        assertEquals(listOf(alarm), phone.ringing)
    }

    /** Down for the whole period: watching ends at its usual time. */
    @Test
    fun busPlannerDownForTheWholePeriod() {
        portal.down = true
        phone.startsAt("7:03", onItsWay)
        phone.check("8:02", atTheStop)
        assertEquals(setOf(run.key), phone.watching)
        phone.check("8:04", pastTheStop)
        assertEquals(emptySet<String>(), phone.watching)
        assertEquals(nothing, phone.shown)
    }

    /** The parent changed the password on BusPlanner's site the evening before. */
    @Test
    fun aRefusedPasswordIsSaid() {
        portal.passwordChanged = true
        phone.startsAt("7:03", onItsWay)
        assertEquals(emptySet<String>(), phone.watching)
        assertEquals(listOf(refused), phone.shown)
        assertEquals("not tried again and again", 1, portal.refusals)
        assertEquals("tomorrow 07:03", phone.nextStart)
    }

    /** The parent changes the password while the bus is on its way, and BusPlanner drops the login. */
    @Test
    fun aPasswordRefusedWhileWatchingIsSaid() {
        phone.startsAt("7:03", onItsWay)
        portal.passwordChanged = true
        portal.dropSession()
        phone.check("7:20", onItsWay)
        assertEquals(emptySet<String>(), phone.watching)
        assertEquals(listOf(refused), phone.shown)
        assertEquals(1, portal.refusals)
    }

    /** The phone loses the network for a few checks, then finds it again before the bus comes. */
    @Test
    fun theAlarmRingsAfterANetworkCut() {
        phone.startsAt("7:03", onItsWay)
        portal.unreachable = true
        for (time in listOf("7:10", "7:11", "7:12", "7:13")) phone.check(time, onItsWay)
        assertEquals(setOf(run.key), phone.watching)
        assertEquals(listOf(tracking), phone.shown)
        portal.unreachable = false
        phone.check("7:32", atTheStop)
        assertEquals(listOf(alarm), phone.ringing)
    }

    /** Clear all, for example. */
    @Test
    fun theTrackingLineComesBackWhenCleared() {
        phone.startsAt("7:03", onItsWay)
        phone.clear(tracking)
        assertEquals(listOf(tracking), phone.shown)
        assertEquals(setOf(run.key), phone.watching)
    }

    /** The notice moves the end of watching, so the alarm still rings after the usual end. */
    @Test
    fun aLateBusMovesTheEndOfWatching() {
        phone.startsAt("7:03", onItsWay)
        assertEquals("08:03", phone.watchingUntil(run))
        portal.postNotice("B101", late15)
        portal.postNotice("B102", late30)
        phone.check("7:20", onItsWay)
        assertEquals(setOf(tracking, "B101: $late15"), phone.shown.toSet())
        assertEquals("a notice sounds once", nothing, phone.ringing)
        assertEquals("08:18", phone.watchingUntil(run))
        phone.clear("B101: $late15")
        phone.check("7:21", onItsWay)
        assertEquals("the same notice doesn't come back", listOf(tracking), phone.shown)

        phone.check("8:10", atTheStop)
        assertEquals(listOf(alarm), phone.ringing)
        phone.check("8:17", pastTheStop)
        assertEquals(setOf(run.key), phone.watching)
        phone.check("8:19", pastTheStop)
        assertEquals(emptySet<String>(), phone.watching)
    }

    /** Both notices count from the planned time: 30 minutes in all, not 45. */
    @Test
    fun aSecondNoticeMovesTheEndAgain() {
        phone.startsAt("7:03", onItsWay)
        portal.postNotice("B101", late15)
        phone.check("7:36", onItsWay)
        assertEquals("08:18", phone.watchingUntil(run))
        portal.postNotice("B101", late30)
        phone.check("8:02", onItsWay)
        assertEquals("08:33", phone.watchingUntil(run))
        assertEquals("the new notice takes the old one's place", setOf(tracking, "B101: $late30"), phone.shown.toSet())

        phone.check("8:25", atTheStop)
        assertEquals(listOf(alarm), phone.ringing)
        phone.check("8:32", pastTheStop)
        assertEquals(setOf(run.key), phone.watching)
        phone.check("8:34", pastTheStop)
        assertEquals(emptySet<String>(), phone.watching)
    }

    @Test
    fun stoppedByTheUser() {
        phone.startsAt("7:03", onItsWay)
        phone.tap("Stop watching", tracking)
        assertEquals(emptySet<String>(), phone.watching)
        assertEquals(nothing, phone.shown)
        assertEquals("tomorrow 07:03", phone.nextStart)
        phone.openApp()
        assertEquals("opening the app doesn't start it again", emptySet<String>(), phone.watching)
    }

    /** The battery was empty: the phone starts again at 7:15, and the parent then opens the app. */
    @Test
    fun openedAfterThePhoneWasOffAtTheStart() {
        phone.turnedOnAt("7:15")
        assertEquals("not by itself", emptySet<String>(), phone.watching)
        phone.opensAppAt("7:16", onItsWay)
        assertEquals(setOf(run.key), phone.watching)
        assertEquals("08:03", phone.watchingUntil(run))
        phone.check("7:32", atTheStop)
        assertEquals(listOf(alarm), phone.ringing)
    }

    @Test
    fun aPhoneOffAtTheStartIsReadyForTheNextDay() {
        phone.turnedOnAt("7:15")
        assertEquals("tomorrow 07:03", phone.nextStart)
        assertEquals(nothing, phone.shown)
    }

    /** The driver turns the bus's device on late. */
    @Test
    fun theVehicleAppearsLater() {
        phone.startsAt("7:03", null)
        assertEquals(setOf(tracking, noVehicle), phone.shown.toSet())
        phone.check("7:20", onItsWay)
        phone.check("7:32", atTheStop)
        assertEquals(listOf(alarm), phone.ringing)
    }

    /** A day off that the parent didn't tell the app. */
    @Test
    fun noVehicleOfTheWholePeriod() {
        phone.startsAt("7:03", null)
        phone.clear(noVehicle)
        for (time in listOf("7:04", "7:33", "8:02")) {
            phone.check(time, null)
            assertEquals("said once, $time", listOf(tracking), phone.shown)
        }
        phone.check("8:04", null)
        assertEquals(emptySet<String>(), phone.watching)
        assertEquals(nothing, phone.shown)
    }
}
