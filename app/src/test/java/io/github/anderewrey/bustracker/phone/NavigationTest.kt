// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.anderewrey.bustracker.MainActivity
import io.github.anderewrey.bustracker.Session
import io.github.anderewrey.bustracker.data.AutoStart
import io.github.anderewrey.bustracker.data.ChangeKind
import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.data.RunChange
import io.github.anderewrey.bustracker.data.Store
import io.github.anderewrey.bustracker.data.Zone
import io.github.anderewrey.bustracker.data.ZoneStore
import io.github.anderewrey.bustracker.monitor.EXTRA_RUN
import io.github.anderewrey.bustracker.monitor.EXTRA_SCREEN
import io.github.anderewrey.bustracker.monitor.SCREEN_CHANGES
import io.github.anderewrey.bustracker.net.Student
import io.github.anderewrey.bustracker.data.ZoneRole
import io.github.anderewrey.bustracker.net.StopRow
import io.github.anderewrey.bustracker.portal.FakePortal
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.DayOfWeek
import java.time.LocalDateTime

/**
 * From page to page in the whole app, tapped like a user would (Artboard 0.1 of `docs/ux`). A page
 * is named by the title the user reads on top of it. The maps stay empty.
 */
@RunWith(RobolectricTestRunner::class)
class NavigationTest {
    @get:Rule
    val screen = createEmptyComposeRule()
    @get:Rule(order = 0)
    val portal = FakePortal()
    @get:Rule(order = 1)
    val morning = SchoolMorning(portal)
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private lateinit var phone: ActivityScenario<MainActivity>

    private val am = Run("B101 AM", "B101", "AM Pickup", "7:33 AM", "123 THIS ST", 44.7379, -63.3051, emptyList(), school = "Sample School", mainZone = "home")
    private val pm = am.copy(key = "B101 PM", stopType = "PM Dropoff", time = "2:39 PM", address = "THIS ST & THAT ST")
    private val stopMoved = RunChange("1", LocalDateTime.of(2026, 11, 16, 7, 3), am.copy(address = "125 THIS ST"), am, setOf(ChangeKind.STOP))

    private val list = "Bus runs"
    private val alarm = "B101 entered Home zone"
    private val pickupMap = "B101 AM"
    private val pickupSetup = "B101 · Pickup 7:33 AM"
    private val dropoffMap = "B101 PM"
    private val dropoffSetup = "B101 · Dropoff 2:39 PM"
    private val overview = "Schools, runs and zones"

    @Before
    fun loggedIn() {
        // What other tests left in memory.
        Session.logout(app)
        Session.setActive(emptySet())
        // Nothing answers there.
        Store(app).saveLogin("http://127.0.0.1:9", "parent@example.com", "password")
        Store(app).runs = listOf(am, pm)
        // No run starts by itself, whatever the time is.
        Store(app).autoStart = AutoStart(on = false)
        ZoneStore(app).zones = listOf(home)
    }

    @After
    fun close() {
        phone.close()
    }

    private fun intent(vararg extras: Pair<String, String>) = Intent(app, MainActivity::class.java).apply { extras.forEach { (name, value) -> putExtra(name, value) } }

    private val runNotification get() = intent(EXTRA_RUN to am.key)
    private val changesNotification get() = intent(EXTRA_SCREEN to SCREEN_CHANGES)

    /** Opens the app, from its icon or from a notification, and gives the page shown. */
    private fun open(intent: Intent = intent()): String {
        Session.init(app)
        phone = ActivityScenario.launch(intent)
        return page()
    }

