// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.app.Application
import android.app.NotificationManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.anderewrey.bustracker.Session
import io.github.anderewrey.bustracker.data.AppSettings
import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.data.Store
import io.github.anderewrey.bustracker.data.WORK_DAYS
import io.github.anderewrey.bustracker.data.Zone
import io.github.anderewrey.bustracker.data.ZoneRole
import io.github.anderewrey.bustracker.ui.RunScreen
import io.github.anderewrey.bustracker.ui.SettingsScreen
import io.github.anderewrey.bustracker.ui.WatchingDaysScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.DayOfWeek.MONDAY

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
}
