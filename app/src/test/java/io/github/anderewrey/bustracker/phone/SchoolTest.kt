// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.anderewrey.bustracker.Session
import io.github.anderewrey.bustracker.net.School
import io.github.anderewrey.bustracker.data.SchoolFix
import io.github.anderewrey.bustracker.data.SchoolStore
import io.github.anderewrey.bustracker.data.Store
import io.github.anderewrey.bustracker.portal.FakePortal
import io.github.anderewrey.bustracker.ui.SchoolScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The School page: which school it is, and where the bus parks there. */
@RunWith(RobolectricTestRunner::class)
class SchoolTest {
    @get:Rule
    val screen = createComposeRule()
    @get:Rule(order = 0)
    val portal = FakePortal()
    @get:Rule(order = 1)
    val phone = SchoolMorning(portal)
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val school = "Sample School"
    private val fix get() = SchoolStore(app).fixes[school]
    /** Where the app takes the school to be. */
    private val position get() = Session.schoolSpot(school)?.let { it.lat to it.lon }

    @Before
    fun loggedIn() {
        phone.prepare(listOf(morningRun()), listOf(home))
        SchoolStore(app).fixes = emptyMap()
        portal.stops = morningStops()
    }

    private fun open() = screen.setContent { SchoolScreen(school, onBack = {}) }

    private fun tap(text: String, all: Boolean = false) {
        screen.onNodeWithText(text, substring = !all).performScrollTo().performClick()
        screen.waitForIdle()
    }

    /** BusPlanner's point is at the front door; the bus parks behind in the morning and beside in the afternoon. */
    @Test
    fun theSuggestedCircleIsSavedThenDropped() {
        Store(app).schools = listOf(School(school, 44.7450, -63.2990))
        Session.refreshSchools(app)
        Session.markParked(app, school, 44.7440 to -63.2990)
        Session.markParked(app, school, 44.7444 to -63.2990, pm = true)
        open()
        tap("Suggest a circle")
        assertEquals("only Save saves", null, fix)
        tap("Save", all = true)
        assertEquals(SchoolFix(school, 44.7442, -63.2990, 45.0), fix?.let { it.copy(lat = Math.round(it.lat!! * 10_000) / 10_000.0) })

        tap("Back to BusPlanner's point")
        tap("Save", all = true)
        assertEquals(null, fix)
        assertEquals(44.7450 to -63.2990, position)
    }

    /** BusPlanner's list has an elementary and a high school of that name. */
    @Test
    fun theRightSchoolIsChosenAndRemembered() {
        portal.schools = mapOf("Sample School Elementary" to (44.7440 to -63.2990), "Sample School High" to (44.7600 to -63.2800))
        runBlocking { Session.scan(app) }
        assertEquals("no guess", null to null, position)
        open()
        tap("Sample School High")
        screen.waitUntil(5_000) { position == 44.7600 to -63.2800 }
        assertEquals("nothing left to choose", emptyMap<String, List<String>>(), Store(app).schoolOptions)

        runBlocking { Session.scan(app) }
        assertEquals("the next rescan keeps the choice", 44.7600 to -63.2800, position)
    }

    /** BusPlanner has one school of that name: nothing to choose. */
    @Test
    fun aSchoolFoundByItsName() {
        portal.schools = mapOf("SAMPLE SCHOOL" to (44.7440 to -63.2990), "Another School" to (44.7600 to -63.2800))
        runBlocking { Session.scan(app) }
        assertEquals(44.7440 to -63.2990, position)
    }
}
