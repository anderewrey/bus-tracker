// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import io.github.anderewrey.bustracker.MainActivity
import io.github.anderewrey.bustracker.Session
import io.github.anderewrey.bustracker.data.AutoStart
import io.github.anderewrey.bustracker.data.MONITOR_MINUTES
import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.data.Store
import io.github.anderewrey.bustracker.data.WORK_DAYS
import io.github.anderewrey.bustracker.monitor.Scheduler
import io.github.anderewrey.bustracker.net.StopRow
import io.github.anderewrey.bustracker.portal.FakePortal
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.DayOfWeek

/** A new parent: from the app just installed to the first alarm. */
@RunWith(RobolectricTestRunner::class)
class FirstDayTest {
    @get:Rule
    val screen = createEmptyComposeRule()
    @get:Rule(order = 0)
    val portal = FakePortal(https = true)
    @get:Rule(order = 1)
    val phone = SchoolMorning(portal)
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private lateinit var app: ActivityScenario<MainActivity>

    private val noAlarm = "No alarm: set a main zone ›"

    @Before
    fun install() {
        portal.stops = schoolDay("B101")
        phone.justInstalled()
        app = ActivityScenario.launch(MainActivity::class.java)
        assertEquals("BusPlanner login", screen.page())
    }

    @After
    fun close() = app.close()

    @Test
    fun theFirstLoginShowsTheRuns() {
        logIn()
        for (text in listOf("Pickup 7:33 AM", "Dropoff 2:39 PM")) screen.onNodeWithText(text, substring = true).assertExists()
        screen.onAllNodesWithText(noAlarm).assertCountEquals(2)
        screen.onNodeWithText("Bus schedule changed", substring = true).assertDoesNotExist()
    }

    /** One zone does for both runs: they have the same stop. */
    @Test
    fun theFirstZoneBringsTheFirstAlarm() {
        logIn()
        assertEquals("B101 · Pickup 7:33 AM", screen.tap(noAlarm))
        // Drawing it needs a real display: this is what the editor's Save does.
        Session.saveZone(context, "B101 AM", home)
        screen.tap("Back")
        screen.onAllNodesWithText(noAlarm).assertCountEquals(0)

        // The tests also run on weekends.
        Session.setDays(context, "B101 AM", DayOfWeek.entries.toSet())
        assertEquals("today 07:03", phone.nextStart)
        phone.startsAt("7:03", onItsWay)
        phone.check("7:32", atTheStop)
        assertEquals(listOf("B101 entered Home zone"), phone.ringing)
    }

    @Test
    fun aWrongPasswordCanBeTypedAgain() {
        type("not it")
        screen.waitFor(phone, "BusPlanner did not accept the login")
        assertFalse(Store(context).hasLogin)
        logIn()
        assertEquals(1, portal.logins)
    }

    /** The parent's own days, minutes and zone wait for the next login, and nothing watches until then. */
    @Test
    fun aNewPasswordKeepsTheRunsSettings() {
        val set = setUpThenLogOut()
        assertEquals(null, phone.nextStart)
        // Android stops the app, then starts it again.
        Session.init(context)
        Scheduler.reschedule(context)
        assertEquals(emptyList<Run>() to null, Session.runs.value to phone.nextStart)

        portal.password = "a new one"
        type(FakePortal.PASSWORD)
        screen.waitFor(phone, "BusPlanner did not accept the login")
        logIn("a new one", FakePortal.USER.uppercase())
        assertEquals(set, Session.runs.value.first { it.key == "B101 AM" })
        assertFalse(Session.autoStart.value.on)
        Session.setAutoStart(context, AutoStart())
        assertEquals("today 06:53", phone.nextStart)
    }

