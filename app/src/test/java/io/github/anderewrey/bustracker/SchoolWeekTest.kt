// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker

import io.github.anderewrey.bustracker.data.AutoStart
import io.github.anderewrey.bustracker.data.PeriodChoices
import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.data.alarmOn
import io.github.anderewrey.bustracker.data.nextStart
import io.github.anderewrey.bustracker.data.switchPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A school week of automatic starts: each start sets the next one, as Scheduler does, and each
 * watching ends before the next start. Monday 2026-11-23 to Sunday 2026-11-29.
 */
class SchoolWeekTest {
    private val am = Run("B101 AM", "B101", "AM Pickup", "7:33 AM", "123 THIS ST", 44.7379, -63.3051, emptyList())
    private val pm = Run("B101 PM", "B101", "PM Dropoff", "2:39 PM", "123 THIS ST", 44.7379, -63.3051, emptyList())
    private val monday = LocalDate.of(2026, 11, 23)
    private val text = DateTimeFormatter.ofPattern("EEE h:mm a", Locale.ENGLISH)

    @Test
    fun ordinaryWeek() = assertEquals(
        listOf(
            "Mon 7:03 AM", "Mon 2:09 PM", "Tue 7:03 AM", "Tue 2:09 PM", "Wed 7:03 AM", "Wed 2:09 PM",
            "Thu 7:03 AM", "Thu 2:09 PM", "Fri 7:03 AM", "Fri 2:09 PM",
        ),
        week(),
    )

    /** Automatic start off on Monday, until Thursday. */
    @Test
    fun holidaysUntilThursday() = assertEquals(
        listOf("Thu 7:03 AM", "Thu 2:09 PM", "Fri 7:03 AM", "Fri 2:09 PM"),
        week(auto = AutoStart(on = false, resumeOn = monday.plusDays(3))),
    )

    /** A sick child on Tuesday morning: the Alarm switch turned off for that period. */
    @Test
    fun oneMorningSwitchedOff() = assertEquals(
        week() - "Tue 7:03 AM",
        week(choices = PeriodChoices(skipped = mapOf(am.key to monday.plusDays(1).atTime(7, 3)))),
    )

    /** The week's starts, e.g. "Mon 7:03 AM". */
    private fun week(auto: AutoStart = AutoStart(), choices: PeriodChoices = PeriodChoices()): List<String> {
        val runs = listOf(am, pm)
        val starts = ArrayList<String>()
        var now: LocalDateTime = monday.atStartOfDay()
        var c = choices
        while (true) {
            // Settled at each start, as the app does once the resume day has come.
            val next = nextStart(runs, now, auto.settled(now.toLocalDate()), c) ?: break
            now = next.at
            if (now.toLocalDate() >= monday.plusDays(7)) break
            for (run in runs.filter { it.key in next.keys }) {
                val period = switchPeriod(run, now, c.ended[run.key])!!
                assertTrue("$now: ${run.key} is due", now in period && alarmOn(run, period, auto.settled(now.toLocalDate()), c))
                starts += now.format(text)
                c = c.copy(ended = c.ended + (run.key to period.start))
            }
        }
        return starts
    }
}
