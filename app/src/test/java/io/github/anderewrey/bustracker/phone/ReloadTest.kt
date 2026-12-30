// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import io.github.anderewrey.bustracker.MainActivity
import io.github.anderewrey.bustracker.data.Store
import io.github.anderewrey.bustracker.portal.FakePortal
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Reload from BusPlanner, tapped by the parent. */
@RunWith(RobolectricTestRunner::class)
class ReloadTest {
    @get:Rule
    val screen = createEmptyComposeRule()
    @get:Rule(order = 0)
    val portal = FakePortal()
    @get:Rule(order = 1)
    val phone = SchoolMorning(portal)
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private lateinit var app: ActivityScenario<MainActivity>

    @Before
    fun openBusPlanner() {
        phone.prepare(listOf(morningRun()), listOf(home))
        portal.stops = morningStops()
        app = ActivityScenario.launch(MainActivity::class.java)
        screen.tap("BusPlanner ›")
    }

    @After
    fun close() = app.close()

    @Test
    fun nothingChanged() {
        screen.tap("Reload")
        screen.waitFor(phone, "(by hand) · no change")
        screen.onNodeWithText("None waiting.").assertExists()
    }

    @Test
    fun aMovedStopOpensTheChanges() {
        portal.stops = morningStops(address = "THAT ST & THE OTHER ST")
        screen.tap("Reload")
        phone.waitUntil("the changes are shown") { screen.page() == "Changes" }
        assertEquals("THAT ST & THE OTHER ST", Store(context).runs.single().address)
        screen.tap("Back")
        screen.waitFor(phone, "(by hand) · 1 change(s)")
    }

    /** What the app knew stays, and another try works. */
    @Test
    fun aFailedReloadKeepsTheRuns() {
        portal.down = true
        screen.tap("Reload")
        screen.waitFor(phone, "Reload failed: BusPlanner isn't answering (HTTP 503)")
        assertEquals(listOf(morningRun()), Store(context).runs)
        portal.down = false
        screen.tap("Reload")
        screen.waitFor(phone, "(by hand) · no change")
    }
}
