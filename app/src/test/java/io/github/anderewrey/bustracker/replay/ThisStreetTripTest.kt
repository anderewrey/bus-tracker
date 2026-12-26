// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.replay

import io.github.anderewrey.bustracker.data.EndRule
import io.github.anderewrey.bustracker.data.PositionSource
import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.data.SchoolSpot
import io.github.anderewrey.bustracker.data.Zone
import io.github.anderewrey.bustracker.data.ZoneRole
import io.github.anderewrey.bustracker.monitor.WatchEvent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import java.time.LocalDateTime

/**
 * Trips around This Street, That Street and The Other Street: the trips and the zones to choose
 * from, then one test per combination worth telling, and the rules every combination follows.
 * Another neighbourhood gets its own class. Made-up positions: never real ones.
 */
class ThisStreetTripTest {
    @get:Rule
    val test = TestName()

    // The trips.

    private val everyCheck = Trip("GPS at every check", listOf(
        Check("07:23:00", 44.7388, -63.3168), // Highway 7, coming
        Check("07:23:30", 44.7376, -63.3103), // Highway 7, in every heads-up zone
        Check("07:24:00", 44.7384, -63.3070), // Highway 7, between Highway 7 zone and Home zone
        Check("07:24:30", 44.7384, -63.3055), // This Street, in Home zone
        Check("07:25:00", 44.7387, -63.3043), // That Street
        Check("07:25:30", 44.7379, -63.3051), // the stop
        Check("07:26:00", 44.7386, -63.3056), // This Street, leaving
        Check("07:26:30", 44.7374, -63.3120), // Highway 7, going back
        Check("07:27:00", 44.7402, -63.3202), // Highway 7
    ))

    /** The same drive, but the GPS stays at its first position until the bus is in Home zone. */
    private val gpsJump = everyCheck.checks.let { c ->
        Trip("GPS jumps to Home zone", c.map { if (it.time < "07:24:30") Check(it.time, c[0].lat, c[0].lon) else it })
    }

    /** The bus first crosses Home zone on Highway 7, then turns back and comes to the stop. */
    private val passesFirst = Trip("Bus passes by Home zone first", listOf(
        Check("07:20:00", 44.7396, -63.3023), // Highway 7, from the east
        Check("07:20:30", 44.7389, -63.3052), // Highway 7, in Home zone
        Check("07:21:00", 44.7374, -63.3122), // Highway 7, in every heads-up zone
        Check("07:21:30", 44.7396, -63.3189), // Highway 7
        Check("07:22:00", 44.7403, -63.3205), // turning back
        Check("07:22:30", 44.7403, -63.3205), // turning back
    ) + everyCheck.checks)

    /** The usual trip, on to the school, where the bus parks. */
    private val toSchool = Trip("On to the school", everyCheck.checks + listOf(
        Check("07:27:30", 44.7409, -63.3316), // Highway 7, passing in front of the school
        Check("07:28:00", 44.7412, -63.3315), // parked
        Check("07:28:30", 44.7412, -63.3315),
        Check("07:29:00", 44.7412, -63.3315),
        Check("07:29:30", 44.7412, -63.3315),
        Check("07:30:00", 44.7412, -63.3315),
    ))

    /** The afternoon: the bus waits at the school, then makes the usual trip. */
    private val fromSchool = Trip("From the school", listOf(
        Check("15:20:30", 44.7412, -63.3315), // parked
        Check("15:21:00", 44.7412, -63.3315),
        Check("15:21:30", 44.7412, -63.3315),
        Check("15:22:00", 44.7412, -63.3315),
        Check("15:22:30", 44.7409, -63.3316), // Highway 7, leaving the school
    ) + everyCheck.checks.map { Check(it.time.replace("07:", "15:"), it.lat, it.lon) })

    private val school = SchoolSpot("Sample School", 44.7414, -63.3318, 100.0, PositionSource.BUSPLANNER)

    // The zones.

    /** The main zone, around the stop at This Street & The Other Street. */
    private val home = Zone("home", "Home zone", ZoneRole.MAIN, box(44.7365, 44.7393, west = -63.3065, east = -63.3028))

    /** Heads-up zones, one at a time: before Home zone, over a part of it, or around it all. */
    private val before = headsUpZone("Highway 7 zone", box(44.7368, 44.7390, west = -63.3152, east = -63.3094))
    private val overPart = headsUpZone("Overlapping zone", box(44.7363, 44.7395, west = -63.3152, east = -63.3053))
    private val around = headsUpZone("Wide zone", box(44.7361, 44.7397, west = -63.3152, east = -63.3025))
    private val zones = listOf(home, before, overPart, around)