    /** The refused login stopped the period under way. */
    @Test
    fun aNewLoginGoesOnWatching() {
        logIn()
        Session.saveZone(context, "B101 AM", home)
        Session.setDays(context, "B101 AM", DayOfWeek.entries.toSet())
        portal.passwordChanged = true
        portal.dropSession()
        phone.startsAt("7:03", onItsWay)
        assertEquals(emptySet<String>(), phone.watching)
        screen.tap("BusPlanner ›")
        screen.tap("Log out")
        portal.passwordChanged = false
        portal.pagesDown = true
        type(FakePortal.PASSWORD)
        screen.waitFor(phone, "The bus isn't watched: log in again.")
        assertEquals(listOf("Watching stopped: BusPlanner login refused"), phone.shown)
        portal.pagesDown = false
        logIn()
        phone.runService()
        phone.check("7:10", onItsWay)
        assertEquals(setOf("B101 AM"), phone.watching)
        assertEquals("the refused login is over", listOf("B101 AM"), phone.shown)
    }

    @Test
    fun anotherEmailStartsWithNewRuns() {
        setUpThenLogOut()
        portal.user = "other@example.com"
        logIn(email = "other@example.com")
        val run = Session.runs.value.first { it.key == "B101 AM" }
        assertEquals(WORK_DAYS to MONITOR_MINUTES, run.days to run.before)
        assertEquals("other@example.com", Store(context).email)
        assertEquals(true, Session.autoStart.value.on)
    }

    /** The morning run as the parent set it, before logging out from the BusPlanner page. */
    private fun setUpThenLogOut(): Run {
        logIn()
        Session.saveZone(context, "B101 AM", home)
        Session.setDays(context, "B101 AM", DayOfWeek.entries.toSet())
        Session.setPeriodMinutes(context, "B101 AM", 40, 20)
        assertEquals("today 06:53", phone.nextStart)
        Session.setAutoStart(context, AutoStart(on = false))
        val set = Session.runs.value.first { it.key == "B101 AM" }
        screen.tap("BusPlanner ›")
        assertEquals("BusPlanner login", screen.tap("Log out"))
        return set
    }

    /** The password would travel unencrypted. */
    @Test
    fun anHttpAddressIsRefused() {
        type(FakePortal.PASSWORD, portal.client.base.replace("https", "http"))
        screen.onNodeWithText("https", substring = true).assertExists()
        assertFalse(Store(context).hasLogin)
        logIn()
    }

    /** It isn't the parent's fault: the password isn't blamed. */
    @Test
    fun busPlannerDownAtTheFirstLogin() {
        portal.down = true
        type(FakePortal.PASSWORD)
        screen.waitFor(phone, "BusPlanner isn't answering (HTTP 503)")
        portal.down = false
        logIn()
    }

    @Test
    fun twoChildrenOnOneBusShareItsRuns() {
        portal.buses = mapOf("older" to null, "younger" to null)
        logIn()
        val both = listOf("older", "younger")
        assertEquals(mapOf("B101 AM" to both, "B101 PM" to both), Session.runs.value.associate { it.key to it.students.map { child -> child.guid } })
        screen.onAllNodesWithText("Pickup", substring = true).assertCountEquals(1)
    }

    @Test
    fun twoChildrenOnTwoBusesHaveTwoCards() {
        portal.buses = mapOf("older" to null, "younger" to null)
        portal.stopsOf["younger"] = schoolDay("B102")
        logIn()
        for (bus in listOf("B101", "B102")) screen.onNodeWithText(bus).assertExists()
        assertEquals(
            mapOf("B101 AM" to "older", "B101 PM" to "older", "B102 AM" to "younger", "B102 PM" to "younger"),
            Session.runs.value.associate { it.key to it.students.single().guid },
        )
    }

    /** A child's stops, there and back. */
    private fun schoolDay(bus: String) = morningStops(bus) + listOf(
        StopRow("PM Pickup", "2:20 PM", "Sample School", bus, null, null),
        StopRow("PM Dropoff", "2:39 PM", "123 THIS ST", bus, 44.7379, -63.3051),
    )

    /** The parent fills the login screen, then taps its button. */
    private fun type(password: String, address: String = portal.client.base, email: String = FakePortal.USER) {
        screen.onNodeWithText("Portal address").performTextReplacement(address)
        screen.onNodeWithText("Email").performTextReplacement(email)
        screen.onNodeWithText("Password").performTextReplacement(password)
        screen.tap("Log in")
    }

    private fun logIn(password: String = FakePortal.PASSWORD, email: String = FakePortal.USER) {
        type(password, email = email)
        phone.waitUntil("the runs are shown") { screen.page() == "Bus runs" }
    }
}
