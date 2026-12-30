// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import io.github.anderewrey.bustracker.Session
import io.github.anderewrey.bustracker.data.EndRule
import io.github.anderewrey.bustracker.data.Store
import io.github.anderewrey.bustracker.data.ZoneStore
import io.github.anderewrey.bustracker.ui.OverviewScreen
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The zones on the "Schools, runs and zones" page. */
@RunWith(RobolectricTestRunner::class)
class OverviewTest {
    @get:Rule
    val screen = createComposeRule()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val zones get() = ZoneStore(app).zones.map { it.name }

    @Before
    fun open() {
        forgetOtherTests(app)
        ZoneStore(app).zones = listOf(home, home.copy(id = "end", name = "End zone"), home.copy(id = "old", name = "Old zone"))
        Store(app).runs = listOf(morningRun().copy(endRule = EndRule.ENTERS_ZONE, endZone = "end"))
        Session.init(app)
        screen.setContent { OverviewScreen(onBack = {}, onChanges = {}, onSchool = {}, onRun = {}) }
    }

    /** A zone that only ends the watching is used too. */
    @Test
    fun onlyAZoneNoRunUsesCanBeDeleted() {
        screen.onAllNodesWithText("Delete").assertCountEquals(1)
        screen.onNodeWithText("Delete").performClick()
        screen.onNodeWithText("Delete Old zone?").assertExists()
        screen.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("Home zone", "End zone", "Old zone"), zones)

        screen.onNodeWithText("Delete").performClick()
        screen.onAllNodesWithText("Delete")[1].performClick()
        screen.waitForIdle()
        assertEquals(listOf("Home zone", "End zone"), zones)
        Session.deleteZone(app, "home")
        assertEquals("used, so kept", listOf("Home zone", "End zone"), zones)
    }

    @Test
    fun aZoneChangedHereStaysTheRunsZone() {
        screen.onNodeWithText("Home zone ›", substring = true).performClick()
        screen.onNodeWithText("Zone name").performTextReplacement("Bus stop")
        screen.onNodeWithText("Save").performClick()
        screen.waitForIdle()
        assertEquals(listOf("Bus stop", "End zone", "Old zone"), zones)
        assertEquals("home", Store(app).runs.single().mainZone)
    }

    /** Drawing it needs a real display: this is what the editor's Save does. */
    @Test
    fun aNewZoneGoesToTheRunsWithoutOne() {
        Session.setMainZone(app, "B101 AM", null)
        assertEquals(listOf("B101 AM"), Session.saveZone(app, home.copy(id = "", name = "New zone")))
        assertEquals("New zone", ZoneStore(app).zones.single { it.id == Store(app).runs.single().mainZone }.name)
    }
}