    @Test
    fun headsUpZoneBeforeHomeZone() = assertDecided(
        everyCheck, before, alarmAfterHeadsUp = false,
        "07:23:30" to WatchEvent.HeadsUp(before),
        "07:24:30" to WatchEvent.Ring(home),
        "07:26:30" to WatchEvent.HeadsUpAlreadySounded(before),
        "07:26:30" to WatchEvent.LeftMainZone(home),
    )

    @Test
    fun headsUpZoneOverPartOfHomeZone() = assertDecided(
        everyCheck, overPart, alarmAfterHeadsUp = false,
        "07:23:30" to WatchEvent.HeadsUp(overPart),
        "07:24:30" to WatchEvent.Ring(home),
        "07:26:00" to WatchEvent.HeadsUpAlreadySounded(overPart),
        "07:26:30" to WatchEvent.LeftMainZone(home),
    )

    @Test
    fun headsUpZoneAroundHomeZone() = assertDecided(
        everyCheck, around, alarmAfterHeadsUp = false,
        "07:23:30" to WatchEvent.HeadsUp(around),
        "07:24:30" to WatchEvent.Ring(home),
        "07:26:30" to WatchEvent.LeftMainZone(home),
    )

    /** The price of the option (DESIGN.md §6.1): no position in the heads-up zone, no alarm. */
    @Test
    fun gpsSkipsTheHeadsUpZoneTheAlarmWaitsFor() = assertDecided(
        gpsJump, before, alarmAfterHeadsUp = true,
        "07:24:30" to WatchEvent.BlockedBeforeHeadsUp(home),
        "07:26:30" to WatchEvent.HeadsUp(before),
    )

    /** A heads-up zone that reaches into Home zone doesn't pay it: both at the same check. */
    @Test
    fun gpsJumpsIntoBothZones() = assertDecided(
        gpsJump, around, alarmAfterHeadsUp = true,
        "07:24:30" to WatchEvent.HeadsUp(around),
        "07:24:30" to WatchEvent.Ring(home),
        "07:26:30" to WatchEvent.LeftMainZone(home),
    )

    /** Without the option, the first pass uses up the alarm: silence when the bus really comes. */
    @Test
    fun firstPassRingsTooEarly() = assertDecided(
        passesFirst, before, alarmAfterHeadsUp = false,
        "07:20:30" to WatchEvent.Ring(home),
        "07:21:00" to WatchEvent.HeadsUp(before),
        "07:21:00" to WatchEvent.LeftMainZone(home),
        "07:23:30" to WatchEvent.HeadsUpAlreadySounded(before),
        "07:24:30" to WatchEvent.AlreadyRang(home),
        "07:26:30" to WatchEvent.HeadsUpAlreadySounded(before),
        "07:26:30" to WatchEvent.LeftMainZone(home),
    )

    /** What the option is for: the first pass doesn't count. */
    @Test
    fun firstPassIgnoredBeforeTheHeadsUp() = assertDecided(
        passesFirst, before, alarmAfterHeadsUp = true,
        "07:20:30" to WatchEvent.BlockedBeforeHeadsUp(home),
        "07:21:00" to WatchEvent.HeadsUp(before),
        "07:23:30" to WatchEvent.HeadsUpAlreadySounded(before),
        "07:24:30" to WatchEvent.Ring(home),
        "07:26:30" to WatchEvent.HeadsUpAlreadySounded(before),
        "07:26:30" to WatchEvent.LeftMainZone(home),
    )

    /** A heads-up zone around Home zone undoes the option: both sound at the first pass. */
    @Test
    fun firstPassSoundsBothInTheWideZone() = assertDecided(
        passesFirst, around, alarmAfterHeadsUp = true,
        "07:20:30" to WatchEvent.HeadsUp(around),
        "07:20:30" to WatchEvent.Ring(home),
        "07:21:00" to WatchEvent.LeftMainZone(home),
        "07:23:30" to WatchEvent.HeadsUpAlreadySounded(around),
        "07:24:30" to WatchEvent.AlreadyRang(home),
        "07:26:30" to WatchEvent.LeftMainZone(home),
    )

