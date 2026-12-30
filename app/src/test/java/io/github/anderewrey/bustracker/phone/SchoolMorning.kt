// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import io.github.anderewrey.bustracker.MainActivity
import io.github.anderewrey.bustracker.Session
import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.data.SchoolFix
import io.github.anderewrey.bustracker.data.SchoolStore
import io.github.anderewrey.bustracker.data.STORE_FILE
import io.github.anderewrey.bustracker.data.Store
import io.github.anderewrey.bustracker.data.Zone
import io.github.anderewrey.bustracker.data.ZoneRole
import io.github.anderewrey.bustracker.data.ZoneStore
import io.github.anderewrey.bustracker.monitor.MonitorService
import io.github.anderewrey.bustracker.monitor.Scheduler
import io.github.anderewrey.bustracker.monitor.StartAlarmReceiver
import io.github.anderewrey.bustracker.net.StopRow
import io.github.anderewrey.bustracker.net.Student
import io.github.anderewrey.bustracker.portal.FakePortal
import org.junit.rules.ExternalResource
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowService
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.Security
import java.security.cert.Certificate
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import java.util.Locale
import java.util.TimeZone
import javax.crypto.spec.SecretKeySpec

/** Around the stop of the made-up runs. */
internal val home = Zone("home", "Home zone", ZoneRole.MAIN, listOf(44.7365 to -63.3065, 44.7393 to -63.3065, 44.7393 to -63.3028, 44.7365 to -63.3028))

/** Where the bus is. */
internal val onItsWay = 44.7388 to -63.3168
internal val atTheStop = 44.7384 to -63.3055
internal val pastTheStop = 44.7420 to -63.3010
internal val atSchool = 44.7440 to -63.2990

/** The run of a morning at [home], watched every day as the tests also run on weekends. */
internal fun morningRun(bus: String = "B101", time: String = "7:33 AM", child: String = FakePortal.CHILD) = Run(
    "$bus AM", bus, "AM Pickup", time, "123 THIS ST", 44.7379, -63.3051, listOf(Student(child)),
    mainZone = "home", school = "Sample School", days = DayOfWeek.entries.toSet(),
)

/** The stops of [morningRun] as BusPlanner lists them. */
internal fun morningStops(bus: String = "B101", address: String = "123 THIS ST") = listOf(
    StopRow("AM Pickup", "7:33 AM", address, bus, 44.7379, -63.3051),
    StopRow("AM Dropoff", "7:51 AM", "Sample School", bus, null, null),
)

/** Forgets what other tests left in memory. */
internal fun forgetOtherTests(app: Application) {
    Session.logout(app)
    Session.setActive(emptySet())
}

/** The user is logged in and has [runs], for a screen that never asks BusPlanner anything. */
internal fun showRuns(app: Application, runs: List<Run>) {
    app.getSharedPreferences(STORE_FILE, Context.MODE_PRIVATE).edit().putString("password", "never read").commit()
    Store(app).runs = runs
    Session.init(app)
}

/** Where Java finds the certificates to trust. */
private const val TRUSTED = "javax.net.ssl.trustStore"

/** The sound goes on until the user answers. */
internal val Notification.rings get() = flags and Notification.FLAG_INSISTENT != 0

/**
 * A morning on the simulated phone: the app's own automatic start and MonitorService, with
 * [portal] as BusPlanner. A test says what time it is and where the bus is, check after check.
 */
class SchoolMorning(private val portal: FakePortal) : ExternalResource() {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val manager get() = app.getSystemService(NotificationManager::class.java)
    private val alarms get() = app.getSystemService(AlarmManager::class.java)
    /** The one alarm the app set: the next automatic start. */
    private val startAlarm get() = shadowOf(alarms).scheduledAlarms.singleOrNull()
    @Suppress("DEPRECATION") // Robolectric has no other way to it.
    private val startIntent get() = startAlarm!!.operation!!
    private lateinit var service: ServiceController<MonitorService>
    private val realZone = TimeZone.getDefault()
    private val realTrust: String? = System.getProperty(TRUSTED)
    private val realHandler = Thread.getDefaultUncaughtExceptionHandler()
    /** What would have stopped the app on a real phone. */
    @Volatile private var crash: Throwable? = null
    private lateinit var day: LocalDate

    /** The text under the title of the notification titled [title]. */
    fun textOf(title: String) = titled(title).notification.extras.getString(Notification.EXTRA_TEXT)
    private fun titled(title: String) = manager.activeNotifications.single { it.notification.extras.getString(Notification.EXTRA_TITLE) == title }
    /** Titles of the notifications in the shade. */
    val shown get() = manager.activeNotifications.map { it.notification.extras.getString(Notification.EXTRA_TITLE) }
    /** Titles of the alarms that ring. */
    val ringing get() = manager.activeNotifications.map { it.notification }.filter { it.rings }.map { it.extras.getString(Notification.EXTRA_TITLE) }
    /** Title of the notification that keeps the service running: the user can't remove it, nor the app cancel it. */
    val servicesOwn get() = shadowOf(service.get()).lastForegroundNotification?.extras?.getString(Notification.EXTRA_TITLE)
    /** The runs being watched. */
    val watching get() = Session.active.value

