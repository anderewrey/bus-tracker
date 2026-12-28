// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.app.Application
import android.app.NotificationManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.anderewrey.bustracker.AppLog
import io.github.anderewrey.bustracker.DebugScreen
import io.github.anderewrey.bustracker.RunsScreen
import io.github.anderewrey.bustracker.Session
import io.github.anderewrey.bustracker.Updates
import io.github.anderewrey.bustracker.data.AppSettings
import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.data.Store
import io.github.anderewrey.bustracker.data.WORK_DAYS
import io.github.anderewrey.bustracker.data.Zone
import io.github.anderewrey.bustracker.data.ZoneRole
import io.github.anderewrey.bustracker.data.ZoneStore
import io.github.anderewrey.bustracker.net.LATEST_RELEASE_API
import io.github.anderewrey.bustracker.ui.RunScreen
import io.github.anderewrey.bustracker.ui.SettingsScreen
import io.github.anderewrey.bustracker.ui.WatchingDaysScreen
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.DayOfWeek.MONDAY
import java.time.LocalDate

/** The app's own screens on a simulated phone: what a tap shows and saves. Not the maps, which need a real display. */
@RunWith(RobolectricTestRunner::class)
class ScreensTest {
    @get:Rule
    val screen = createComposeRule()
    private val app: Application get() = RuntimeEnvironment.getApplication()

    private val am = Run("B101 AM", "B101", "AM Pickup", "7:33 AM", "123 THIS ST", 44.7379, -63.3051, emptyList())
    private val pm = am.copy(key = "B101 PM", stopType = "PM Dropoff", time = "2:39 PM")
    private val home = Zone("", "Home zone", ZoneRole.MAIN, listOf(44.7365 to -63.3065, 44.7393 to -63.3065, 44.7393 to -63.3028, 44.7365 to -63.3028))

    private fun save(vararg runs: Run) {
        Store(app).runs = runs.toList()
        Session.init(app)
    }

    /** What other tests left in memory. */
    @Before
    fun forget() {
        Session.logout(app)
        Session.setActive(emptySet())
    }

    /** The switch or box on the same line as [label]. */
    private fun switch(label: String) = screen.onNodeWithText(label).fetchSemanticsNode().boundsInRoot.center.y.let { y ->
        screen.onNode(isToggleable() and SemanticsMatcher("beside $label") { y in it.boundsInRoot.top..it.boundsInRoot.bottom })
    }

    @Test
    fun aDayIsRemovedFromEveryRunThenAddedBack() {
        save(am, pm)
        screen.setContent {
            val runs by Session.runs.collectAsState()
            WatchingDaysScreen(runs, onBack = {})
        }
        switch("Monday").performClick()
        screen.waitForIdle()
        assertEquals(listOf(WORK_DAYS - MONDAY, WORK_DAYS - MONDAY), Store(app).runs.map { it.days })
        switch("Monday").performClick()
        screen.waitForIdle()
        assertEquals(listOf(WORK_DAYS, WORK_DAYS), Store(app).runs.map { it.days })
    }

    /** A day only some runs have becomes a day of all of them. */
    @Test
    fun aMixedDayIsAddedToEveryRun() {
        save(am, pm.copy(days = WORK_DAYS - MONDAY))
        screen.setContent { WatchingDaysScreen(Session.runs.value, onBack = {}) }
        switch("Monday").performClick()
        screen.waitForIdle()
        assertEquals(listOf(WORK_DAYS, WORK_DAYS), Store(app).runs.map { it.days })
    }

    @Test
    fun settingsAreSaved() {
        screen.setContent { SettingsScreen(onBack = {}, onDebug = {}, onImported = {}) }
        for (label in listOf("\"No vehicle\" warning at watching start", "BusPlanner late or cancelled notices", "Quiet mode override", "Distance to the stop")) {
            screen.onNodeWithText(label).performScrollTo()
            switch(label).performClick()
            screen.waitForIdle()
        }
        val saved = AppSettings(app)
        assertEquals(listOf(false, false, true, false), listOf(saved.noVehicleWarning, saved.busNotices, saved.quietOverride, saved.showDistance))
    }

    @Test
    fun eachTestButtonPostsItsOwnAlert() {
        screen.setContent { SettingsScreen(onBack = {}, onDebug = {}, onImported = {}) }
        val manager = app.getSystemService(NotificationManager::class.java)
        val titles = (0..2).map { i ->
            manager.cancelAll()
            screen.onAllNodesWithText("Test alarm")[i].performScrollTo().performClick()
            screen.waitForIdle()
            manager.activeNotifications.single().notification.extras.getString("android.title")
        }
        assertEquals(
            listOf("Test: the bus entered the main zone", "Test: the bus entered the heads-up zone", "B101: Delayed 15 minutes from original time"),
            titles,
        )
    }

