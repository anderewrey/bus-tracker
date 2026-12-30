// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import io.github.anderewrey.bustracker.MainActivity
import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.portal.FakePortal
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Two children on two buses, at the same stop and school: what happens to one run leaves the other alone. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [OneForegroundNotification::class])
class TwoBusesTest {
    @get:Rule(order = 0)
    val portal = FakePortal()
    @get:Rule(order = 1)
    val phone = SchoolMorning(portal)

    /** Watched from 7:03 to 8:03. */
    private val b101 = run("B101", "7:33 AM")
    /** Watched from 7:33 to 8:33. */
    private val b102 = run("B102", "8:03 AM")

    private val alarm101 = "B101 entered Home zone"
    private val alarm102 = "B102 entered Home zone"
    private val nothing = emptyList<String>()

    @Test
    fun theSecondStartLeavesTheFirstAlarmRinging() {
        prepare(b101, b102)
        phone.startsAt("7:03", onItsWay, onItsWay)
        assertEquals(setOf(b101.key), phone.watching)
        assertEquals("today 07:33", phone.nextStart)
        phone.check("7:32", atTheStop, onItsWay)
        assertEquals(listOf(alarm101), phone.ringing)
        phone.startsAt("7:33", atTheStop, onItsWay)
        assertEquals(setOf(b101.key, b102.key), phone.watching)
        assertEquals(listOf(alarm101), phone.ringing)
        assertEquals("tomorrow 07:03", phone.nextStart)
    }

    @Test
    fun silenceAnswersOneAlarmOnly() {
        bothWatched()
        phone.check("7:40", atTheStop, atTheStop)
        assertEquals(setOf(alarm101, alarm102), phone.ringing.toSet())
        phone.tap("Silence", alarm101)
        assertEquals(listOf(alarm102), phone.ringing)
        phone.check("7:41", atTheStop, atTheStop)
        assertEquals(listOf(alarm102), phone.ringing)
    }

    @Test
    fun openingOneAlarmLeavesTheOtherRinging() {
        bothWatched()
        phone.check("7:40", atTheStop, atTheStop)
        Robolectric.buildActivity(MainActivity::class.java, phone.opens(alarm102)).create()
        phone.runService()
        assertEquals(listOf(alarm101), phone.ringing)
    }

    /** B102 comes just before B101 is over. */
    @Test
    fun theEndOfOneRunLeavesTheOtherAlarmRinging() {
        bothWatched()
        phone.check("8:02", pastTheStop, atTheStop)
        phone.check("8:04", pastTheStop, atTheStop)
        assertEquals(setOf(b102.key), phone.watching)
        assertEquals(listOf(alarm102), phone.ringing)
    }

    /** B101 comes at the very end of its period. */
    @Test
    fun anAlarmOutlivesTheEndOfItsRun() {
        bothWatched()
        phone.check("8:02", atTheStop, onItsWay)
        phone.check("8:04", atTheStop, onItsWay)
        assertEquals(setOf(b102.key), phone.watching)
        assertEquals(listOf(alarm101), phone.ringing)
        phone.tap("Silence", alarm101)
        assertEquals(listOf(b102.key), phone.shown)
        assertEquals(b102.key, phone.servicesOwn)
    }

    @Test
    fun aDelayMovesTheEndOfItsBusOnly() {
        bothWatched()
        portal.postNotice("B102", "Delayed 15 minutes from original time")
        phone.check("7:40", onItsWay, onItsWay)
        assertEquals("08:03", phone.watchingUntil(b101))
        assertEquals("08:48", phone.watchingUntil(b102))
    }

    @Test
    fun oneRunIsStopped() {
        bothWatched()
        phone.tap("Stop watching", b101.key)
        assertEquals(setOf(b102.key), phone.watching)
        phone.check("7:40", atTheStop, atTheStop)
        assertEquals(listOf(alarm102), phone.ringing)
        assertEquals(listOf(alarm102), phone.shown)
    }

    @Test
    fun bothStartTogether() {
        prepare(b101, run("B102", "7:33 AM"))
        phone.startsAt("7:03", onItsWay, onItsWay)
        assertEquals(setOf(b101.key, b102.key), phone.watching)
        assertEquals(setOf(b101.key, b102.key), phone.shown.toSet())
        assertEquals("tomorrow 07:03", phone.nextStart)
        phone.check("7:35", pastTheStop, pastTheStop)
        for (time in listOf("7:45", "7:46", "7:47")) phone.check(time, atSchool, atSchool)
        assertEquals(emptySet<String>(), phone.watching)
        assertEquals(nothing, phone.shown)
    }

    /** The password changed on BusPlanner's site: neither alarm can ring, said once. */
    @Test
    fun aRefusedLoginStopsBoth() {
        bothWatched()
        portal.passwordChanged = true
        portal.dropSession()
        phone.check("7:40", atTheStop, atTheStop)
        assertEquals(emptySet<String>(), phone.watching)
        assertEquals(listOf("Watching stopped: BusPlanner login refused"), phone.shown)
        assertEquals(1, portal.refusals)
    }

    /** From 7:33, both runs are watched. */
    private fun bothWatched() {
        prepare(b101, b102)
        phone.startsAt("7:03", onItsWay, onItsWay)
        phone.startsAt("7:33", onItsWay, onItsWay)
        assertEquals(setOf(b101.key, b102.key), phone.watching)
    }

    private fun prepare(vararg runs: Run) =
        phone.prepare(runs.toList(), listOf(home))

    private fun run(bus: String, time: String) = morningRun(bus, time, child = "child of $bus")
}
