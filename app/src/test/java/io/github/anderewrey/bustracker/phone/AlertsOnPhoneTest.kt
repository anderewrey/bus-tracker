// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.media.AudioAttributes
import io.github.anderewrey.bustracker.MainActivity
import io.github.anderewrey.bustracker.monitor.EXTRA_RUN
import io.github.anderewrey.bustracker.monitor.MonitorService
import io.github.anderewrey.bustracker.monitor.Ringing
import io.github.anderewrey.bustracker.monitor.channelId
import io.github.anderewrey.bustracker.monitor.ensureChannels
import io.github.anderewrey.bustracker.monitor.setQuietOverride
import io.github.anderewrey.bustracker.monitor.testHeadsUp
import io.github.anderewrey.bustracker.monitor.testNotice
import io.github.anderewrey.bustracker.monitor.testRing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** The alerts as Android gets them on a simulated phone: how they sound, and what answers them. */
@RunWith(RobolectricTestRunner::class)
class AlertsOnPhoneTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val manager get() = app.getSystemService(NotificationManager::class.java)
    private val shown get() = manager.activeNotifications.map { it.notification }

    private val Notification.buttons get() = actions.orEmpty().map { it.title.toString() }

    /** The user acts on a notification; the service then does what it was asked, if anything. */
    private fun tap(intent: PendingIntent) {
        intent.send()
        shadowOf(app).nextStartedActivity?.let { Robolectric.buildActivity(MainActivity::class.java, it).create() }
        shadowOf(app).nextStartedService?.let { Robolectric.buildService(MonitorService::class.java, it).create().startCommand(0, 1) }
    }

    @Test
    fun theMainZoneRings() {
        testRing(app)
        assertTrue(shown.single().rings)
        assertEquals(listOf("Open map", "Silence"), shown.single().buttons)
        assertEquals(channelId(app, Ringing.MAIN_ZONE), shown.single().channelId)
    }

    @Test
    fun aNoticeSoundsOnce() {
        testNotice(app)
        assertFalse(shown.single().rings)
        assertEquals(emptyList<String>(), shown.single().buttons)
        assertEquals(channelId(app, Ringing.NOTICE), shown.single().channelId)
    }

    @Test
    fun aHeadsUpSoundsOnce() {
        testHeadsUp(app)
        assertFalse(shown.single().rings)
        assertEquals(channelId(app, Ringing.HEADS_UP), shown.single().channelId)
    }

    @Test
    fun silenceStopsTheAlarm() {
        testRing(app)
        tap(shown.single().actions.single { it.title == "Silence" }.actionIntent)
        assertEquals(0, shown.size)
    }

    @Test
    fun openingTheAlarmStopsIt() {
        testRing(app)
        tap(shown.single().contentIntent)
        assertEquals(0, shown.size)
    }

    /** The simulated phone doesn't swipe: only what the app does after it is checked. */
    @Test
    fun aSwipedAlarmStaysAway() {
        testRing(app)
        tap(shown.single().deleteIntent)
        assertEquals(0, shown.size)
    }

    /** A notice outlived the app: opening it also starts to watch the run, just after this answer to no alarm. */
    @Test
    fun anAnswerDoesNotStopTheStartThatFollows() {
        val service = Robolectric.buildService(MonitorService::class.java, Intent(MonitorService.ACTION_SILENCE).putExtra(EXTRA_RUN, "test")).create()
        service.startCommand(0, 7)
        assertEquals("stops only if nothing was asked since", 7, shadowOf(service.get()).stopSelfId)
    }

    @Test
    fun aNoticeOpensItsRun() {
        testNotice(app)
        shown.single().contentIntent.send()
        assertEquals("test", shadowOf(app).nextStartedActivity.getStringExtra(EXTRA_RUN))
    }

    @Test
    fun quietModeOverrideMakesEverySoundAnAlarm() {
        fun usages() = Ringing.entries.map { manager.getNotificationChannel(channelId(app, it)).audioAttributes.usage }.distinct()
        ensureChannels(app)
        assertEquals(listOf(AudioAttributes.USAGE_NOTIFICATION), usages())
        setQuietOverride(app, true)
        assertEquals(listOf(AudioAttributes.USAGE_ALARM), usages())
    }
}
