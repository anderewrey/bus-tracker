// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker

import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.net.BusAlert
import io.github.anderewrey.bustracker.net.runNotice
import io.github.anderewrey.bustracker.net.seenNotices
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

/** A day of BusPlanner's notices, read again at every check as MonitorService does: which ones sound, and when. */
class NoticesOfTheDayTest {
    private val am = Run("B101 AM", "B101", "AM Pickup", "7:33 AM", "123 THIS ST", 44.7379, -63.3051, emptyList())
    private val pm = Run("B101 PM", "B101", "PM Dropoff", "2:39 PM", "123 THIS ST", 44.7379, -63.3051, emptyList())

    private val late15 = notice("B101", "Delayed 15 minutes from original time", hour = 7, minute = 5)
    private val late30 = notice("B101", "Delayed 30 minutes from original time", hour = 7, minute = 25)
    private val otherBus = notice("B102", "Delayed 15 minutes from original time", hour = 7, minute = 5)

    @Test
    fun aNoticeSoundsOnce() = assertEquals(
        listOf("check 2: ${late15.action}"),
        sounded(am, listOf(otherBus), listOf(otherBus, late15), listOf(otherBus, late15)),
    )

    @Test
    fun aNewerNoticeSoundsToo() = assertEquals(
        listOf("check 1: ${late15.action}", "check 2: ${late30.action}"),
        sounded(am, listOf(late15), listOf(late15, late30), listOf(late15, late30)),
    )

    /** The page still lists it in the afternoon. */
    @Test
    fun aMorningNoticeIsSilentInTheAfternoon() = assertEquals(emptyList<String>(), sounded(pm, listOf(late15), listOf(late15)))

    /** Each of [pages] is what the portal lists at one check of [run]. */
    private fun sounded(run: Run, vararg pages: List<BusAlert>): List<String> {
        var seen = emptySet<String>()
        return pages.withIndex().mapNotNull { (i, page) ->
            val notice = runNotice(page, run, seen, ZoneOffset.UTC)
            seen = seenNotices(seen, page, listOf(run))
            notice.current?.takeIf { notice.isNew }?.let { "check ${i + 1}: ${it.action}" }
        }
    }

    private fun notice(bus: String, action: String, hour: Int, minute: Int) = BusAlert(
        bus, action, "", "", "", LocalDateTime.of(2026, 11, 23, hour, minute).toInstant(ZoneOffset.UTC).toEpochMilli(), "", "",
    )
}