    @Test
    fun everyCombinationFollowsTheRules() {
        for (trip in listOf(everyCheck, gpsJump, passesFirst)) for (zone in listOf(null, before, overPart, around)) for (after in listOf(false, true)) {
            val combination = title(trip, zone, after)
            val decided = replay(run(zone, after), zones, trip)
            fun times(of: (WatchEvent) -> Boolean) = decided.filter { of(it.second) }.map { it.first }
            // Once, at the first check in the heads-up zone.
            val headsUp = trip.checks.firstOrNull { zone != null && zone.contains(it.lat, it.lon) }?.time
            assertEquals("$combination: the heads-up", listOfNotNull(headsUp), times { it is WatchEvent.HeadsUp })
            // Once, at the first check in Home zone; with the option, not before the heads-up.
            val waits = after && zone != null
            val alarm = trip.checks.firstOrNull { home.contains(it.lat, it.lon) && (!waits || headsUp != null && headsUp <= it.time) }?.time
            assertEquals("$combination: the alarm", listOfNotNull(alarm), times { it is WatchEvent.Ring })
        }
    }

    // The end of watching. No heads-up zone here.

    /** The morning: what ends watching is the stop type's default. */
    @Test
    fun pickupUntilTheSchool() = assertDecided(
        toSchool, run().copy(endRule = null), emptyList(),
        "07:24:30" to WatchEvent.Ring(home),
        "07:26:30" to WatchEvent.LeftMainZone(home),
        "07:29:00" to WatchEvent.Parked(school, 44.7412 to -63.3315),
        "07:29:00" to WatchEvent.End("bus parked at the school (Sample School)"),
    )

    /** The afternoon, also with the default: the bus parked at the school hasn't left yet, so watching goes on. */
    @Test
    fun dropoffFromTheSchool() = assertDecided(
        fromSchool, run().copy(key = "B101 PM", stopType = "PM Dropoff", time = "3:27 PM", endRule = null), emptyList(),
        "15:21:30" to WatchEvent.Parked(school, 44.7412 to -63.3315),
        "15:24:30" to WatchEvent.Ring(home),
        "15:26:30" to WatchEvent.LeftMainZone(home),
        "15:26:30" to WatchEvent.End("bus left Home zone"),
    )

    /** The bus moves in front of the school when the network goes: its kept position isn't a parked bus. */
    @Test
    fun failedChecksInFrontOfTheSchoolDontCount() = assertDecided(
        toSchool, run().copy(endRule = EndRule.SCHOOL),
        listOf("07:28:00" to Act.CheckFails, "07:28:30" to Act.CheckFails),
        "07:24:30" to WatchEvent.Ring(home),
        "07:26:30" to WatchEvent.LeftMainZone(home),
        "07:30:00" to WatchEvent.Parked(school, 44.7412 to -63.3315),
        "07:30:00" to WatchEvent.End("bus parked at the school (Sample School)"),
    )

    @Test
    fun watchingEndsWhenTheBusLeavesHomeZone() = assertDecided(
        everyCheck, run().copy(endRule = EndRule.LEAVES_ZONE), emptyList(),
        "07:24:30" to WatchEvent.Ring(home),
        "07:26:30" to WatchEvent.LeftMainZone(home),
        "07:26:30" to WatchEvent.End("bus left Home zone"),
    )

    @Test
    fun watchingEndsWhenThePeriodIsOver() = assertDecided(
        everyCheck, untilTheStop, emptyList(),
        "07:24:30" to WatchEvent.Ring(home),
        "07:25:30" to WatchEvent.PeriodOver,
    )

    /** The newest notice decides, from the planned end: 15 then 30 minutes make 30, not 45. */
    @Test
    fun delayNoticesExtendThePeriod() = assertDecided(
        everyCheck, untilTheStop,
        listOf("07:23:00" to Act.DelayNotice(15), "07:23:30" to Act.DelayNotice(15), "07:24:00" to Act.DelayNotice(30)),
        "07:23:00" to WatchEvent.Delayed(15, end = at(7, 40), planned = at(7, 25)),
        "07:24:00" to WatchEvent.Delayed(30, end = at(7, 55), planned = at(7, 25)),
        "07:24:30" to WatchEvent.Ring(home),
        "07:26:30" to WatchEvent.LeftMainZone(home),
    )

    @Test
    fun longerPeriodSavedWhileWatching() = assertDecided(
        everyCheck, untilTheStop, listOf("07:24:00" to Act.RunChanges(untilTheStop.copy(after = 20))),
        "07:24:00" to WatchEvent.PeriodChanged(end = at(7, 45), old = at(7, 25)),
        "07:24:30" to WatchEvent.Ring(home),
        "07:26:30" to WatchEvent.LeftMainZone(home),
    )

    // What goes wrong on the way.

