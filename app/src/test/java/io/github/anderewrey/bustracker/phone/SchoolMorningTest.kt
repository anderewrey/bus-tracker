// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.data.SchoolFix
import io.github.anderewrey.bustracker.data.Zone
import io.github.anderewrey.bustracker.data.ZoneRole
import io.github.anderewrey.bustracker.net.Student
import io.github.anderewrey.bustracker.portal.FakePortal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek

/** Whole mornings of B101 AM, planned at 7:33 and so watched from 7:03 to 8:03, from the automatic start to the end. */
@RunWith(RobolectricTestRunner::class)
class SchoolMorningTest {
    @get:Rule(order = 0)
    val portal = FakePortal()
    @get:Rule(order = 1)
    val phone = SchoolMorning(portal)

    // Every day: the tests also run on weekends.
    private val run = Run(
        "B101 AM", "B101", "AM Pickup", "7:33 AM", "123 THIS ST", 44.7379, -63.3051, listOf(Student("child")),
        mainZone = "home", school = "Sample School", days = DayOfWeek.entries.toSet(),
    )
    private val home = Zone("home", "Home zone", ZoneRole.MAIN, listOf(44.7365 to -63.3065, 44.7393 to -63.3065, 44.7393 to -63.3028, 44.7365 to -63.3028))

    private val onItsWay = 44.7388 to -63.3168
    private val atTheStop = 44.7384 to -63.3055
    private val pastTheStop = 44.7420 to -63.3010
    private val atSchool = 44.7440 to -63.2990

    private val alarm = "B101 entered Home zone"
    private val tracking = "B101 AM"
    private val late15 = "Delayed 15 minutes from original time"
    private val late30 = "Delayed 30 minutes from original time"

    @Before
    fun theEveningBefore() = phone.prepare(run, listOf(home), SchoolFix("Sample School", atSchool.first, atSchool.second))

    @Test
    fun aNormalMorning() {
        assertEquals("today 07:03", phone.nextStart)
        phone.startsAt("7:03", onItsWay)
        assertEquals(listOf(tracking), phone.shown)
        assertEquals("tomorrow 07:03", phone.nextStart)

        phone.check("7:32", atTheStop)
        assertEquals(alarm, phone.ringing)
        phone.tap("Silence")
        assertEquals(listOf(tracking), phone.shown)
        phone.check("7:33", atTheStop)
        assertNull("silenced for good", phone.ringing)

        phone.check("7:35", pastTheStop)
        for (time in listOf("7:45", "7:46", "7:47")) {
            assertTrue(phone.watching)
            phone.check(time, atSchool)
        }
        assertFalse(phone.watching)
        assertEquals(emptyList<String>(), phone.shown)
    }

    /** The phone is in another room. */
    @Test
    fun nobodyAnswersTheAlarm() {
        phone.startsAt("7:03", onItsWay)
        phone.check("7:32", atTheStop)
        phone.check("7:33", atTheStop)
        assertEquals("still ringing", alarm, phone.ringing)
        phone.check("7:35", pastTheStop)
        assertEquals(listOf(tracking), phone.shown)
        assertNull(phone.ringing)
        phone.check("8:04", pastTheStop)
        assertFalse(phone.watching)
        assertEquals(emptyList<String>(), phone.shown)
    }

    @Test
    fun theAlarmRingsThoughBusPlannerDroppedTheLogin() {
        phone.startsAt("7:03", onItsWay)
        portal.dropSession()
        phone.check("7:32", atTheStop)
        assertEquals(alarm, phone.ringing)
        assertEquals(2, portal.logins)
    }

    /** The notice moves the end of watching, so the alarm still rings after the usual end. */
    @Test
    fun aLateBusMovesTheEndOfWatching() {
        phone.startsAt("7:03", onItsWay)
        assertEquals("08:03", phone.watchingUntil)
        portal.postNotice("B101", late15)
        portal.postNotice("B102", late30)
        phone.check("7:20", onItsWay)
        assertEquals(setOf(tracking, "B101: $late15"), phone.shown.toSet())
        assertNull("a notice sounds once", phone.ringing)
        assertEquals("08:18", phone.watchingUntil)
        phone.clear("B101: $late15")
        phone.check("7:21", onItsWay)
        assertEquals("the same notice doesn't come back", listOf(tracking), phone.shown)

        phone.check("8:10", atTheStop)
        assertEquals(alarm, phone.ringing)
        phone.check("8:17", pastTheStop)
        assertTrue(phone.watching)
        phone.check("8:19", pastTheStop)
        assertFalse(phone.watching)
    }

    /** Both notices count from the planned time: 30 minutes in all, not 45. */
    @Test
    fun aSecondNoticeMovesTheEndAgain() {
        phone.startsAt("7:03", onItsWay)
        portal.postNotice("B101", late15)
        phone.check("7:36", onItsWay)
        assertEquals("08:18", phone.watchingUntil)
        portal.postNotice("B101", late30)
        phone.check("8:02", onItsWay)
        assertEquals("08:33", phone.watchingUntil)
        assertEquals("the new notice takes the old one's place", setOf(tracking, "B101: $late30"), phone.shown.toSet())

        phone.check("8:25", atTheStop)
        assertEquals(alarm, phone.ringing)
        phone.check("8:32", pastTheStop)
        assertTrue(phone.watching)
        phone.check("8:34", pastTheStop)
        assertFalse(phone.watching)
    }

    @Test
    fun stoppedByTheUser() {
        phone.startsAt("7:03", onItsWay)
        phone.tap("Stop watching")
        assertFalse(phone.watching)
        assertEquals(emptyList<String>(), phone.shown)
        assertEquals("tomorrow 07:03", phone.nextStart)
        phone.openApp()
        assertFalse("opening the app doesn't start it again", phone.watching)
    }
}