    /** The title on top of the page shown. */
    private fun page(): String {
        screen.waitForIdle()
        val plainText = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text) and !hasClickAction() and !hasAnyAncestor(hasClickAction())
        return screen.onAllNodes(plainText, useUnmergedTree = true).onFirst().fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("")
    }

    /** Taps the first thing that says [text], and gives the page shown then. */
    private fun tap(text: String): String {
        val link = hasText(text, substring = true) and hasClickAction()
        val inAScroll = link and hasAnyAncestor(hasScrollAction())
        if (screen.onAllNodes(inAScroll).fetchSemanticsNodes().isNotEmpty()) screen.onAllNodes(inAScroll).onFirst().performScrollTo()
        screen.onAllNodes(link).onFirst().performClick()
        return page()
    }

    /** The phone's own Back, a button or a swipe. */
    private fun phoneBack(): String {
        phone.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        return page()
    }

    /** The user opens a notification while the app is on the screen, on the page it was left on. */
    private fun openNotification(intent: Intent): String {
        phone.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, intent) }
        return page()
    }

    /** The page's own Back, then the phone's, both lead to [to]. */
    private fun bothBacks(link: String, page: String, to: String, own: String = "Back") {
        assertEquals(page, tap(link))
        assertEquals("$own of $page", to, tap(own))
        assertEquals(page, tap(link))
        assertEquals("the phone's Back on $page", to, phoneBack())
    }

    @Test
    fun whatTheRunListOpensComesBackToIt() {
        Store(app).changes = listOf(stopMoved)
        assertEquals(list, open())
        bothBacks("BusPlanner ›", "BusPlanner", to = list)
        bothBacks("Schools & zones ›", overview, to = list)
        bothBacks("Settings ›", "Settings", to = list)
        bothBacks("Automatic start ›", "Watching days", to = list)
        bothBacks("See changes", "Changes", to = list)
        bothBacks("Pickup 7:33 AM", pickupMap, to = list)
    }

    /** The pickup and the dropoff each have their own map and setup; Back goes one step at a time. */
    @Test
    fun eachRunOpensItsOwnMapThenItsOwnSetup() {
        open()
        assertEquals(pickupMap, tap("Pickup 7:33 AM"))
        bothBacks("Run setup ›", pickupSetup, to = pickupMap)
        assertEquals(list, phoneBack())
        assertEquals(dropoffMap, tap("Dropoff 2:39 PM"))
        bothBacks("Run setup ›", dropoffSetup, to = dropoffMap)
        assertEquals(list, phoneBack())
    }

    /** A run's setup opened from there goes back there, not to its map. */
    @Test
    fun whatSchoolsAndZonesOpensComesBackToIt() {
        open()
        tap("Schools & zones ›")
        bothBacks("Pickup 7:33 AM", pickupSetup, to = overview)
        bothBacks("Dropoff 2:39 PM", dropoffSetup, to = overview)
        bothBacks("Sample School ›", "Sample School", to = overview)
        bothBacks("Home zone ›", "Zone · Home zone", to = overview, own = "Cancel")
        bothBacks("Draw new zone", "New zone", to = overview, own = "Cancel")
    }

    @Test
    fun aZoneOpenedFromARunsSetupComesBackToIt() {
        open()
        tap("Pickup 7:33 AM")
        tap("Run setup ›")
        bothBacks("Edit", "Main zone · Home zone", to = pickupSetup, own = "Cancel")
        bothBacks("Draw new", "New main zone · B101 AM", to = pickupSetup, own = "Cancel")
    }

    @Test
    fun debugComesBackToSettings() {
        open()
        tap("Settings ›")
        bothBacks("Debug", "Debug", to = "Settings")
    }

    @Test
    fun theChangesOpenFromEveryPageThatMentionsThem() {
        Store(app).changes = listOf(stopMoved)
        open()
        tap("BusPlanner ›")
        bothBacks("See changes ›", "Changes", to = "BusPlanner")
        phoneBack()
        tap("Schools & zones ›")
        bothBacks("choose a configuration ›", "Changes", to = overview)
        phoneBack()
        tap("Pickup 7:33 AM")
        tap("Run setup ›")
        bothBacks("choose a configuration ›", "Changes", to = pickupSetup)
    }

    @Test
    fun aNotificationOpensTheAppOnItsPage() {
        assertEquals(pickupMap, open(runNotification))
        assertEquals(list, phoneBack())
        phone.close()
        assertEquals("Changes", open(changesNotification))
        assertEquals(list, phoneBack())
    }

    /** The app is already open, wherever the user left it; Back then leads to the run list. */
    @Test
    fun aNotificationReplacesThePageLeftOpen() {
        Store(app).changes = listOf(stopMoved)
        open()
        val paths = listOf(
            emptyList(),
            listOf("Pickup 7:33 AM", "Run setup ›"),
            listOf("Dropoff 2:39 PM"),
            listOf("Dropoff 2:39 PM", "Run setup ›", "Edit"),
            listOf("See changes"),
            listOf("BusPlanner ›"),
            listOf("Settings ›"),
            listOf("Settings ›", "Debug"),
            listOf("Schools & zones ›"),
            listOf("Schools & zones ›", "Sample School ›"),
            listOf("Schools & zones ›", "Draw new zone"),
            listOf("Automatic start ›"),
        )
        for (links in paths) for ((notification, itsPage) in listOf(runNotification to pickupMap, changesNotification to "Changes")) {
            links.forEach { tap(it) }
            assertEquals("from $links", itsPage, openNotification(notification))
            assertEquals("Back, from $links", list, phoneBack())
        }
    }

    /** The night before a day with a bus, watched from 7:03. */
    private fun aSchoolDay() {
        val run = am.copy(students = listOf(Student(FakePortal.CHILD)), days = DayOfWeek.entries.toSet(), headsUpZone = "ahead")
        val ahead = Zone("ahead", "That Street zone", ZoneRole.HEADS_UP, listOf(44.738 to -63.318, 44.740 to -63.318, 44.740 to -63.315, 44.738 to -63.315))
        Store(app).autoStart = AutoStart()
        morning.prepare(listOf(run), listOf(home, ahead))
    }

    /** The app was left on Settings: a tap on the real notification titled [title] opens [itsPage], then Back the run list. */
    private fun opensFromSettings(title: String, itsPage: String) {
        tap("Settings ›")
        assertEquals(title, itsPage, openNotification(morning.opens(title)))
        if (itsPage != list) assertEquals("Back, from $title", list, phoneBack())
    }

    @Test
    fun whatIsSaidOfTheBusOpensItsMap() {
        aSchoolDay()
        morning.startsAt("7:03", onItsWay)
        open()
        opensFromSettings("B101 AM", pickupMap)
        opensFromSettings("B101 entered That Street zone", pickupMap)
        portal.postNotice("B101", "Delayed 15 minutes from original time")
        morning.check("7:20", onItsWay)
        opensFromSettings("B101: Delayed 15 minutes from original time", "$pickupMap · delayed 15 minutes")
        morning.check("7:32", atTheStop)
        assertEquals(listOf(alarm), morning.ringing)
        opensFromSettings(alarm, "$pickupMap · delayed 15 minutes")
        morning.runService()
        assertEquals("answered", emptyList<String>(), morning.ringing)
    }

    /** The parent, who hears the alarm, opens the notice of the delay just above it. */
    @Test
    fun anotherNotificationOfTheRunAnswersItsAlarm() {
        aSchoolDay()
        morning.startsAt("7:03", onItsWay)
        portal.postNotice("B101", "Delayed 15 minutes from original time")
        morning.check("7:32", atTheStop)
        assertEquals(listOf(alarm), morning.ringing)
        open(morning.opens("B101: Delayed 15 minutes from original time"))
        morning.runService()
        assertEquals("answered", emptyList<String>(), morning.ringing)
    }

    /** The app is still open from yesterday's alarm when today's rings; then the phone goes from its dark theme to the light one. */
    @Test
    fun aScreenStartedAgainLeavesTheAlarmRinging() {
        aSchoolDay()
        open(runNotification)
        morning.startsAt("7:03", onItsWay)
        morning.check("7:32", atTheStop)
        assertEquals(listOf(alarm), morning.ringing)
        phone.recreate()
        morning.runService()
        assertEquals("still rings", listOf(alarm), morning.ringing)
    }

    /** A day off, for example. */
    @Test
    fun noVehicleOpensTheRunList() {
        aSchoolDay()
        morning.startsAt("7:03", null)
        open()
        opensFromSettings("B101: BusPlanner reports no vehicle", list)
    }

    /** Opening the app is enough: it starts watching. */
    @Test
    fun watchingNotStartedOpensTheRunList() {
        aSchoolDay()
        open()
        morning.startIsRefusedAt("7:03")
        opensFromSettings("B101 AM: watching didn't start", list)
    }

    @Test
    fun aNewScheduleOpensTheChanges() {
        aSchoolDay()
        Store(app).lastScan = null
        portal.stops = listOf(StopRow("AM Pickup", "7:40 AM", "123 THIS ST", "B101", 44.7379, -63.3051), StopRow("AM Dropoff", "7:51 AM", "Sample School", "B101", null, null))
        morning.startsAt("7:03", onItsWay)
        morning.waitUntil("the schedule is read again") { "Bus schedule changed" in morning.shown }
        open()
        opensFromSettings("Bus schedule changed", "Changes")
    }

    /** The user tries the alarm's sound in Settings, then taps its notification. */
    @Test
    fun aTestAlarmLeavesThePageOpen() {
        open()
        tap("Settings ›")
        assertEquals("Settings", openNotification(intent(EXTRA_RUN to "test")))
    }

    /** Android starts the screen again when the phone's theme or text size changes. */
    @Test
    fun aScreenStartedAgainShowsTheRunList() {
        open(changesNotification)
        phone.recreate()
        assertEquals(list, page())
        tap("Settings ›")
        phone.recreate()
        assertEquals(list, page())
    }

    /** Android closed the app in the background: a tap on the notification starts its screen again. */
    @Test
    fun aNotificationOpensItsPageInAScreenStartedAgain() {
        open()
        tap("Settings ›")
        val left = Bundle()
        phone.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(it, left) }
        phone.close()
        for ((notification, itsPage) in listOf(runNotification to pickupMap, changesNotification to "Changes")) {
            // As Android does: the notification comes before the screen shows.
            Robolectric.buildActivity(MainActivity::class.java, intent()).use { again ->
                again.create(left).start().restoreInstanceState(left).newIntent(notification).resume().visible()
                assertEquals(itsPage, page())
            }
        }
    }

    @Test
    fun aNotificationOpenedTwiceIsOnePage() {
        open(runNotification)
        assertEquals(pickupMap, openNotification(runNotification))
        assertEquals(list, phoneBack())
    }

    /** BusPlanner no longer has the run whose page is open. */
    @Test
    fun aRunThatDisappearsClosesItsPages() {
        open()
        tap("Pickup 7:33 AM")
        tap("Run setup ›")
        Store(app).runs = listOf(pm)
        Session.init(app)
        assertEquals(list, page())
    }

    /** Whatever was open before, only the login and Debug are left. */
    @Test
    fun loggingOutLeadsToTheLogin() {
        open()
        tap("BusPlanner ›")
        assertEquals("BusPlanner login", tap("Log out"))
        bothBacks("Debug", "Debug", to = "BusPlanner login")
        phone.recreate()
        assertEquals("BusPlanner login", page())
    }
}