    /** Debug's button asks GitHub right away, even a second time the same day. The answer is in the log on the page. */
    @Test
    fun anUpdateCanBeCheckedByHand() {
        val github = MockWebServer().apply { start() }
        Updates.api = github.url("/").toString()
        AppLog.clearScreen()
        try {
            screen.setContent { DebugScreen(onBack = {}) }
            val answers = listOf(
                MockResponse(body = """{"tag_name":"build-${Int.MAX_VALUE}","name":"9.0"}""") to "9.0 is out",
                MockResponse(body = """{"tag_name":"build-0","name":"0.1"}""") to "up to date",
                MockResponse(code = 500) to "error HTTP 500",
            )
            for ((response, answer) in answers) {
                github.enqueue(response)
                screen.onNodeWithText("Check for update").performClick()
                screen.waitUntil(5_000) { screen.onAllNodesWithText("update check: $answer", substring = true).fetchSemanticsNodes().isNotEmpty() }
            }
        } finally {
            Updates.api = LATEST_RELEASE_API
            github.close()
        }
    }

    /** The heads-up zone can only be added once the run has a main zone. */
    @Test
    fun aHeadsUpZoneNeedsAMainZone() {
        save(am)
        screen.setContent {
            val runs by Session.runs.collectAsState()
            RunScreen(runs.single(), onBack = {}, onChanges = {})
        }
        val drawHeadsUp = screen.onAllNodesWithText("Draw new")[1]
        drawHeadsUp.assertIsNotEnabled()
        screen.onNodeWithText("Set a main zone first.").assertExists()

        Session.saveZone(app, am.key, home)
        screen.waitForIdle()
        drawHeadsUp.assertIsEnabled()
        screen.onNodeWithText("Set a main zone first.").assertDoesNotExist()
        assertFalse(Session.runs.value.single().mainZone.isNullOrEmpty())
    }

    private fun runsScreen(onOpenMap: (Run) -> Unit = {}) = screen.setContent {
        val runs by Session.runs.collectAsState()
        RunsScreen(runs, changes = 0, onShowChanges = {}, onOpenMap = onOpenMap, onSetup = {}, onWatchingDays = {}, onBusPlanner = {}, onOverview = {}, onSettings = {})
    }

    /** One card per bus, two buses on one screen; each run keeps its own stop, which may differ. */
    @Test
    fun theRunsOfABusShareItsCard() {
        ZoneStore(app).zones = listOf(home)
        val am = am.copy(mainZone = home.id)
        val pm = pm.copy(mainZone = home.id)
        save(am, am.copy(key = "B102 AM", bus = "B102", time = "7:48 AM"), pm.copy(address = "THIS ST & THAT ST"), pm.copy(key = "B102 PM", bus = "B102", time = "2:54 PM"))
        runsScreen()
        val shown = listOf("B101", "Pickup 7:33 AM", "123 THIS ST", "Dropoff 2:39 PM", "THIS ST & THAT ST", "B102", "Pickup 7:48 AM", "Dropoff 2:54 PM")
        val tops = shown.map { screen.onAllNodesWithText(it, useUnmergedTree = true)[0].fetchSemanticsNode().positionInRoot.y }
        assertEquals("from top to bottom", tops.sorted(), tops)
        screen.onAllNodesWithText("B101", useUnmergedTree = true).assertCountEquals(1)
        for (last in listOf("Dropoff 2:39 PM", "Dropoff 2:54 PM")) switch(last).assertIsDisplayed()
    }

    @Test
    fun aTapOnARunOpensItsMap() {
        save(am, pm)
        val opened = mutableListOf<Run>()
        runsScreen { opened += it }
        screen.onNodeWithText("Dropoff 2:39 PM").performClick()
        screen.onNodeWithText("Pickup 7:33 AM").performClick()
        assertEquals(listOf("B101 PM", "B101 AM"), opened.map { it.key })
    }

    /** One bell off leaves the other on, and opens no map. Without a main zone, only the one on says that nothing will ring. */
    @Test
    fun eachRunHasItsOwnBell() {
        save(am, pm)
        val opened = mutableListOf<Run>()
        runsScreen { opened += it }
        switch("Pickup 7:33 AM").assertIsOn().performClick()
        screen.waitForIdle()
        switch("Pickup 7:33 AM").assertIsOff()
        screen.onAllNodesWithText("No alarm: set a main zone ›").assertCountEquals(1)
        switch("Dropoff 2:39 PM").assertIsOn()
        assertEquals(setOf("B101 AM"), Session.choices.value.skipped.keys)
        switch("Dropoff 2:39 PM").performClick()
        switch("Pickup 7:33 AM").performClick()
        screen.waitForIdle()
        assertEquals(setOf("B101 PM"), Session.choices.value.skipped.keys)
        assertEquals(emptyList<Run>(), opened)
    }

    /** What is known of the bus shows under the run watched, not under the other. */
    @Test
    fun onlyTheWatchedRunShowsItsStatus() {
        save(am, pm.copy(days = emptySet()))
        Session.setActive(setOf(am.key))
        Session.setWatchEnd(am.key, LocalDate.now().atTime(8, 3))
        runsScreen()
        screen.onNodeWithText("Pickup 7:33 AM").assert(hasText("Watching until 8:03 AM".replace(' ', '\u00A0')))
        screen.onNodeWithText("Dropoff 2:39 PM").assert(hasText("No days set".replace(' ', '\u00A0')))
        switch("Dropoff 2:39 PM").assertIsNotEnabled()
        Session.setActive(emptySet())
        screen.waitForIdle()
        screen.onNodeWithText("Watching", substring = true).assertDoesNotExist()
    }
}
