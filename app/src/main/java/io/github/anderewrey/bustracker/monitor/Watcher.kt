// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.monitor

import io.github.anderewrey.bustracker.data.AT_SCHOOL_M
import io.github.anderewrey.bustracker.data.EndRule
import io.github.anderewrey.bustracker.data.EndWatch
import io.github.anderewrey.bustracker.data.Period
import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.data.SchoolArrival
import io.github.anderewrey.bustracker.data.SchoolSpot
import io.github.anderewrey.bustracker.data.Zone
import io.github.anderewrey.bustracker.data.alarmArmed
import io.github.anderewrey.bustracker.data.headsUpZoneOf
import io.github.anderewrey.bustracker.data.mainZoneOf
import io.github.anderewrey.bustracker.data.periodOn
import io.github.anderewrey.bustracker.net.Reading
import java.time.LocalDateTime

/**
 * What the heads-up sound and the alarm already did in the run's period. They outlive a
 * [Watcher]: the app keeps them for the day (Session), so a restart doesn't sound again, and
 * the Alarm switch off and on, once the alarm rang, clears them ([switchedOn]).
 */
interface PeriodMarks {
    val rang: Boolean
    val headsUp: Boolean
    fun markRang()
    fun markHeadsUp()
    fun clear()
    /** The Alarm switch was turned on: if the alarm rang, both zones can sound again. */
    fun switchedOn() { if (rang) clear() }
}

/**
 * What a check, a longer or shorter period or a BusPlanner notice decided for a watched run. The
 * service applies it (sound, notification, end of watching) and writes [line] to the Log;
 * the lines are the ones the owner reads, so they don't change with the code.
 */
sealed interface WatchEvent {
    /** The Log line, without the run's key; null when the service writes its own. */
    fun line(key: String): String?

    /** The period's minutes changed on the run's page while it is watched. */
    data class PeriodChanged(val end: LocalDateTime, val old: LocalDateTime) : WatchEvent {
        override fun line(key: String) = "$key: period changed, watching until ${end.toLocalTime()} instead of ${old.toLocalTime()}"
    }

    /** A "Delayed N minutes" notice moved the end of watching (DESIGN.md §7.3). */
    data class Delayed(val minutes: Int, val end: LocalDateTime, val planned: LocalDateTime) : WatchEvent {
        override fun line(key: String) =
            "$key: BusPlanner says delayed $minutes minutes, watching until ${end.toLocalTime()} instead of ${planned.toLocalTime()}"
    }

    /** The bus entered the heads-up zone: a sound, once per period. */
    data class HeadsUp(val zone: Zone) : WatchEvent {
        override fun line(key: String) = "$key: bus entered heads-up zone ${zone.name}, sounding once"
    }

    /** The bus entered the heads-up zone again, after it sounded this period: silence. */
    data class HeadsUpAlreadySounded(val zone: Zone) : WatchEvent {
        override fun line(key: String) = "$key: bus in heads-up zone ${zone.name}, already sounded this period"
    }

    /** With "Alarm only after the heads-up": the bus in the main zone before the heads-up only crosses it. Once per period. */
    data class BlockedBeforeHeadsUp(val zone: Zone) : WatchEvent {
        override fun line(key: String) = "$key: bus in main zone ${zone.name} before the heads-up zone, no alarm"
    }

    /** The bus entered the main zone: the alarm rings. */
    data class Ring(val zone: Zone) : WatchEvent {
        override fun line(key: String) = "$key: bus entered main zone ${zone.name}, ringing"
    }

    /** The bus entered the main zone again, after the alarm rang this period: silence. */
    data class AlreadyRang(val zone: Zone) : WatchEvent {
        override fun line(key: String) = "$key: bus in main zone ${zone.name}, already rang this period (Alarm switch off and on to ring again)"
    }

    /** The bus left the main zone: a ringing alarm goes away with it. */
    data class LeftMainZone(val zone: Zone) : WatchEvent {
        override fun line(key: String) = "$key: bus left main zone ${zone.name}"
    }

    /** No check has worked since [since], so the alarm can't ring. [again]: said before, and not acknowledged. */
    data class Outage(val since: LocalDateTime, val again: Boolean) : WatchEvent {
        override fun line(key: String) = if (again) null else "$key: no check worked since ${since.toLocalTime().withNano(0)}, telling the user"
    }

    /** The bus parked at [school], at [spot]: for the School page. It never ends watching. */
    data class Parked(val school: SchoolSpot, val spot: Pair<Double, Double>) : WatchEvent {
        override fun line(key: String): String? = null
    }

    /** The run's end-of-monitoring rule says watching ends. The service logs the stop. */
    data class End(val reason: String) : WatchEvent {
        override fun line(key: String): String? = null
    }

