// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.app.Activity
import android.app.Application
import android.content.ClipboardManager
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import io.github.anderewrey.bustracker.AppLog
import io.github.anderewrey.bustracker.MainActivity
import io.github.anderewrey.bustracker.monitor.Ringing
import io.github.anderewrey.bustracker.monitor.ringSettings
import io.github.anderewrey.bustracker.portal.FakePortal
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/** The settings that go through Android's own pages, and the log's buttons. */
@RunWith(RobolectricTestRunner::class)
class SettingsTest {
    @get:Rule
    val screen = createEmptyComposeRule()
    @get:Rule(order = 0)
    val portal = FakePortal()
    @get:Rule(order = 1)
    val phone = SchoolMorning(portal)
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private lateinit var app: ActivityScenario<MainActivity>

    private val alarm get() = ringSettings(context, Ringing.MAIN_ZONE)

    @Before
    fun openSettings() {
        phone.prepare(listOf(morningRun()), listOf(home))
        app = ActivityScenario.launch(MainActivity::class.java)
        screen.tap("Settings ›")
    }

    @After
    fun close() = app.close()

    /** Android's page that the app just opened answers [answer]. */
    private fun androidAnswers(answer: Intent) {
        app.onActivity { shadowOf(it).receiveResult(shadowOf(it).nextStartedActivityForResult.intent, Activity.RESULT_OK, answer) }
        screen.waitForIdle()
    }

    /** The alarm, the heads-up and the notices each have their own sound. */
    @Test
    fun theAlarmsSoundIsChosenThenTheUsualOneComesBack() {
        val usual = Settings.System.DEFAULT_NOTIFICATION_URI
        val horn = Uri.parse("content://media/internal/audio/media/7")
        screen.tap("Change")
        androidAnswers(Intent().putExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, horn))
        assertEquals(horn, alarm.sound)
        assertEquals(usual, ringSettings(context, Ringing.HEADS_UP).sound)
        screen.tap("Use default")
        assertEquals(usual, alarm.sound)
    }

    @Test
    fun theAlarmsVibrationIsTurnedOff() {
        val y = screen.onAllNodesWithText("Vibration")[0].performScrollTo().fetchSemanticsNode().boundsInRoot.center.y
        screen.switchAt(y).performClick()
        screen.waitForIdle()
        assertFalse(alarm.vibrate)
        assertTrue(ringSettings(context, Ringing.HEADS_UP).vibrate)
    }

    /** To send with a problem report. */
    @Test
    fun theLogsAreExportedAndCopied() {
        AppLog.log("something to report")
        screen.tap("Debug")
        val file = Uri.parse("content://downloads/logs.zip")
        val written = ByteArrayOutputStream()
        shadowOf(context.contentResolver).registerOutputStream(file, written)
        screen.tap("Export")
        androidAnswers(Intent().setData(file))
        val zip = ZipInputStream(written.toByteArray().inputStream())
        val files = generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes().decodeToString() }
        assertEquals(AppLog.build, files.getValue("bustracker-build.txt").trim())
        assertTrue(files.filterKeys { it.startsWith("bustracker-log-") }.values.any { "something to report" in it })

        screen.tap("Copy")
        val copied = context.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text
        assertTrue(copied.startsWith(AppLog.build) && "something to report" in copied)
    }
}