    /** The end of watching the app shows for [run], "08:03"; null when it isn't watched. */
    fun watchingUntil(run: Run) = Session.watchEnd.value[run.key]?.toLocalTime()?.toString()

    /** When Android will start watching, null when nothing is set: from the alarm the app set, so ask before the clock moves again. */
    val nextStart: String?
        get() {
            val local = Instant.ofEpochMilli((startAlarm ?: return null).triggerAtMs).atZone(ZoneId.systemDefault()).toLocalDateTime()
            return "${if (local.toLocalDate() == day) "today" else if (local.toLocalDate() == day.plusDays(1)) "tomorrow" else "$local"} ${local.toLocalTime()}"
        }

    /** The app was just installed; it is 6:50 AM. */
    fun justInstalled() = clock("6:50")

    /** The user is logged in and [runs] are set up; it is 6:50 AM. */
    fun prepare(runs: List<Run>, zones: List<Zone>) {
        clock("6:50")
        Store(app).saveLogin(portal.client.base, FakePortal.USER, FakePortal.PASSWORD)
        Store(app).runs = runs
        // No rescan during the trip.
        Store(app).lastScan = day
        ZoneStore(app).zones = zones
        SchoolStore(app).fixes = mapOf("Sample School" to SchoolFix("Sample School", atSchool.first, atSchool.second))
        Session.init(app)
        Scheduler.reschedule(app)
    }

    /** At [time], Android fires the start alarm the app set, and the next check sees the buses at [buses], in the order of the runs. */
    fun startsAt(time: String, vararg buses: Pair<Double, Double>?) {
        val start = startIntent
        check(time, buses) {
            start.send()
            shadowOf(Looper.getMainLooper()).idle()
            runService()
        }
    }

    /** As [startsAt], and the day's rescan finds [pickup] instead of the stop the app knows. */
    fun startsWithNewStop(time: String, pickup: StopRow, vararg buses: Pair<Double, Double>?) {
        Store(app).lastScan = null
        portal.stops = listOf(pickup, StopRow("AM Dropoff", "7:51 AM", "Sample School", pickup.route, null, null))
        startsAt(time, *buses)
        waitUntil("the stops are read again") { "Bus schedule changed" in shown }
    }