    /** The period, delays included, is over. The service logs the stop. */
    data object PeriodOver : WatchEvent {
        override fun line(key: String): String? = null
    }
}

/** Checks failing for this long are said to the user: a short cut isn't worth a sound. */
private const val OUTAGE_AFTER_MIN = 3L
/** The warning sounds again this often until acknowledged. */
private const val OUTAGE_AGAIN_MIN = 1L

/**
 * The decisions about one watched run in one monitoring period, without Android: the heads-up
 * zone, the main zone's alarm, the end of watching and the period's end (DESIGN.md §5, §6.1,
 * §7.3). MonitorService feeds it each check and applies what it returns; the tests replay
 * trips through it (DESIGN.md §8, Tests).
 *
 * [run] and [zones] are passed again at each call, as the user can change them while the run is
 * watched.
 */
class Watcher(run: Run, zones: List<Zone>, schools: List<SchoolSpot>, period: Period, private val marks: PeriodMarks) {
    /** The start of the period being watched. */
    var periodStart: LocalDateTime = period.start
        private set
    /** When watching ends: the period's end, plus any BusPlanner delay. */
    var until: LocalDateTime = period.end
        private set
    /** Minutes a BusPlanner delay notice added to the period. */
    private var delayMin = 0
    /** The first of the failed checks in a row; null when the last one worked. */
    private var failingSince: LocalDateTime? = null
    /** When the outage was last said; null when it wasn't. */
    private var outageSaid: LocalDateTime? = null
    private var outageAcknowledged = false
    private var inMainZone = false
    private var inHeadsUpZone = false
    /** Whether "bus in the main zone before the heads-up" was logged this period. */
    private var blockedLogged = false
    /** The run's own school; every known school only for a run saved before 0.9, until the next scan. */
    private val ownSchools = schools.filter { run.school.isEmpty() || it.name.equals(run.school, ignoreCase = true) }
    /**
     * Learns where the bus parks at the school, apart from the end rule: within the school's
     * circle or 100 m, whichever is larger, for every watched run going there. A morning run
     * learns where it parks on arrival, an afternoon run where it waits. Null once learned (once
     * per period).
     */
    private var learner: SchoolArrival? =
        SchoolArrival(ownSchools.map { it.copy(radius = maxOf(it.radius, AT_SCHOOL_M)) }, needAway = false)
    /** The zone of a zone rule. */
    private val endZone = zones.firstOrNull { it.id == run.endZoneId }
    /**
     * The run's end-of-monitoring rule, for the zone and schools it is about: the school's
     * corrected position and circle first (DESIGN.md §5.3). A school with no known position
     * never ends it: only the period's end and the Alarm switch do. Set for the whole period: a
     * rule changed on the run's page counts from the next start.
     */
    private val endWatch = EndWatch(run.endOfWatch, endZone, ownSchools)

    /** What the start decided, as Log lines: the end rule, then the zones, in the order the bus meets them. */
    val started: List<String> = listOf(
        "${run.key}: watching ends by itself: " + when (val rule = run.endOfWatch) {
            EndRule.SCHOOL -> if (ownSchools.any { it.known }) "${rule.label} (${ownSchools.filter { it.known }.joinToString { "${it.name}, ${it.radius.toInt()} m" }})"
            else "${rule.label}, but the school's position is unknown: only at the period's end"
            EndRule.LEAVES_ZONE, EndRule.ENTERS_ZONE -> if (endZone != null) "${rule.label} (${endZone.name})" else "${rule.label}, but there is no zone: only at the period's end"
            EndRule.PERIOD_END -> rule.label
        },
        "zones of ${run.key}: " + listOfNotNull(
            headsUpZoneOf(run, zones)?.let { "${it.name} (heads-up${if (run.alarmAfterHeadsUp) ", alarm only after it" else ""})" },
            mainZoneOf(run, zones)?.let { "${it.name} (main)" },
        ).joinToString().ifEmpty { "none" },
    )

    /**
     * Before each check. First, the period's minutes changed on the run's page apply at once (its
     * end, plus any BusPlanner delay), so a period lengthened there doesn't end at its old end.
     * Then [WatchEvent.PeriodOver] once [now] is past the end of watching.
     */
    fun beforeCheck(run: Run, now: LocalDateTime): List<WatchEvent> {
        val events = ArrayList<WatchEvent>()
        val period = run.periodOn(periodStart.toLocalDate())
        if (period != null) {
            val end = period.end.plusMinutes(delayMin.toLong())
            if (until != end) {
                events += WatchEvent.PeriodChanged(end, until)
                until = end
                periodStart = period.start
            }
        }
        if (now.isAfter(until)) events += WatchEvent.PeriodOver
        return events
    }

