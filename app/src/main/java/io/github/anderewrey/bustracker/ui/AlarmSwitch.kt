// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.ui

import io.github.anderewrey.bustracker.data.clockRange
import io.github.anderewrey.bustracker.data.clock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.anderewrey.bustracker.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import io.github.anderewrey.bustracker.Session
import io.github.anderewrey.bustracker.data.Period
import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.data.alarmOn
import io.github.anderewrey.bustracker.data.periodOn
import io.github.anderewrey.bustracker.data.switchPeriod
import io.github.anderewrey.bustracker.net.noticeLabel
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DAY = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)

/** The Alarm switch's state for one run, as the screens show it (DESIGN.md §5). */
data class AlarmState(val period: Period?, val on: Boolean, val status: String)

/** Read again every 30 s, so the switch moves on to the next period by itself. */
@Composable
fun rememberAlarmState(run: Run): AlarmState {
    val active by Session.active.collectAsState()
    val choices by Session.choices.collectAsState()
    val auto by Session.autoStart.collectAsState()
    val rang by Session.rang.collectAsState()
    val headsUp by Session.headsUp.collectAsState()
    val ends by Session.watchEnd.collectAsState()
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = LocalDateTime.now()
        }
    }
    val watching = run.key in active
    val period = if (watching) run.periodOn(now.toLocalDate()) else switchPeriod(run, now, choices.ended[run.key])
    val on = watching || (period != null && alarmOn(run, period, auto, choices))
    val until = ends[run.key]?.let { " until ${clock(it)}" } ?: ""
    val rangAt = rang[run.key]?.takeIf { it.toLocalDate() == now.toLocalDate() }
    val headsUpAt = headsUp[run.key]?.takeIf { it.toLocalDate() == now.toLocalDate() }
    val status = when {
        period == null -> "No days set"
        watching && rangAt != null -> "Rang ${clock(rangAt)} · watching$until"
        watching && headsUpAt != null -> "Heads-up ${clock(headsUpAt)} · watching$until"
        watching -> "Watching$until"
        else -> {
            val day = if (period.start.toLocalDate() == now.toLocalDate()) "" else "${period.start.format(DAY)} "
            "$day${clockRange(period.start, period.end)}"
        }
    }
    return AlarmState(period, on, status)
}

/**
 * The run card's Alarm row: the bell switch on the right and, only while it says something the
 * card needs, a short status on the left ("Watching until 8:03", "Rang 7:31 · …", "No days
 * set"). The period's times are on the run's page, not on the card (user, 2026-11-06).
 */
@Composable
fun AlarmRow(run: Run, modifier: Modifier = Modifier) {
    val s = rememberAlarmState(run)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        val active by Session.active.collectAsState()
        if (s.period == null || run.key in active) {
            Text(s.status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // The status on the left, the bell on the right (the card has no Open map button any more).
        Spacer(Modifier.weight(1f))
        AlarmSwitch(run, s)
    }
}

/**
 * The watching status the card shows beside its switch ("Watching until 8:08", "Rang 7:31 · …"),
 * for the map's header: only while the run is watched (user, 2026-11-21), else null.
 */
@Composable
fun watchingStatus(run: Run): String? {
    val s = rememberAlarmState(run)
    val active by Session.active.collectAsState()
    return if (run.key in active) s.status else null
}

/**
 * Small times and statuses on one line, "GPS 7:16:37 AM · checked 7:16:48 AM · Watching until 8:03 AM"
 * (user, 2026-11-30). A narrow screen wraps only between pieces, and a piece that starts a line has no
 * "·" before it: none ends a line either (user, 2026-12-01). A piece that is itself several ("Rang
 * 7:30 AM · watching until 8:03 AM") is split too: whole, it was wider than the map's header and
 * Android cut it inside "AM" (seen 2026-12-01).
 */
@Composable
fun DetailLine(vararg pieces: String?) {
    val shown = pieces.filterNotNull().flatMap { it.split(" · ") }.map { it.trim() }.filter { it.isNotEmpty() }
    if (shown.isEmpty()) return
    val style = MaterialTheme.typography.bodySmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    // Children: piece 0, then for each next piece its separator and the piece itself.
    Layout(content = {
        shown.forEachIndexed { i, piece ->
            if (i > 0) Text(" · ", style = style, color = color)
            Text(piece.replace(' ', '\u00A0'), style = style, color = color)
        }
    }) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        // (placeable, x, y) for what is shown; a separator before a piece that starts a line is not.
        val placed = ArrayList<Triple<Placeable, Int, Int>>()
        var x = 0
        var y = 0
        var lineHeight = 0
        var width = 0
        for (k in shown.indices) {
            val piece = placeables[if (k == 0) 0 else 2 * k]
            val sep = if (k == 0) null else placeables[2 * k - 1]
            if (sep != null && x + sep.width + piece.width <= maxWidth) {
                placed += Triple(sep, x, y)
                x += sep.width
            } else if (sep != null) {
                y += lineHeight
                x = 0
                lineHeight = 0
            }
            placed += Triple(piece, x, y)
            x += piece.width
            lineHeight = maxOf(lineHeight, piece.height, sep?.height ?: 0)
            width = maxOf(width, x)
        }
        layout(width.coerceIn(constraints.minWidth, maxWidth), (y + lineHeight).coerceIn(constraints.minHeight, constraints.maxHeight)) {
            for ((p, px, py) in placed) p.place(px, py)
        }
    }
}

/** The map header's switch: the same bell switch, no text. */
@Composable
fun AlarmSwitchCompact(run: Run) = AlarmSwitch(run, rememberAlarmState(run))

/** The Alarm switch itself: a bell in its thumb says what it is, no label. */
@Composable
private fun AlarmSwitch(run: Run, s: AlarmState) {
    val context = LocalContext.current
    Switch(
        checked = s.on,
        enabled = s.period != null,
        onCheckedChange = { Session.setAlarm(context, run, it) },
        thumbContent = {
            Icon(painterResource(R.drawable.ic_alarm), contentDescription = "Alarm", modifier = Modifier.size(SwitchDefaults.IconSize))
        },
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

/** The run's title, with the BusPlanner notice in red at its end, e.g. "B102 · Pickup 7:33 · delayed 30 minutes". */
@Composable
fun RunTitle(run: Run, title: String, style: TextStyle) {
    val notices by Session.notices.collectAsState()
    val notice = notices[run.key]
    Text(
        buildAnnotatedString {
            append(title)
            if (notice != null) {
                append(" · ")
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.error)) { append(noticeLabel(notice)) }
            }
        },
        style = style,
    )
}
