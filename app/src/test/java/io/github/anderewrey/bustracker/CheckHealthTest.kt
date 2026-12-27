// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker

import io.github.anderewrey.bustracker.monitor.CheckHealth
import io.github.anderewrey.bustracker.net.Reading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks that fail or bring no live position, one after the other: what the next check does. */
class CheckHealthTest {
    private val health = CheckHealth()

    private fun reading(updated: String?) = Reading(44.7384, -63.3055, 44.7379, -63.3051, "B101", updated, updated, null)

    /** One check that got [r]; true when the app must log in again. */
    private fun check(r: Reading, behind: Long = 5): Boolean = health.isStale(r, behind).also { health.answered(r) }

    @Test
    fun aShortNetworkCutLoadsNothingAgain() {
        health.networkFailed()
        assertFalse(health.needsReload)
        assertFalse(check(reading("7:24:30 AM")))
        health.networkFailed()
        assertFalse("the count starts again after a good check", health.needsReload)
    }

    @Test
    fun aLongerNetworkCutLoadsThePageAgain() {
        health.networkFailed()
        health.networkFailed()
        assertTrue(health.needsReload)
        check(reading("7:24:30 AM"))
        assertFalse(health.needsReload)
    }

    @Test
    fun anEmptyAnswerLoadsThePageAgain() {
        check(Reading(null, null, null, null, null, null, null, null))
        assertTrue(health.needsReload)
    }

    /** The bus stays at the same place on the map while the clock goes on. */
    @Test
    fun aStuckUpdateTimeLogsInAgain() {
        val behind = listOf(40L, 70L, 100L, 130L)
        assertEquals(listOf(false, false, false, true), behind.map { check(reading("7:24:30 AM"), it) })
    }
}
