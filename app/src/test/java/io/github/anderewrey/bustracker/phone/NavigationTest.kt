// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.app.Application
import android.content.Intent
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.security.Security
import java.time.LocalDateTime

/**
 * From page to page in the whole app, tapped like a user would (Artboard 0.1 of `docs/ux`). A page
 * is named by the title the user reads on top of it. The maps stay empty.
 */
@RunWith(RobolectricTestRunner::class)
class NavigationTest {
    @get:Rule
    val screen = createEmptyComposeRule()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private lateinit var phone: ActivityScenario<MainActivity>

    private val am = Run("B101 AM", "B101", "AM Pickup", "7:33 AM", "123 THIS ST", 44.7379, -63.3051, emptyList(), school = "Sample School", mainZone = "home")
    private val pm = am.copy(key = "B101 PM", stopType = "PM Dropoff", time = "2:39 PM", address = "THIS ST & THAT ST")
    private val stopMoved = RunChange("1", LocalDateTime.of(2026, 11, 16, 7, 3), am.copy(address = "125 THIS ST"), am, setOf(ChangeKind.STOP))

    private val list = "Bus runs"
    private val pickupMap = "B101 AM"
    private val pickupSetup = "B101 · Pickup 7:33 AM"
    private val dropoffMap = "B101 PM"
    private val dropoffSetup = "B101 · Dropoff 2:39 PM"
    private val overview = "Schools, runs and zones"

    @Before
    fun loggedIn() {
        Security.addProvider(PasswordSafe())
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
        Security.removeProvider(PasswordSafe.NAME)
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

    /** Opened from the BusPlanner page, the changes come back to it; from anywhere else, to the run list. */
    @Test
    fun theChangesOpenFromEveryPageThatMentionsThem() {
        Store(app).changes = listOf(stopMoved)
        open()
        tap("BusPlanner ›")
        bothBacks("See changes ›", "Changes", to = "BusPlanner")
        phoneBack()
        tap("Schools & zones ›")
        assertEquals("Changes", tap("choose a configuration ›"))
        assertEquals(list, phoneBack())
        tap("Pickup 7:33 AM")
        tap("Run setup ›")
        assertEquals("Changes", tap("choose a configuration ›"))
        assertEquals(list, phoneBack())
    }

    @Test
    fun aNotificationOpensTheAppOnItsPage() {
        assertEquals(pickupMap, open(runNotification))
        assertEquals(list, phoneBack())
        phone.close()
        assertEquals("Changes", open(changesNotification))
        assertEquals(list, phoneBack())
    }

    /** The app is already open, on a page of the runs. */
    @Test
    fun aNotificationReplacesTheRunListAndTheMaps() {
        open()
        assertEquals(pickupMap, openNotification(runNotification))
        phoneBack()
        tap("Dropoff 2:39 PM")
        assertEquals(pickupMap, openNotification(runNotification))
        phoneBack()
        tap("Dropoff 2:39 PM")
        tap("Run setup ›")
        assertEquals(pickupMap, openNotification(runNotification))
        assertEquals("Changes", openNotification(changesNotification))
        phoneBack()
        tap("BusPlanner ›")
        assertEquals(pickupMap, openNotification(runNotification))
    }

    /** Known gap: these pages stay in front, and the notification's page waits behind them. */
    @Test
    fun aNotificationStaysBehindTheOtherPages() {
        open()
        val paths = listOf(
            listOf("Settings ›"),
            listOf("Settings ›", "Debug"),
            listOf("Schools & zones ›"),
            listOf("Schools & zones ›", "Sample School ›"),
            listOf("Automatic start ›"),
        )
        for (links in paths) for ((notification, itsPage) in listOf(runNotification to pickupMap, changesNotification to "Changes")) {
            val page = links.map { tap(it) }.last()
            assertEquals(page, openNotification(notification))
            repeat(links.size - 1) { phoneBack() }
            assertEquals("behind $page", itsPage, phoneBack())
            assertEquals(list, phoneBack())
        }
    }

    /** Known gap: turning the phone starts the app's pages again from the run list. */
    @Test
    fun turningThePhoneGoesBackToTheRunList() {
        open()
        for (link in listOf("Settings ›", "Schools & zones ›", "Pickup 7:33 AM")) {
            tap(link)
            phone.recreate()
            assertEquals(list, page())
        }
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
