// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.portal

import io.github.anderewrey.bustracker.data.ChangeKind
import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.data.RunChange
import io.github.anderewrey.bustracker.data.buildRuns
import io.github.anderewrey.bustracker.data.carryConfiguration
import io.github.anderewrey.bustracker.data.diffRuns
import io.github.anderewrey.bustracker.net.StopRow
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDateTime

/** The daily rescan, from the portal's pages to the saved runs: what changed, and the parent's settings kept. */
class RescanTest {
    @get:Rule
    val portal = FakePortal()

    private fun day(bus: String = "B101", pickup: String = "7:33 AM", stop: String = "123 THIS ST", lat: Double = 44.7379) = listOf(
        StopRow("AM Pickup", pickup, stop, bus, lat, -63.3051),
        StopRow("AM Dropoff", "7:51 AM", "Sample School", bus, null, null),
    )

    /** The run as the parent set it up after the first scan. */
    private lateinit var saved: Run

    @Before
    fun firstScan() {
        portal.stops = day()
        portal.login()
        saved = buildRuns(portal.client.scan()).single().copy(mainZone = "home", headsUpZone = "highway", alarmAfterHeadsUp = true, before = 20)
    }

    /** The next scan as Session does it: what it found, and the run it saves. */
    private fun rescan(): Pair<List<RunChange>, Run> {
        val scanned = buildRuns(portal.client.scan())
        val changes = diffRuns(listOf(saved), scanned, LocalDateTime.of(2026, 11, 24, 7, 0))
        return changes to carryConfiguration(scanned, changes, listOf(saved)).single()
    }

    @Test
    fun theSamePagesChangeNothing() = assertEquals(emptyList<RunChange>() to saved, rescan())

    @Test
    fun aNewTimeKeepsTheSettings() {
        portal.stops = day(pickup = "7:40 AM")
        val (changes, run) = rescan()
        assertEquals(listOf(setOf(ChangeKind.TIME)), changes.map { it.kinds })
        assertEquals(saved.copy(time = "7:40 AM"), run)
    }

    @Test
    fun aMovedStopKeepsTheSettings() {
        portal.stops = day(stop = "THAT ST & THE OTHER ST", lat = 44.7390)
        val (changes, run) = rescan()
        assertEquals(listOf(setOf(ChangeKind.STOP)), changes.map { it.kinds })
        assertEquals(saved.copy(address = "THAT ST & THE OTHER ST", lat = 44.7390), run)
    }

    @Test
    fun aReplacingBusKeepsTheSettings() {
        portal.stops = day(bus = "B102")
        val (changes, run) = rescan()
        assertEquals(listOf(setOf(ChangeKind.BUS)), changes.map { it.kinds })
        assertEquals(saved.copy(key = "B102 AM", bus = "B102"), run)
    }
}
