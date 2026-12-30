// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.app.Application
import android.app.DatePickerDialog
import android.content.DialogInterface
import android.os.Looper
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import io.github.anderewrey.bustracker.MainActivity
import io.github.anderewrey.bustracker.Session
import io.github.anderewrey.bustracker.data.AutoStart
import io.github.anderewrey.bustracker.data.Store
import io.github.anderewrey.bustracker.portal.FakePortal
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** The Automatic start card and the days, changed while the bus is watched: it applies at once. */
@RunWith(RobolectricTestRunner::class)
class AutomaticStartTest {
    @get:Rule
    val screen = createEmptyComposeRule()
    @get:Rule(order = 0)
    val portal = FakePortal()
    @get:Rule(order = 1)
    val phone = SchoolMorning(portal)
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private lateinit var app: ActivityScenario<MainActivity>

    private val run = morningRun()
    private val watched = setOf(run.key)
    private val nothing = emptySet<String>()

    @Before
    fun theBusIsWatched() {
        phone.prepare(listOf(run), listOf(home))
        phone.startsAt("7:03", onItsWay)
        app = ActivityScenario.launch(MainActivity::class.java)
        assertEquals(watched, phone.watching)
    }

    @After
    fun close() = app.close()

    /** Taps the switch beside [label], then [answers] in what it asks. */
    private fun switch(label: String, vararg answers: String) {
        screen.switch(label).performClick()
        answers.forEach { screen.onNodeWithText(it).performClick() }
        screen.waitForIdle()
        phone.runService()
    }

    @Test
    fun offStopsTheBusWatchedAndOnStartsItAgain() {
        switch("Automatic start ›", "Off")
        assertEquals(nothing, phone.watching)
        assertEquals(emptyList<String>(), phone.shown)
        assertNull(phone.nextStart)
        switch("Automatic start ›")
        assertEquals(watched, phone.watching)
        assertEquals("tomorrow 07:03", phone.nextStart)
    }

    /** The parent changes their mind. */
    @Test
    fun cancelKeepsWatching() {
        switch("Automatic start ›", "Cancel")
        assertEquals(watched, phone.watching)
        assertEquals(AutoStart(), Store(context).autoStart)
    }

    /** A school holiday that starts today. */
    @Test
    fun offUntilADayStartsAgainThatMorning() {
        val back = LocalDate.now().plusDays(3)
        switch("Automatic start ›", "Off until…")
        val calendar = ShadowDialog.getLatestDialog() as DatePickerDialog
        calendar.updateDate(back.year, back.monthValue - 1, back.dayOfMonth)
        calendar.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        phone.runService()
        assertEquals(nothing, phone.watching)
        assertEquals(AutoStart(on = false, resumeOn = back), Store(context).autoStart)
        assertEquals("${back}T07:03 07:03", phone.nextStart)
    }

    /** The last day of the holiday is over: the switch is on again, without the parent. */
    @Test
    fun theSwitchComesBackOnByItself() {
        Session.setAutoStart(context, AutoStart(on = false, resumeOn = LocalDate.now()))
        assertEquals(AutoStart(), Store(context).autoStart)
        assertEquals("tomorrow 07:03", phone.nextStart)
    }

    @Test
    fun aDayRemovedStopsTheBusWatchedThatDay() {
        val today = LocalDate.now().dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        screen.tap("Automatic start ›")
        switch(today)
        assertEquals(nothing, phone.watching)
        switch(today)
        assertEquals(watched, phone.watching)
    }
}
