// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.app.Application
import android.location.Address
import android.location.Geocoder
import io.github.anderewrey.bustracker.data.AppSettings
import io.github.anderewrey.bustracker.net.StopRow
import io.github.anderewrey.bustracker.portal.FakePortal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.util.Locale

/** Whole mornings of B101 AM, planned at 7:33 and so watched from 7:03 to 8:03, from the automatic start to the end. */
@RunWith(RobolectricTestRunner::class)
class SchoolMorningTest {
    @get:Rule(order = 0)
    val portal = FakePortal()
    @get:Rule(order = 1)
    val phone = SchoolMorning(portal)

    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val run = morningRun()

    private val alarm = "B101 entered Home zone"
    private val tracking = "B101 AM"
    private val noVehicle = "B101: BusPlanner reports no vehicle"
    private val outage = "B101: no alarm while BusPlanner can't be read"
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
        phone.check("7:05", onItsWay)
        assertEquals(setOf(run.key), phone.watching)
        assertEquals("maybe a short cut", listOf(tracking), phone.shown)
        portal.down = false
        phone.check("7:20", onItsWay)
        phone.check("7:32", atTheStop)
        assertEquals(listOf(alarm), phone.ringing)
    }

    /** Down for the whole period: watching ends at its usual time, and the warning waits for the parent. */
    @Test
    fun busPlannerDownForTheWholePeriod() {
        portal.down = true
        phone.startsAt("7:03", onItsWay)
        phone.check("8:02", atTheStop)
        assertEquals(setOf(run.key), phone.watching)
        phone.check("8:04", pastTheStop)
        assertEquals(emptySet<String>(), phone.watching)
        assertEquals(listOf(outage), phone.shown)
        phone.tap("Got it", outage)
        assertEquals(nothing, phone.shown)
    }

    /** The parent answers the warning: it is over until the next outage. */
    @Test
    fun anOutageIsSaidUntilAcknowledged() {
        phone.startsAt("7:03", onItsWay)
        portal.down = true
        phone.check("7:10", onItsWay)
        phone.check("7:12", onItsWay)
        assertEquals(listOf(tracking), phone.shown)
        phone.check("7:13", onItsWay)
        assertEquals(setOf(tracking, outage), phone.shown.toSet())
        assertEquals(
            "No bus position since 7:10 AM (HTTP 503). Watch for the bus yourself; the app keeps trying.",
            phone.textOf(outage),
        )
        phone.clear(outage)
        phone.check("7:14", onItsWay)
        assertEquals("said again", setOf(tracking, outage), phone.shown.toSet())
        phone.tap("Got it", outage)
        phone.check("7:20", onItsWay)
        assertEquals("acknowledged", listOf(tracking), phone.shown)

        portal.down = false
        phone.check("7:21", onItsWay)
        portal.down = true
        phone.check("7:22", onItsWay)
        phone.check("7:25", onItsWay)
        assertEquals("another outage", setOf(tracking, outage), phone.shown.toSet())
        portal.down = false
        phone.check("7:32", atTheStop)
        assertEquals("the alarm says more", listOf(alarm), phone.shown)
    }

    /** The bus came: no alarm is expected any more. */
    @Test
    fun anOutageAfterTheAlarmIsNotSaid() {
        phone.startsAt("7:03", onItsWay)
        phone.check("7:32", atTheStop)
        phone.tap("Silence", alarm)
        portal.down = true
        phone.check("7:33", atTheStop)
        phone.check("7:40", atTheStop)
        assertEquals(listOf(tracking), phone.shown)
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
        phone.tap("Got it", refused)
        assertEquals(nothing, phone.shown)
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
        for (time in listOf("7:10", "7:11", "7:12")) phone.check(time, onItsWay)
        assertEquals(setOf(run.key), phone.watching)
        assertEquals(listOf(tracking), phone.shown)
        portal.unreachable = false
        phone.check("7:32", atTheStop)
        assertEquals(listOf(alarm), phone.ringing)
    }

    /** The phone is in airplane mode for a while. */
    @Test
    fun theAlarmRingsAfterTheAirplaneMode() {
        phone.startsAt("7:03", onItsWay)
        phone.online(false)
        phone.check("7:10", onItsWay)
        assertEquals("Waiting for network", phone.textOf(tracking))
        phone.online(true)
        phone.check("7:32", atTheStop)
        assertEquals(listOf(alarm), phone.ringing)
    }

    /** BusPlanner shows the same old position again and again: a new login may bring a live one. */
    @Test
    fun aStuckPositionLogsInAgain() {
        phone.startsAt("7:03", onItsWay)
        portal.stuckAt = portal.updated
        phone.check("7:10", onItsWay)
        assertEquals("not at the first doubt", 1, portal.logins)
        assertTrue(phone.textOf(tracking), phone.textOf(tracking)!!.endsWith(" min ago"))
        phone.check("7:11", onItsWay)
        assertEquals(2, portal.logins)
        phone.check("7:12", onItsWay)
        phone.check("7:13", onItsWay)
        assertEquals("not at every check", 2, portal.logins)
    }

    /** Turned off in Settings, a notice says nothing, but the delay still counts. */
    @Test
    fun aSilentNoticeStillMovesTheEnd() {
        AppSettings(app).busNotices = false
        phone.startsAt("7:03", onItsWay)
        portal.postNotice("B101", late15)
        phone.check("7:20", onItsWay)
        assertEquals(listOf(tracking), phone.shown)
        assertEquals("08:18", phone.watchingUntil(run))
    }

    /** The child changes bus: the daily rescan sees it as watching starts. */
    @Test
    fun aReplacedBusIsWatchedOnceTheAppIsOpened() {
        phone.startsWithNewStop("7:03", StopRow("AM Pickup", "7:33 AM", "123 THIS ST", "B102", 44.7379, -63.3051), onItsWay)
        phone.check("7:04", onItsWay)
        assertEquals("B101 no longer comes", emptySet<String>(), phone.watching)
        assertEquals(listOf("Bus schedule changed"), phone.shown)
        phone.opensAppAt("7:06", onItsWay)
        assertEquals(setOf("B102 AM"), phone.watching)
        phone.check("7:32", atTheStop)
        assertEquals(listOf("B102 entered Home zone"), phone.ringing)
    }

    /** The phone knows the streets: the nearest one is said, not the stop's own name. */
    @Test
    @Config(shadows = [StreetsOfThePhone::class])
    fun theStreetIsSaid() {
        phone.startsAt("7:03", onItsWay)
        phone.waitUntil("the street is found") { phone.textOf(tracking) == "930 m · This Street" }
        AppSettings(app).showDistance = false
        phone.check("7:10", onItsWay)
        assertEquals("This Street", phone.textOf(tracking))
    }

    /** The parent silenced the alarm too fast, and wants to hear it again. */
    @Test
    fun theBellOffThenOnRingsAgain() {
        phone.startsAt("7:03", onItsWay)
        phone.check("7:32", atTheStop)
        phone.tap("Silence", alarm)
        phone.check("7:33", atTheStop)
        assertEquals(nothing, phone.ringing)
        phone.tap("Stop watching", tracking)
        assertEquals(emptySet<String>(), phone.watching)
        phone.bellOn(run)
        phone.check("7:34", atTheStop)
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

/** What the phone answers when asked for the addresses around [onItsWay]: the bus stop, then two streets. */
@Implements(Geocoder::class)
class StreetsOfThePhone {
    private fun address(line: String, street: String?, lat: Double) = Address(Locale.CANADA).apply {
        setAddressLine(0, line)
        thoroughfare = street
        latitude = lat
        longitude = onItsWay.second
    }

    private val around = listOf(
        address("This St After That St, Porters Lake", null, onItsWay.first),
        address("9 That Street, Porters Lake", "That Street", onItsWay.first + 0.0009),
        address("250 This Street, Porters Lake", "This Street", onItsWay.first + 0.0001),
    )

    @Implementation
    fun getFromLocation(lat: Double, lon: Double, max: Int): List<Address> = around

    @Implementation(minSdk = 33)
    fun getFromLocation(lat: Double, lon: Double, max: Int, listener: Geocoder.GeocodeListener) = listener.onGeocode(around.toMutableList())

    companion object {
        @JvmStatic
        @Implementation
        fun isPresent() = true
    }
}
