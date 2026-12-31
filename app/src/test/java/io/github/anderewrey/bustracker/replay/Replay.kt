// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.replay

import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.data.SchoolSpot
import io.github.anderewrey.bustracker.data.Zone
import io.github.anderewrey.bustracker.data.periodOn
import io.github.anderewrey.bustracker.monitor.PeriodMarks
import io.github.anderewrey.bustracker.monitor.WatchEvent
import io.github.anderewrey.bustracker.monitor.Watcher
import io.github.anderewrey.bustracker.net.Reading
import java.time.LocalDate
import java.time.LocalTime

/** A school day: Monday 2026-11-23. */
private val DAY: LocalDate = LocalDate.of(2026, 11, 23)

/** One check of a trip: when ("07:24:30") and where the bus was. */
class Check(val time: String, val lat: Double, val lon: Double)

/** The checks of one drive, in order. */
class Trip(val name: String, val checks: List<Check>)

/** The heads-up and alarm marks, which the app keeps in Session. */
private class MemoryMarks : PeriodMarks {
    override var rang = false
    override var headsUp = false
    override fun markRang() { rang = true }
    override fun markHeadsUp() { headsUp = true }
    override fun clear() {
        rang = false
        headsUp = false
    }
}

/** What happens around the checks, besides the bus moving. */
sealed interface Act {
    /** The check fails, like without a network: the app keeps the previous reading. */
    data object CheckFails : Act
    /** The check succeeds, but BusPlanner gives no position for the bus. */
    data object NoPosition : Act
    /** Android restarts the app before the check; what already sounded is remembered. */
    data object AppRestarts : Act
    /** The user turns the Alarm switch off and on before the check. */
    data object SwitchOffAndOn : Act
    /** The run's page is saved before the check, with these settings. */
    class RunChanges(val to: Run) : Act
    /** BusPlanner's "Delayed N minutes" notice, read after the check. */
    class DelayNotice(val minutes: Int) : Act
}

/**
 * Replays a trip through the app's own [Watcher], as MonitorService does at each check
 * (DESIGN.md §8, Tests), until watching ends. [acts]: what else happens, by check time. Returns
 * what was decided, each event with its check's time.
 */
fun replay(
    run: Run, zones: List<Zone>, trip: Trip,
    schools: List<SchoolSpot> = emptyList(), acts: List<Pair<String, Act>> = emptyList(),
): List<Pair<String, WatchEvent>> {
    require(acts.all { (time, _) -> trip.checks.any { it.time == time } }) { "an act at a time without a check" }
    val marks = MemoryMarks()
    var current = run
    fun start() = Watcher(current, zones, schools, requireNotNull(current.periodOn(DAY)) { "the run has no planned time" }, marks)
    var watcher = start()
    var reading: Reading? = null
    val decided = ArrayList<Pair<String, WatchEvent>>()
    for (check in trip.checks) {
        val now = acts.filter { it.first == check.time }.map { it.second }
        now.filterIsInstance<Act.RunChanges>().forEach { current = it.to }
        if (Act.SwitchOffAndOn in now) marks.switchedOn()
        if (Act.AppRestarts in now || Act.SwitchOffAndOn in now) watcher = start()

        val at = DAY.atTime(LocalTime.parse(check.time))
        val before = watcher.beforeCheck(current, at)
        before.forEach { decided += check.time to it }
        if (WatchEvent.PeriodOver in before) break

        val fails = Act.CheckFails in now
        val seen = check.takeUnless { Act.NoPosition in now }
        if (!fails) reading = Reading(seen?.lat, seen?.lon, run.lat, run.lon, runLabel = null, updated = null, reported = null, bulletin = null)
        val events = watcher.check(current, zones, reading, at, kept = fails)
        events.forEach { decided += check.time to it }
        if (events.any { it is WatchEvent.End }) break

        now.filterIsInstance<Act.DelayNotice>().mapNotNull { watcher.delay(current, it.minutes) }.forEach { decided += check.time to it }
    }
    return decided
}

/** Prints what was decided as the app's Log lines, for the summary of the CI run. */
fun printDecided(title: String, run: Run, decided: List<Pair<String, WatchEvent>>) {
    println("--- $title")
    for ((time, event) in decided) println("$time ${event.line(run.key) ?: event}")
}