    /**
     * One check's bus position (null: none). In this order: the heads-up zone, the main zone,
     * where the bus parks, then the end of watching, the only one that can stop it.
     *
     * [kept]: the check failed and [reading] is the previous one (RunStatus.kept): nothing new to
     * decide on. Counted again, it made "parked at the school" out of a moving bus.
     */
    fun check(run: Run, zones: List<Zone>, reading: Reading?, kept: Boolean = false): List<WatchEvent> {
        if (kept) return emptyList()
        val lat = reading?.busLat ?: return emptyList()
        val lon = reading.busLon ?: return emptyList()
        return listOfNotNull(
            checkHeadsUp(run, zones, lat, lon),
            checkZones(run, zones, lat, lon),
            learnParking(lat, lon),
            endWatch.add(lat, lon)?.let { WatchEvent.End(it) },
        )
    }

    /**
     * Whether the check at [now] [worked]. Nothing to say while no alarm is expected: no main
     * zone, or it already rang.
     */
    fun outage(run: Run, zones: List<Zone>, worked: Boolean, now: LocalDateTime): WatchEvent? {
        if (worked) {
            failingSince = null
            outageSaid = null
            outageAcknowledged = false
            return null
        }
        val since = failingSince ?: now.also { failingSince = it }
        if (outageAcknowledged || marks.rang || mainZoneOf(run, zones) == null) return null
        val last = outageSaid
        if (now < (last?.plusMinutes(OUTAGE_AGAIN_MIN) ?: since.plusMinutes(OUTAGE_AFTER_MIN))) return null
        outageSaid = now
        return WatchEvent.Outage(since, again = last != null)
    }

    /** The user answered the warning: it doesn't come back for this outage. */
    fun acknowledgeOutage() {
        outageAcknowledged = failingSince != null
    }

    /**
     * The heads-up zone (DESIGN.md §6.1): when the bus enters it, a sound once, beside the run's
     * notification; at most once per period (the Alarm switch off and on lets it sound again).
     * It never stops or replaces the alarm.
     */
    private fun checkHeadsUp(run: Run, zones: List<Zone>, lat: Double, lon: Double): WatchEvent? {
        val zone = headsUpZoneOf(run, zones) ?: return null
        val inside = zone.contains(lat, lon)
        val wasInside = inHeadsUpZone
        inHeadsUpZone = inside
        if (!inside || wasInside) return null
        if (marks.headsUp) return WatchEvent.HeadsUpAlreadySounded(zone)
        marks.markHeadsUp()
        return WatchEvent.HeadsUp(zone)
    }

    /**
     * Rings when the bus enters the run's main zone, once per monitoring period: a restart doesn't
     * ring again, unless the Alarm switch was turned off and on. What ends watching is the run's
     * end-of-monitoring rule ([endWatch]).
     */
    private fun checkZones(run: Run, zones: List<Zone>, lat: Double, lon: Double): WatchEvent? {
        val main = mainZoneOf(run, zones) ?: return null
        val inside = main.contains(lat, lon)
        if (inside == inMainZone) return null
        if (!inside) {
            inMainZone = false
            return WatchEvent.LeftMainZone(main)
        }
        // Alarm only after the heads-up: before it, the bus inside the main zone
        // only crosses it. It isn't counted as inside, so the first check inside after the
        // heads-up sounded rings.
        if (!alarmArmed(run, zones, marks.headsUp)) {
            if (blockedLogged) return null
            blockedLogged = true
            return WatchEvent.BlockedBeforeHeadsUp(main)
        }
        inMainZone = true
        if (marks.rang) return WatchEvent.AlreadyRang(main)
        marks.markRang()
        return WatchEvent.Ring(main)
    }

    /** Where the bus parked at the school, for the School page's blue dot; it never ends watching. */
    private fun learnParking(lat: Double, lon: Double): WatchEvent? {
        val l = learner ?: return null
        if (!l.add(lat, lon)) return null
        learner = null
        val school = l.parkedAt ?: return null
        val spot = l.parkedSpot ?: return null
        return WatchEvent.Parked(school, spot)
    }

    /**
     * A "Delayed N minutes" notice moves the end of watching to the period's planned end + N
     * (DESIGN.md §7.3). The newest notice decides, so 15 then 30 gives +30. Null: nothing changes.
     */
    fun delay(run: Run, minutes: Int): WatchEvent? {
        val planned = run.periodOn(periodStart.toLocalDate())?.end ?: return null
        val end = planned.plusMinutes(minutes.toLong())
        if (until == end) return null
        delayMin = minutes
        until = end
        return WatchEvent.Delayed(minutes, end, planned)
    }
}