    /** Seen on a real morning: the heads-up, missed on the way in, sounds when the bus goes back. */
    @Test
    fun networkGapInTheHeadsUpZone() = assertDecided(
        everyCheck, run(before), listOf("07:23:30" to Act.CheckFails, "07:24:00" to Act.CheckFails),
        "07:24:30" to WatchEvent.Ring(home),
        "07:26:30" to WatchEvent.HeadsUp(before),
        "07:26:30" to WatchEvent.LeftMainZone(home),
    )

    /** No position isn't a bus outside Home zone: watching ends only when the bus really leaves. */
    @Test
    fun noPositionInHomeZoneIsNotLeaving() = assertDecided(
        everyCheck, run().copy(endRule = EndRule.LEAVES_ZONE), listOf("07:25:00" to Act.NoPosition),
        "07:24:30" to WatchEvent.Ring(home),
        "07:26:30" to WatchEvent.LeftMainZone(home),
        "07:26:30" to WatchEvent.End("bus left Home zone"),
    )

    @Test
    fun restartInHomeZoneDoesntRingAgain() = assertDecided(
        everyCheck, run(), listOf("07:25:00" to Act.AppRestarts),
        "07:24:30" to WatchEvent.Ring(home),
        "07:25:00" to WatchEvent.AlreadyRang(home),
        "07:26:30" to WatchEvent.LeftMainZone(home),
    )

    // The Alarm switch turned off and on after the alarm: both zones can sound again.

    /** After an alarm at the first pass, the heads-up and the alarm both sound when the bus comes. */
    @Test
    fun switchOffAndOnAfterTheFirstPass() = assertDecided(
        passesFirst, run(before), listOf("07:22:00" to Act.SwitchOffAndOn),
        "07:20:30" to WatchEvent.Ring(home),
        "07:21:00" to WatchEvent.HeadsUp(before),
        "07:21:00" to WatchEvent.LeftMainZone(home),
        "07:23:30" to WatchEvent.HeadsUp(before),
        "07:24:30" to WatchEvent.Ring(home),
        "07:26:30" to WatchEvent.HeadsUpAlreadySounded(before),
        "07:26:30" to WatchEvent.LeftMainZone(home),
    )

    /**
     * What the app does, not what is wanted: with the option, the alarm waits for a new heads-up
     * and doesn't ring again in Home zone.
     */
    @Test
    fun switchOffAndOnInHomeZoneWaitsForANewHeadsUp() = assertDecided(
        everyCheck, run(before, alarmAfterHeadsUp = true), listOf("07:25:00" to Act.SwitchOffAndOn),
        "07:23:30" to WatchEvent.HeadsUp(before),
        "07:24:30" to WatchEvent.Ring(home),
        "07:25:00" to WatchEvent.BlockedBeforeHeadsUp(home),
        "07:26:30" to WatchEvent.HeadsUp(before),
    )

    /** Its period ends at 7:25, with the bus still in Home zone. */
    private val untilTheStop get() = run().copy(time = "7:25 AM", after = 0)

    private fun at(hour: Int, minute: Int) = LocalDateTime.of(2026, 11, 23, hour, minute)

    /** Watched 6:57–7:57; nothing but the period's end stops watching. */
    private fun run(headsUp: Zone? = null, alarmAfterHeadsUp: Boolean = false) = Run(
        key = "B101 AM", bus = "B101", stopType = "AM Pickup", time = "7:27 AM", address = "123 This Street",
        lat = 44.7379, lon = -63.3051, students = emptyList(), mainZone = home.id, endRule = EndRule.PERIOD_END, school = school.name,
        headsUpZone = headsUp?.id, alarmAfterHeadsUp = alarmAfterHeadsUp,
    )

    private fun assertDecided(trip: Trip, headsUp: Zone, alarmAfterHeadsUp: Boolean, vararg expected: Pair<String, WatchEvent>) =
        assertDecided(trip, run(headsUp, alarmAfterHeadsUp), emptyList(), *expected)

    private fun assertDecided(trip: Trip, run: Run, acts: List<Pair<String, Act>>, vararg expected: Pair<String, WatchEvent>) {
        val decided = replay(run, zones, trip, listOf(school), acts)
        printDecided(test.methodName, run, decided)
        assertEquals(expected.toList(), decided)
    }

    private fun title(trip: Trip, headsUp: Zone?, alarmAfterHeadsUp: Boolean) =
        "${trip.name}, ${headsUp?.name ?: "no heads-up zone"}" + if (alarmAfterHeadsUp) ", alarm only after the heads-up" else ""

    private fun headsUpZone(name: String, corners: List<Pair<Double, Double>>) = Zone(name, name, ZoneRole.HEADS_UP, corners)

    private fun box(south: Double, north: Double, west: Double, east: Double) =
        listOf(north to west, north to east, south to east, south to west)
}
