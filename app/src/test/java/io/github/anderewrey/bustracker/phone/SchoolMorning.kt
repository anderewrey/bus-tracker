// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import io.github.anderewrey.bustracker.Session
import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.data.SchoolFix
import io.github.anderewrey.bustracker.data.SchoolStore
import io.github.anderewrey.bustracker.data.Store
import io.github.anderewrey.bustracker.data.Zone
import io.github.anderewrey.bustracker.data.ZoneStore
import io.github.anderewrey.bustracker.monitor.MonitorService
import io.github.anderewrey.bustracker.monitor.Scheduler
import io.github.anderewrey.bustracker.portal.FakePortal
import org.junit.rules.ExternalResource
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.Security
import java.security.cert.Certificate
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

/** The sound goes on until the user answers. */
internal val Notification.rings get() = flags and Notification.FLAG_INSISTENT != 0

/**
 * A morning on the simulated phone: the app's own automatic start and MonitorService, with
 * [portal] as BusPlanner. A test says what time it is and where the bus is, check after check.
 */
class SchoolMorning(private val portal: FakePortal) : ExternalResource() {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val manager get() = app.getSystemService(NotificationManager::class.java)
    private lateinit var service: ServiceController<MonitorService>
    private val realZone = TimeZone.getDefault()
    private lateinit var day: LocalDate

    /** Titles of the notifications in the shade. */
    val shown get() = manager.activeNotifications.map { it.notification.extras.getString(Notification.EXTRA_TITLE) }
    /** Title of the alarm that rings; null in silence. */
    val ringing get() = manager.activeNotifications.map { it.notification }.singleOrNull { it.rings }?.extras?.getString(Notification.EXTRA_TITLE)
    val watching get() = Session.active.value.isNotEmpty()

    /** The end of watching the app shows, "08:03"; null when it isn't watching. */
    val watchingUntil get() = Session.watchEnd.value.values.singleOrNull()?.toLocalTime()?.toString()

    /** When Android will start watching: from the alarm the app set, so ask before the clock moves again. */
    val nextStart: String
        get() {
            val at = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.single().triggerAtMs
            val local = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDateTime()
            return "${if (local.toLocalDate() == day) "today" else if (local.toLocalDate() == day.plusDays(1)) "tomorrow" else "$local"} ${local.toLocalTime()}"
        }

    /** The user is logged in and [run] is set up; it is 6:50 AM. */
    fun prepare(run: Run, zones: List<Zone>, school: SchoolFix) {
        clock("6:50")
        Store(app).saveLogin(portal.client.base, FakePortal.USER, FakePortal.PASSWORD)
        Store(app).runs = listOf(run)
        // No rescan during the trip.
        Store(app).lastScan = day
        ZoneStore(app).zones = zones
        SchoolStore(app).fixes = mapOf(school.name to school)
        Session.init(app)
        Scheduler.reschedule(app)
    }

    /** At [time], Android fires the start alarm the app set, and the first check sees the bus at [bus]. */
    fun startsAt(time: String, bus: Pair<Double, Double>) {
        val alarm = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.single()
        check(time, bus) {
            @Suppress("DEPRECATION") // Robolectric has no other way to it.
            alarm.operation!!.send()
            shadowOf(Looper.getMainLooper()).idle()
            runService()
        }
    }

    /** The next 30 s check, at [time] on the phone's clock: the bus is at [bus]. */
    fun check(time: String, bus: Pair<Double, Double>) = check(time, bus) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30)) }

    private fun check(time: String, bus: Pair<Double, Double>, begin: () -> Unit) {
        clock(time)
        portal.bus = bus
        portal.updated = LocalTime.now().format(DateTimeFormatter.ofPattern("h:mm:ss a", Locale.US))
        begin()
        // The portal answers on another thread: until the check is over, and the next one or the end is set.
        val limit = System.nanoTime() + Duration.ofSeconds(20).toNanos()
        while (watching && Session.nextCheck.value == null) {
            if (System.nanoTime() > limit) throw AssertionError("the check at $time didn't end")
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(1)
        }
    }

    /** The user taps [button] on a notification. */
    fun tap(button: String) {
        manager.activeNotifications.flatMap { it.notification.actions.orEmpty().toList() }.single { it.title == button }.actionIntent.send()
        runService()
    }

    /** The user opens the app, which starts a run that should be watched and isn't. */
    fun openApp() {
        Session.catchUp(app)
        runService()
    }

    /** The user clears the notification titled [title]. */
    fun clear(title: String) = manager.activeNotifications
        .single { it.notification.extras.getString(Notification.EXTRA_TITLE) == title }.let { manager.cancel(it.tag, it.id) }

    /** Gives the service what the app asked it: the simulated phone only notes it. */
    @Suppress("DEPRECATION")
    private fun runService() {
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

    override fun before() {
        Security.addProvider(PasswordSafe())
        // The simulated phone starts without a network.
        val network = ShadowNetworkCapabilities.newInstance()
        shadowOf(network).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        app.getSystemService(ConnectivityManager::class.java).let { shadowOf(it).setNetworkCapabilities(it.activeNetwork, network) }
        service = Robolectric.buildService(MonitorService::class.java).create()
    }

    override fun after() {
        service.destroy()
        Security.removeProvider(PasswordSafe.NAME)
        TimeZone.setDefault(realZone)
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
