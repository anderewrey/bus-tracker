// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.monitor

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import io.github.anderewrey.bustracker.AppLog
import io.github.anderewrey.bustracker.MainActivity
import io.github.anderewrey.bustracker.R
import io.github.anderewrey.bustracker.RunStatus
import io.github.anderewrey.bustracker.Session
import io.github.anderewrey.bustracker.data.AppSettings
import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.data.RunChange
import io.github.anderewrey.bustracker.data.Store
import io.github.anderewrey.bustracker.data.clock
import java.time.LocalDate
import io.github.anderewrey.bustracker.data.periodOn
import io.github.anderewrey.bustracker.net.BusAlert
import io.github.anderewrey.bustracker.net.LoginFailed
import io.github.anderewrey.bustracker.net.delayMinutes
import io.github.anderewrey.bustracker.net.runNotice
import io.github.anderewrey.bustracker.net.seenNotices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime

const val EXTRA_RUN = "run"
const val EXTRA_SCREEN = "screen"
/** Opened from an outage warning, which that acknowledges. */
const val EXTRA_OUTAGE = "outage"
const val SCREEN_CHANGES = "changes"
const val SCREEN_RUNS = "runs"
const val SCREEN_BUSPLANNER = "busplanner"
private const val CHANGES_ID = 0x5C4E
/** Stands for a run's key in the refused login's notification, which is about every run. */
private const val LOGIN_KEY = "login"
/**
 * How long the main-zone alarm takes the place of the tracking line: then the line comes back
 * and any sound left stops (DESIGN.md §7.2). A volume key stops the sound sooner.
 */
const val RING_MS = 60_000L
/** Time between two checks of a monitored run; the map's countdown ring shows it. */
const val POLL_MS = 30_000L
private const val MAX_WAKE_MS = 3 * 60 * 60 * 1000L

/** The run's BusPlanner notice: one per run, so a newer notice replaces the older one. */
private fun noticeId(key: String) = key.hashCode() + 3

/** The run's heads-up notification: apart from the run's own, so the alarm can't replace it. */
private fun headsUpId(key: String) = key.hashCode() + 5

/** The run's outage warning, or with [LOGIN_KEY] the refused login. */
private fun outageId(key: String) = key.hashCode() + 6

/** The run's own notification: the tracking line while watching, the main-zone alarm while it rings. */
private fun runNotificationId(key: String) = key.hashCode()

