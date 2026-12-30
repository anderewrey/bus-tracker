// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.app.Application
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import io.github.anderewrey.bustracker.Session
import io.github.anderewrey.bustracker.data.EndRule
import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.data.Store
import io.github.anderewrey.bustracker.data.Zone
import io.github.anderewrey.bustracker.data.ZoneRole
import io.github.anderewrey.bustracker.data.ZoneStore
import io.github.anderewrey.bustracker.ui.RunScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The run's page: what each choice saves. What the choices then do is in the tests of the decisions. */
@RunWith(RobolectricTestRunner::class)
class RunSetupTest {
    @get:Rule
    val screen = createComposeRule()
    private val app: Application get() = RuntimeEnvironment.getApplication()

    private val am = morningRun()
    private val pm = am.copy(key = "B101 PM", stopType = "PM Dropoff", time = "2:39 PM")
    private val ahead = Zone("ahead", "That Street zone", ZoneRole.HEADS_UP, listOf(44.738 to -63.318, 44.740 to -63.318, 44.740 to -63.315, 44.738 to -63.315))
    /** The pickup and the dropoff as the app saved them. */
    private val saved get() = Store(app).runs.let { it[0] to it[1] }
    private val zones get() = ZoneStore(app).zones

    @Before
    fun openThePickup() {
        forgetOtherTests(app)
        ZoneStore(app).zones = listOf(home, ahead)
        Store(app).runs = listOf(am, pm)
        Session.init(app)
        screen.setContent {
            val runs by Session.runs.collectAsState()
            RunScreen(runs.first { it.key == am.key }, onBack = {}, onChanges = {})
        }
    }

    /** Taps what says exactly [text], the [nth] of them. */
    private fun tap(text: String, nth: Int = 0) {
        screen.onAllNodesWithText(text)[nth].performScrollTo().performClick()
        screen.waitForIdle()
    }

    /** Picks [text] in the menu or dialog just opened. */
    private fun pick(text: String) {
        screen.onAllNodesWithText(text).onLast().performClick()
        screen.waitForIdle()
    }

    private fun minutes(run: Run) = run.before to run.after

    @Test
    fun theWatchingPeriodIsMadeLonger() {
        tap("+", nth = 0)
        tap("+", nth = 1)
        tap("+", nth = 1)
        assertEquals(35 to 40, minutes(saved.first))
        screen.onNodeWithText("6:58–8:13 AM").assertExists()
        assertEquals("the dropoff keeps its own", 30 to 30, minutes(saved.second))
        tap("Default: 30 min before and after")
        assertEquals(30 to 30, minutes(saved.first))
    }

    /** The bus passes the stop once on its way to other children, then comes back. */
    @Test
    fun theAlarmCanWaitForTheHeadsUp() {
        tap("Choose", nth = 1)
        pick("That Street zone")
        assertEquals("ahead", saved.first.headsUpZone)
        screen.onNodeWithText("Alarm only after the heads-up").performScrollTo()
        screen.switch("Alarm only after the heads-up").performClick()
        screen.waitForIdle()
        assertTrue(saved.first.alarmAfterHeadsUp)
        tap("Remove", nth = 1)
        assertEquals(null, saved.first.headsUpZone)
        assertEquals("the main zone stays", "home", saved.first.mainZone)
        assertFalse(saved.second.alarmAfterHeadsUp)
    }

    @Test
    fun theEndOfWatchingIsChosen() {
        tap("Bus enters Home zone")
        assertEquals(EndRule.ENTERS_ZONE to null, saved.first.endRule to saved.first.endZone)
        tap("Zone: Home zone (main zone)")
        pick("That Street zone")
        assertEquals("ahead", saved.first.endZone)
        screen.onNodeWithText("Bus enters That Street zone").assertExists()
        tap("Zone: That Street zone")
        pick("The main zone (Home zone)")
        assertEquals(null, saved.first.endZone)
        tap("Only at the end of the period")
        assertEquals(EndRule.PERIOD_END, saved.first.endRule)
        assertEquals("the dropoff keeps its own", null, saved.second.endRule)
    }

    /** Changes the main zone, which the dropoff uses too, and gives it [name]. */
    private fun changeTheSharedZone(name: String) {
        tap("Edit")
        screen.onNodeWithText("Zone name").performTextReplacement(name)
        screen.onNodeWithText("Save").performClick()
        screen.onNodeWithText("Home zone is also used by B101 PM").assertExists()
    }

    @Test
    fun aSharedZoneIsChangedForAllRuns() {
        changeTheSharedZone("Bus stop")
        screen.onNodeWithText("Change for all runs").performClick()
        screen.waitForIdle()
        assertEquals(listOf("Bus stop", "That Street zone"), zones.map { it.name })
        assertEquals("home" to "home", saved.first.mainZone to saved.second.mainZone)
    }

    @Test
    fun aSharedZoneIsChangedForThisRunOnly() {
        changeTheSharedZone("Pickup zone")
        screen.onNodeWithText("This run only").performClick()
        screen.waitForIdle()
        assertEquals(listOf("Home zone", "That Street zone", "Pickup zone"), zones.map { it.name })
        assertEquals("Pickup zone", zones.single { it.id == saved.first.mainZone }.name)
        assertEquals("home", saved.second.mainZone)
    }

    /** Two zones of the same name could not be told apart. */
    @Test
    fun aCopyNeedsItsOwnName() {
        changeTheSharedZone("Home zone")
        screen.onNodeWithText("This run only").assertIsNotEnabled()
        pick("Cancel")
        assertEquals(listOf(home, ahead), zones)
    }
}