    /** The next 30 s check, at [time] on the phone's clock: the buses are at [buses], in the order of the runs. */
    fun check(time: String, vararg buses: Pair<Double, Double>?) = check(time, buses) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30)) }

    private fun check(time: String, buses: Array<out Pair<Double, Double>?>, begin: () -> Unit) {
        clock(time)
        portal.buses = Session.runs.value.map { it.students.first().guid }.zip(buses).toMap()
        portal.updated = LocalTime.now().format(DateTimeFormatter.ofPattern("h:mm:ss a", Locale.US))
        begin()
        // Until the check is over, and the next one or the end is set.
        waitUntil("the check at $time is over") { watching.isEmpty() || Session.nextCheck.value != null }
    }

    /** The portal answers on another thread, then the app goes on with its answer: until [done]. */
    fun waitUntil(what: String, done: () -> Boolean) {
        val limit = System.nanoTime() + Duration.ofSeconds(20).toNanos()
        while (!done()) {
            if (System.nanoTime() > limit) throw AssertionError("waited too long until $what")
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(1)
        }
    }

    /** The user taps [button] on the notification titled [on]. */
    fun tap(button: String, on: String) {
        titled(on).notification.actions.single { it.title == button }.actionIntent.send()
        runService()
    }

    /** The user turns the bell of [run] on. */
    fun bellOn(run: Run) {
        Session.setAlarm(app, run, true)
        runService()
    }

    /** What Android opens when the user taps the notification titled [title], not one of its buttons. */
    fun opens(title: String): Intent {
        titled(title).notification.contentIntent.send()
        return shadowOf(app).nextStartedActivity
    }

    /** At [time], Android fires the start alarm but refuses to start the service, as when it saves the battery. */
    fun startIsRefusedAt(time: String) {
        val start = startIntent
        clock(time)
        val refusing = object : ContextWrapper(app) {
            override fun startForegroundService(service: Intent) = throw IllegalStateException("not allowed in the background")
        }
        StartAlarmReceiver().onReceive(refusing, shadowOf(start).savedIntent)
    }

    /** The user opens the app, which starts a run that should be watched and isn't. */
    fun openApp() {
        Robolectric.buildActivity(MainActivity::class.java).use { it.setup() }
        runService()
    }

    /** The user opens the app at [time], and the check it starts sees the buses at [buses]. */
    fun opensAppAt(time: String, vararg buses: Pair<Double, Double>?) = check(time, buses) { openApp() }

    /** The phone was off and starts at [time]: Android forgot the start alarm. */
    fun turnedOnAt(time: String) {
        alarms.cancel(startIntent)
        clock(time)
        app.sendBroadcast(Intent(Intent.ACTION_BOOT_COMPLETED))
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The user clears the notification titled [title]: Android removes it, then tells the app if it asked. */
    fun clear(title: String) {
        val cleared = titled(title)
        manager.cancel(cleared.tag, cleared.id)
        cleared.notification.deleteIntent?.send()
        runService()
    }

    /** Gives the service what the app asked it: the simulated phone only notes it. */
    @Suppress("DEPRECATION")
    fun runService() {
        while (true) service.withIntent(shadowOf(app).nextStartedService ?: return).startCommand(0, 1)
    }

    /** The phone's clock reads [time], always on the same day: its time zone moves, as the time itself can't. */
    private fun clock(time: String) {
        val now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MINUTES)
        val at = LocalTime.parse(time, DateTimeFormatter.ofPattern("H:mm"))
        // The day whose morning is at most 12 h away: a time zone can't go much further.
        if (!::day.isInitialized) day = (-1L..1L).map { now.toLocalDate().plusDays(it) }.minBy { Duration.between(now, it.atTime(at)).abs() }
        TimeZone.setDefault(TimeZone.getTimeZone(ZoneOffset.ofTotalSeconds(Duration.between(now, day.atTime(at)).seconds.toInt())))
    }

    /** Whether the phone has a network, or is in airplane mode for example. */
    fun online(on: Boolean) {
        val network = ShadowNetworkCapabilities.newInstance()
        if (on) shadowOf(network).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        app.getSystemService(ConnectivityManager::class.java).let { shadowOf(it).setNetworkCapabilities(it.activeNetwork, network) }
    }

    override fun before() {
        forgetOtherTests(app)
        Thread.setDefaultUncaughtExceptionHandler { _, e -> crash = e }
        Security.addProvider(PasswordSafe())
        // For every test, as the app keeps a connection's list from one to the next.
        System.setProperty(TRUSTED, FakePortal.trusted.path)
        // The simulated phone starts without a network.
        online(true)
        service = Robolectric.buildService(MonitorService::class.java).create()
    }

    override fun after() {
        service.destroy()
        Thread.setDefaultUncaughtExceptionHandler(realHandler)
        Security.removeProvider(PasswordSafe.NAME)
        TimeZone.setDefault(realZone)
        if (realTrust == null) System.clearProperty(TRUSTED) else System.setProperty(TRUSTED, realTrust)
        crash?.let { throw AssertionError("the app crashed", it) }
    }
}

/** Android removes the notification a service had when the service takes another one; Robolectric leaves it. */
@Implements(Service::class)
class OneForegroundNotification : ShadowService() {
    @Implementation
    override fun startForeground(id: Int, notification: Notification, type: Int) {
        if (isLastForegroundNotificationAttached && lastForegroundNotificationId != id) {
            RuntimeEnvironment.getApplication().getSystemService(NotificationManager::class.java).cancel(lastForegroundNotificationId)
        }
        super.startForeground(id, notification, type)
    }
}

/** Android's Keystore, which the simulated phone doesn't have: one key, always the same. */
class PasswordSafe : Provider(NAME, 1.0, "") {
    init {
        put("KeyStore.$NAME", OneKey::class.java.name)
    }

    class OneKey : KeyStoreSpi() {
        override fun engineGetKey(alias: String?, password: CharArray?): Key = SecretKeySpec(ByteArray(32), "AES")
        override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit
        override fun engineGetCertificateChain(alias: String?): Array<Certificate>? = null
        override fun engineGetCertificate(alias: String?): Certificate? = null
        override fun engineGetCreationDate(alias: String?): Date? = null
        override fun engineSetKeyEntry(alias: String?, key: Key?, password: CharArray?, chain: Array<out Certificate>?) = Unit
        override fun engineSetKeyEntry(alias: String?, key: ByteArray?, chain: Array<out Certificate>?) = Unit
        override fun engineSetCertificateEntry(alias: String?, cert: Certificate?) = Unit
        override fun engineDeleteEntry(alias: String?) = Unit
        override fun engineAliases(): Enumeration<String> = Collections.emptyEnumeration()
        override fun engineContainsAlias(alias: String?) = true
        override fun engineSize() = 1
        override fun engineIsKeyEntry(alias: String?) = true
        override fun engineIsCertificateEntry(alias: String?) = false
        override fun engineGetCertificateAlias(cert: Certificate?): String? = null
        override fun engineStore(stream: OutputStream?, password: CharArray?) = Unit
    }

    companion object {
        const val NAME = "AndroidKeyStore"
    }
}