/** Opens the app from a notification, where [extras] say: a run's map or a screen. */
internal fun openAppIntent(context: Context, requestCode: Int, extras: Intent.() -> Unit): PendingIntent =
    PendingIntent.getActivity(
        context, requestCode,
        Intent(context, MainActivity::class.java).apply(extras).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

/** A bus alert: it sounds once, and a tap opens the app on [screen]. */
internal fun postBusAlert(context: Context, id: Int, title: String, text: String, screen: String = SCREEN_RUNS) {
    val n = Notification.Builder(context, BUS_ALERT_CHANNEL)
        .setSmallIcon(R.drawable.ic_bus)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(Notification.BigTextStyle().bigText(text))
        .setContentIntent(openAppIntent(context, id) { putExtra(EXTRA_SCREEN, screen) })
        .setAutoCancel(true)
        .build()
    context.getSystemService(NotificationManager::class.java).notify(id, n)
}

/** Asks the service to act on [key]'s notification (Silence, or the notification cleared by the user). */
private fun serviceIntent(context: Context, action: String, key: String): PendingIntent =
    PendingIntent.getService(
        context, runNotificationId(key),
        Intent(context, MonitorService::class.java).setAction(action).putExtra(EXTRA_RUN, key),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

/**
 * The main-zone alarm, posted in place of the run's tracking notification (one notification per
 * run). The only alert that rings like a ringtone (insistent) until it is opened, silenced, swiped
 * away or the notification shade is pulled down: the tracking line then comes back, and monitoring
 * goes on.
 */
fun zoneAlert(context: Context, key: String, title: String, text: String): Notification {
    val open = openAppIntent(context, runNotificationId(key)) { putExtra(EXTRA_RUN, key) }
    val silence = serviceIntent(context, MonitorService.ACTION_SILENCE, key)
    val b = Notification.Builder(context, channelId(context, Ringing.MAIN_ZONE))
        .setSmallIcon(R.drawable.ic_bus)
        .setContentTitle(title)
        .setContentText(text)
        .setContentIntent(open)
        .setDeleteIntent(silence)
        .addAction(Notification.Action.Builder(null, "Open map", open).build())
        .addAction(Notification.Action.Builder(null, "Silence", silence).build())
    // Do Not Disturb lets alarms through; the channel's sound is an alarm too (Channels.kt).
    if (AppSettings(context).quietOverride) b.setCategory(Notification.CATEGORY_ALARM)
    val n = b.build()
    n.flags = n.flags or Notification.FLAG_INSISTENT
    return n
}

/** An alert that sounds once, on its [type]'s own channel; opening it opens the run's map. [long]: the text when expanded. */
private fun soundOnceAlert(context: Context, type: Ringing, key: String, id: Int, title: String, text: String?, long: String? = null): Notification {
    val b = Notification.Builder(context, channelId(context, type))
        .setSmallIcon(R.drawable.ic_bus)
        .setContentTitle(title)
        .setContentText(text)
        .setContentIntent(openAppIntent(context, id) { putExtra(EXTRA_RUN, key) })
        .setAutoCancel(true)
    if (long != null) b.setStyle(Notification.BigTextStyle().bigText(long))
    if (AppSettings(context).quietOverride) b.setCategory(Notification.CATEGORY_ALARM)
    return b.build()
}

/** A BusPlanner notice about a monitored bus: the action, then the operator's comment in full. */
fun noticeAlert(context: Context, key: String, alert: BusAlert): Notification {
    val title = "${alert.bus}: ${alert.action}"
    val details = listOf(alert.routeRun, alert.created.substringAfter(' ').let { "posted $it" }).joinToString(" · ")
    return soundOnceAlert(context, Ringing.NOTICE, key, noticeId(key), title, alert.comment.ifEmpty { details }, "${alert.comment}\n\n$details".trim())
}

/**
 * The heads-up zone's notification (DESIGN.md §6.1). It goes away when the main zone's alarm
 * rings, or when watching ends.
 */
fun headsUpAlert(context: Context, key: String, title: String, text: String? = null): Notification =
    soundOnceAlert(context, Ringing.HEADS_UP, key, headsUpId(key), title, text)

/** The app can't watch the bus: it stays until the user opens it, on [screen] or the run's map, or taps Got it. */
private fun postOutage(context: Context, key: String, title: String, text: String, screen: String? = null) {
    val open = openAppIntent(context, outageId(key)) { putExtra(EXTRA_RUN, key).putExtra(EXTRA_OUTAGE, true).putExtra(EXTRA_SCREEN, screen) }
    val b = Notification.Builder(context, channelId(context, Ringing.OUTAGE))
        .setSmallIcon(R.drawable.ic_bus)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(Notification.BigTextStyle().bigText(text))
        .setContentIntent(open)
        .setOngoing(true)
        .addAction(Notification.Action.Builder(null, "Got it", serviceIntent(context, MonitorService.ACTION_ACKNOWLEDGE, key)).build())
    if (AppSettings(context).quietOverride) b.setCategory(Notification.CATEGORY_ALARM)
    context.getSystemService(NotificationManager::class.java).notify(outageId(key), b.build())
}

/** Posts a test heads-up, so its sound can be checked too. */
fun testHeadsUp(context: Context) {
    ensureChannels(context)
    context.getSystemService(NotificationManager::class.java)
        .notify(headsUpId("test"), headsUpAlert(context, "test", "Test: the bus entered the heads-up zone", "This is how the heads-up sounds"))
    AppLog.log("test heads-up posted")
}

/** Posts a test alert, so the sound can be checked before a real trip. */
fun testRing(context: Context) {
    ensureChannels(context)
    val test = zoneAlert(context, "test", "Test: the bus entered the main zone", "This is how the main-zone alert rings")
    context.getSystemService(NotificationManager::class.java).notify(runNotificationId("test"), test)
    AppLog.log("test alert posted")
}

/** Posts a test BusPlanner notice, so its sound can be checked too. */
fun testNotice(context: Context) {
    ensureChannels(context)
    val alert = BusAlert("B101 (test)", "Delayed 15 minutes from original time", "This is how a BusPlanner notice sounds.", "", 0L)
    context.getSystemService(NotificationManager::class.java).notify(noticeId("test"), noticeAlert(context, "test", alert))
    AppLog.log("test notice posted")
}

/** Survives the service: turning the Alarm switch off right after the start must not cancel the rescan. */
private val rescanScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

@Volatile
private var rescanning = false

/**
 * The daily rescan, along with the first monitoring period of the day. It runs apart from the
 * monitoring, so stopping it (Alarm switch off) doesn't cancel the rescan (seen 2026-11-11).
 * A failure is only logged: monitoring goes on with the saved runs, and the next period tries again.
 */
private fun rescanIfDue(context: Context) {
    if (rescanning || Store(context).lastScan == LocalDate.now()) return
    rescanning = true
    rescanScope.launch {
        try {
            val found = Session.scan(context, "daily")
            if (found.isNotEmpty()) notifyChanges(context, found)
        } catch (e: Exception) {
            AppLog.log("daily rescan failed: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            rescanning = false
        }
    }
}

private fun notifyChanges(context: Context, found: List<RunChange>) {
    val text = if (found.size == 1) "${found[0].title}: see what changed" else "${found.size} runs changed: ${found.joinToString { it.title }}"
    postBusAlert(context, CHANGES_ID, "Bus schedule changed", text, SCREEN_CHANGES)
    AppLog.log("schedule change notification posted")
}

/** A run's marks for the day, kept by [Session]. */
internal class SessionMarks(private val context: Context, private val key: String) : PeriodMarks {
    override val rang get() = Session.hasRung(key)
    override val headsUp get() = Session.hasHeadsUp(key)
    override fun markRang() = Session.markRang(context, key)
    override fun markHeadsUp() = Session.markHeadsUp(context, key)
    override fun clear() = Session.rearm(context, key)
}

/**
 * Polls BusPlanner for the monitored runs and keeps one notification per run. What to do at each
 * check is decided by the run's [Watcher]; this applies it.
 */
class MonitorService : Service() {
    /** The saved run [key], from what Session already holds (not parsed again from preferences). */
    private fun runOf(key: String): Run? = Session.runs.value.firstOrNull { it.key == key }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /**
     * The watched runs, by key, each with its decisions for this period: made at start, gone at
     * stop, so nothing is left over from an earlier period.
     */
    private val watchers = LinkedHashMap<String, Watcher>()
    private var wakeLock: PowerManager.WakeLock? = null
    private var loop: Job? = null
    /**
     * The run whose notification is the service's own. Android gives a service only one, and removes
     * it when the service takes another: it stays the same until its run is over and its alarm, if
     * any, is answered.
     */
    private var foregroundKey: String? = null
    /**
     * Runs whose notification is the main-zone alarm, with when it rang (elapsedRealtime). The
     * checks don't update it (that would stop the sound) for [RING_MS]; then it goes back to the
     * tracking line by itself, as the app can't tell when the sound was stopped with a volume key
     * or by pulling the shade down (seen 2026-11-18).
     */
    private val ringing = HashMap<String, Long>()
    /** Runs just started: their first check tells whether BusPlanner has a vehicle at all. */
    private val firstCheck = HashSet<String>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
        // A street found after its check: the tracking line shows it at once, in silence. A
        // ringing alarm is left alone (showStatus), as an update would stop its sound.
        scope.launch {
            Session.streetFound.collect { key ->
                if (key !in watchers) return@collect
                val run = runOf(key) ?: return@collect
                Session.status.value[key]?.let { showStatus(run, it) }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val key = intent?.getStringExtra(EXTRA_RUN)
        val run = key?.let { runOf(it) }
        when (intent?.action) {
            ACTION_START -> if (run != null) start(run)
            // From the Alarm switch (Session.setAlarm), which already saved the choice.
            ACTION_STOP -> if (key != null) {
                // Turning the switch off answers a ringing alarm too.
                ringing.remove(key)
                stop(key, "Alarm switch turned off", byUser = true)
            }
            // Turn off on the tracking notification: same as the switch.
            ACTION_STOP_WATCHING -> if (key != null) {
                if (run != null) Session.setAlarm(this, run, false) else stop(key, "turned off from the notification", byUser = true)
            }
            // Silence, or the run's notification opened or cleared (swipe, Clear all): a ringing alarm
            // is answered, the tracking line comes back and watching goes on.
            ACTION_SILENCE -> if (key != null) {
                if (ringing.contains(key)) AppLog.log("$key: alarm answered, monitoring goes on")
                backToTracking(key, run)
            }
            ACTION_ACKNOWLEDGE -> if (key != null) {
                AppLog.log("$key: outage acknowledged")
                watchers[key]?.acknowledgeOutage()
                getSystemService(NotificationManager::class.java).cancel(outageId(key))
            }
        }
        // Not when a start is on its way, as when a notification opens the app in the middle of a period.
        if (watchers.isEmpty()) stopSelf(startId)
        return START_NOT_STICKY
    }

    /**
     * The run's notification goes back to the silent tracking line, which stops the alarm's
     * sound. When the run is no longer watched (the alarm was left behind at the end of
     * monitoring), it is removed.
     */
    private fun backToTracking(key: String, run: Run?) {
        ringing.remove(key)
        val nm = getSystemService(NotificationManager::class.java)
        if (key in watchers && run != null) {
            nm.notify(runNotificationId(key), tracking(run))
        } else {
            // The service's own can't be cancelled: Android removes it as another run's takes over.
            if (key == foregroundKey) watchers.keys.firstNotNullOfOrNull { runOf(it) }?.let { promote(it) }
            nm.cancel(runNotificationId(key))
        }
    }

    /** Shows the run's latest status, unless its notification is the alarm that just rang. */
    private fun showStatus(run: Run, status: RunStatus) {
        val rang = ringing[run.key]
        if (rang != null) {
            if (SystemClock.elapsedRealtime() - rang < RING_MS) return
            AppLog.log("${run.key}: alarm rang ${RING_MS / 1000} s, back to the tracking line")
            ringing.remove(run.key)
        }
        getSystemService(NotificationManager::class.java).notify(runNotificationId(run.key), notification(run, status))
    }

    private fun start(run: Run) {
        val now = LocalDateTime.now()
        val period = run.periodOn(now.toLocalDate())
        if (period == null || now !in period) {
            // Only the Alarm switch, the automatic start and the app's catch-up start a run, all
            // inside its period. Android still wants startForeground after startForegroundService,
            // unless the service already has its notification.
            AppLog.log("${run.key} not started: outside its monitoring period")
            if (foregroundKey == null) {
                promote(run)
                stopForeground(STOP_FOREGROUND_REMOVE)
                foregroundKey = null
                stopSelf()
            }
            return
        }
        // First: the phone may sleep again right after the automatic start's alarm. Taken later,
        // the start took 40 to 60 s on 2026-11-30 and 2026-12-01 (0 s on 2026-11-27).
        acquireWakeLock()
        // A new period starts with a new login: the session left from earlier may be gone on the server.
        if (watchers.isEmpty()) Session.renewLogin("monitoring period start")
        // Stops at the period's end, or later after a BusPlanner delay notice (checkNotices).
        val watcher = Watcher(run, Session.zones.value, Session.schools.value, period, SessionMarks(this, run.key))
        watchers[run.key] = watcher
        Session.setWatchEnd(run.key, period.end)
        ringing.remove(run.key)
        firstCheck += run.key
        Session.setPastStop(run.key, false)
        watcher.started.forEach { AppLog.log(it) }
        if (foregroundKey == null || foregroundKey == run.key) promote(run, "Starting…")
        else getSystemService(NotificationManager::class.java).notify(runNotificationId(run.key), tracking(run, "Starting…"))
        Session.setActive(watchers.keys.toSet())
        AppLog.log("monitoring ${run.key} started, until ${watcher.until.toLocalTime().withNano(0)}")
        if (loop?.isActive != true) loop = scope.launch { poll() }
        rescanIfDue(applicationContext)
    }

    /**
     * Ends watching a run. [byUser]: the Alarm switch was turned off (Session.setAlarm saved it);
     * otherwise it ended by itself and the switch moves on to the run's next period.
     */
    private fun stop(key: String, reason: String, byUser: Boolean = false) {
        val watcher = watchers.remove(key)
        if (watcher != null) {
            AppLog.log("monitoring $key stopped: $reason")
            if (!byUser) Session.markEnded(this, key, watcher.periodStart)
        }
        Session.setPastStop(key, false)
        Session.setWatchEnd(key, null)
        // The notice stays on the run's card for the rest of the day.
        Session.setActive(watchers.keys.toSet())
        // An alarm that just rang stays until answered, even once watching has ended (a dropoff run
        // can end at the next check after the bus entered the zone). An older one goes away in
        // silence: keeping it would make Android ring it again (seen 2026-11-18 at 7:55).
        val rang = ringing.remove(key)
        val keepAlarm = rang != null && SystemClock.elapsedRealtime() - rang < RING_MS
        if (keepAlarm) AppLog.log("$key: alarm just rang, left until answered")
        val next = watchers.keys.firstNotNullOfOrNull { runOf(it) }
        if (next == null) {
            // Another run's alarm can still be the service's own: it stays too.
            stopForeground(if (keepAlarm || foregroundKey != key) STOP_FOREGROUND_DETACH else STOP_FOREGROUND_REMOVE)
            foregroundKey = null
        } else if (foregroundKey == key && !keepAlarm) {
            promote(next)
        }
        if (!keepAlarm) getSystemService(NotificationManager::class.java).cancel(runNotificationId(key))
        // The heads-up is only about this trip: it goes away with it, whatever ended watching.
        getSystemService(NotificationManager::class.java).cancel(headsUpId(key))
        // Otherwise the outage warning stays until acknowledged: the bus may have come unseen.
        if (byUser) getSystemService(NotificationManager::class.java).cancel(outageId(key))
        if (watchers.isEmpty()) {
            loop?.cancel()
            releaseWakeLock()
            stopSelf()
        }
    }

    /** Keeps the processor awake while a run is monitored, so the 30 s polling goes on with the screen off. */
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BusTracker:monitoring")
            .apply { acquire(MAX_WAKE_MS) }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    /** The run's tracking line as last known, or with [text] when nothing is known yet. */
    private fun tracking(run: Run, text: String = "") = notification(run, Session.status.value[run.key] ?: RunStatus(null, text, null))

    private fun promote(run: Run, text: String = "") {
        val id = runNotificationId(run.key)
        // Its alarm goes on ringing.
        val alarm = if (run.key in ringing) getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull { it.id == id }?.notification else null
        startForeground(id, alarm ?: tracking(run, text), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        foregroundKey = run.key
    }

    private suspend fun poll() {
        try {
            pollRounds()
        } catch (_: LoginFailed) {
            // A refused password must not be retried every 30 s.
            loginRefused()
        } finally {
            Session.setNextCheck(null)
        }
    }

    private suspend fun pollRounds() {
        var manual = false
        while (scope.isActive && watchers.isNotEmpty()) {
            Session.setNextCheck(null)
            val now = LocalDateTime.now()
            for (key in watchers.keys.toList()) {
                val run = runOf(key)
                if (run == null) {
                    stop(key, "run no longer on the account after a rescan, see Changes")
                    continue
                }
                applyEvents(run, watchers.getValue(key).beforeCheck(run, now))
                if (key !in watchers) continue
                val status = Session.poll(this, run, manual)
                watchers[key]?.let { applyEvents(run, listOfNotNull(it.outage(run, Session.zones.value, !status.kept, LocalDateTime.now())), status) }
                watchers[key]?.let { applyEvents(run, it.check(run, Session.zones.value, status.reading, status.kept), status) }
                if (key in watchers) {
                    showStatus(run, status)
                    if (firstCheck.remove(key)) warnIfNoVehicle(run, status)
                }
            }
            checkNotices()
            if (watchers.isEmpty()) break
            // A tap on the map's Refresh during the round was for this round: drop it.
            while (Session.checkNowRequests.tryReceive().isSuccess) Unit
            Session.setNextCheck(SystemClock.elapsedRealtime() + POLL_MS)
            // The map's Refresh starts the next round now, and the 30 s from there.
            manual = withTimeoutOrNull(POLL_MS) { Session.checkNowRequests.receive() } != null
        }
    }

    /**
     * Applies what the run's [Watcher] decided, in order: the Log line, then the sound, the
     * notification or the end of watching. [status]: the check the events come from, for the
     * notification's text.
     */
    private fun applyEvents(run: Run, events: List<WatchEvent>, status: RunStatus? = null) {
        val nm = getSystemService(NotificationManager::class.java)
        val bus = status?.reading?.runLabel?.substringBefore(' ') ?: run.bus
        for (event in events) {
            event.line(run.key)?.let { AppLog.log(it) }
            when (event) {
                is WatchEvent.PeriodChanged -> Session.setWatchEnd(run.key, event.end)
                is WatchEvent.Delayed -> Session.setWatchEnd(run.key, event.end)
                // Being in the zone is the whole news: no street, which isn't known yet anyway.
                is WatchEvent.HeadsUp -> nm.notify(headsUpId(run.key), headsUpAlert(this, run.key, "$bus entered ${event.zone.name}"))
                // The alarm rings until answered, for [RING_MS] at most, or until the bus leaves the zone.
                is WatchEvent.Ring -> {
                    // The alarm takes over from the heads-up, and from an outage now over: they go away.
                    nm.cancel(headsUpId(run.key))
                    nm.cancel(outageId(run.key))
                    // In place of the tracking notification: one notification per run, not two.
                    ringing[run.key] = SystemClock.elapsedRealtime()
                    nm.notify(runNotificationId(run.key), zoneAlert(this, run.key, "$bus entered ${event.zone.name}", status?.line.orEmpty()))
                }
                is WatchEvent.LeftMainZone -> {
                    // Past the stop: the status line drops the distance to it from the next check.
                    Session.setPastStop(run.key, true)
                    // The alarm was about the bus being in the zone: it goes away with it.
                    if (run.key in ringing) {
                        AppLog.log("${run.key}: alarm removed, the bus left the zone")
                        backToTracking(run.key, run)
                    }
                }
                is WatchEvent.Outage -> {
                    val cause = status?.line.orEmpty().removePrefix("Error: ")
                    postOutage(
                        this, run.key, "${run.bus}: no alarm while BusPlanner can't be read",
                        "No bus position since ${clock(event.since)} ($cause). Watch for the bus yourself; the app keeps trying.",
                    )
                }
                is WatchEvent.Parked -> Session.markParked(this, event.school.name, event.spot, pm = run.isPm)
                is WatchEvent.End -> stop(run.key, event.reason)
                is WatchEvent.PeriodOver -> stop(run.key, "monitoring period ended")
                is WatchEvent.HeadsUpAlreadySounded, is WatchEvent.BlockedBeforeHeadsUp, is WatchEvent.AlreadyRang -> Unit
            }
        }
    }

    /** The ids of the last answer from the alerts page, to log it only when it changes. */
    private var lastNotices: Set<String>? = null

    /**
     * BusPlanner's transportation alerts, once per round of checks: each new notice about a
     * monitored bus sounds once. A failure is only logged; monitoring goes on.
     */
    private suspend fun checkNotices() {
        val runs = watchers.keys.mapNotNull { runOf(it) }
        if (runs.isEmpty()) return
        val all = Session.fetchNotices(this) ?: return
        val ids = all.map { it.id }.toSet()
        if (ids != lastNotices) {
            lastNotices = ids
            AppLog.log("bus alerts: ${all.size} today" + all.joinToString("") { "\n  ${it.routeRun} · ${it.created} · ${it.action} · ${it.comment}" })
        }
        val store = Store(this)
        val seen = store.seenNotices
        val on = AppSettings(this).busNotices
        for (run in runs) {
            val notice = runNotice(all, run, seen)
            notice.leftOut.forEach { AppLog.log("${run.key}: BusPlanner $it") }
            val latest = notice.current
            Session.setNotice(run.key, latest)
            if (latest == null) continue
            applyDelay(run, latest)
            if (!notice.isNew) continue
            if (!on) {
                AppLog.log("${run.key}: BusPlanner notice \"${latest.action}\" not sounded (turned off in Settings)")
                continue
            }
            AppLog.log("${run.key}: BusPlanner notice \"${latest.action}\" posted ${latest.created}, sounding once")
            // One notification per run: a newer notice takes the older one's place in the shade.
            getSystemService(NotificationManager::class.java).notify(noticeId(run.key), noticeAlert(this, run.key, latest))
        }
        store.seenNotices = seenNotices(seen, all, runs)
    }

    /** A "Delayed N minutes" notice moves the end of watching (DESIGN.md §7.3). */
    private fun applyDelay(run: Run, alert: BusAlert) {
        val minutes = delayMinutes(alert.action) ?: return
        val event = watchers[run.key]?.delay(run, minutes) ?: return
        applyEvents(run, listOf(event))
    }

    /** One notification when monitoring starts while BusPlanner has no vehicle for the run. */
    private fun warnIfNoVehicle(run: Run, status: RunStatus) {
        if (!AppSettings(this).noVehicleWarning) return
        val r = status.reading ?: return
        val message = r.bulletin ?: return
        if (r.busLat != null) return
        AppLog.log("${run.key}: no vehicle at monitoring start, warning posted")
        // A tap opens the app on the run list, where the run's card says "No vehicle".
        postBusAlert(this, run.key.hashCode() + 2, "${run.bus}: BusPlanner reports no vehicle", message)
    }

    /** BusPlanner refused the login, the same for every run. No alarm can ring any more: say so. */
    private fun loginRefused() {
        val keys = watchers.keys.toList()
        for (key in keys) {
            stop(key, "login refused")
            // This notification says more.
            getSystemService(NotificationManager::class.java).cancel(outageId(key))
        }
        postOutage(
            this, LOGIN_KEY, "Watching stopped: BusPlanner login refused",
            "No alarm for ${keys.joinToString()}. Log out, then log in again, with the new password if it changed.", SCREEN_BUSPLANNER,
        )
    }

    private fun notification(run: Run, status: RunStatus): Notification {
        val open = openAppIntent(this, run.key.hashCode()) { putExtra(EXTRA_RUN, run.key) }
        val stopWatching = serviceIntent(this, ACTION_STOP_WATCHING, run.key)
        // Cleared by the user (Android 14+ lets them): it comes back, watching goes on.
        val silence = serviceIntent(this, ACTION_SILENCE, run.key)
        return Notification.Builder(this, WATCHING_CHANNEL)
            .setSmallIcon(R.drawable.ic_bus)
            .setContentTitle(status.reading?.runLabel ?: run.key)
            .setContentText(status.line)
            .setContentIntent(open)
            .setDeleteIntent(silence)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(null, "Open map", open).build())
            .addAction(Notification.Action.Builder(null, "Stop watching", stopWatching).build())
            .build()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        for (key in watchers.keys.toList()) stop(key, "Android's foreground time limit reached")
    }

    override fun onDestroy() {
        scope.cancel()
        releaseWakeLock()
        watchers.clear()
        Session.setActive(emptySet())
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "io.github.anderewrey.bustracker.START"
        const val ACTION_STOP = "io.github.anderewrey.bustracker.STOP"
        const val ACTION_SILENCE = "io.github.anderewrey.bustracker.SILENCE"
        const val ACTION_ACKNOWLEDGE = "io.github.anderewrey.bustracker.ACKNOWLEDGE"
        const val ACTION_STOP_WATCHING = "io.github.anderewrey.bustracker.STOP_WATCHING"

        fun start(context: Context, key: String) {
            context.startForegroundService(
                Intent(context, MonitorService::class.java).setAction(ACTION_START).putExtra(EXTRA_RUN, key)
            )
        }

        /** The app was opened from one of the run's notifications: that answers its alarm. */
        fun silence(context: Context, key: String) {
            context.startService(Intent(context, MonitorService::class.java).setAction(ACTION_SILENCE).putExtra(EXTRA_RUN, key))
        }

        /** The app was opened from the run's outage warning. */
        fun acknowledgeOutage(context: Context, key: String) {
            context.startService(Intent(context, MonitorService::class.java).setAction(ACTION_ACKNOWLEDGE).putExtra(EXTRA_RUN, key))
        }

        fun stop(context: Context, key: String) {
            context.startService(Intent(context, MonitorService::class.java).setAction(ACTION_STOP).putExtra(EXTRA_RUN, key))
        }
    }
}
