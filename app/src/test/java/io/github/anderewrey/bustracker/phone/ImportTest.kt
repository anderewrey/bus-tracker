// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import io.github.anderewrey.bustracker.ConfigExport
import io.github.anderewrey.bustracker.MainActivity
import io.github.anderewrey.bustracker.Session
import io.github.anderewrey.bustracker.data.AppSettings
import io.github.anderewrey.bustracker.data.EXPORT_PERMISSION
import io.github.anderewrey.bustracker.data.OFFICIAL_APP_ID
import io.github.anderewrey.bustracker.data.SchoolFix
import io.github.anderewrey.bustracker.data.SchoolStore
import io.github.anderewrey.bustracker.data.Store
import io.github.anderewrey.bustracker.data.ZoneStore
import io.github.anderewrey.bustracker.monitor.RingSettings
import io.github.anderewrey.bustracker.monitor.Ringing
import io.github.anderewrey.bustracker.monitor.remakeChannel
import io.github.anderewrey.bustracker.monitor.ringSettings
import io.github.anderewrey.bustracker.portal.FakePortal
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowContentResolver

/**
 * "Import from Bus Tracker" in a test build. The simulated phone has one app: it is first the
 * official one, whose answer is kept, then the test build that asks for it.
 */
@RunWith(RobolectricTestRunner::class)
class ImportTest {
    @get:Rule
    val screen = createEmptyComposeRule()
    @get:Rule(order = 0)
    val portal = FakePortal()
    @get:Rule(order = 1)
    val phone = SchoolMorning(portal)
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private lateinit var app: ActivityScenario<MainActivity>

    private val horn = Uri.parse("content://media/internal/audio/media/7")
    private val usual = Settings.System.DEFAULT_NOTIFICATION_URI
    private val officialRun = morningRun().copy(headsUpZone = "home", before = 45)
    private val ownRun = morningRun("B102", "7:48 AM")
    private lateinit var answer: Bundle

    /** The official app's side, as Android runs it. */
    private val exporter get() = Robolectric.buildContentProvider(ConfigExport::class.java).create(ProviderInfo().apply { authority = "$OFFICIAL_APP_ID.export" }).get()

    @Before
    fun bothApps() {
        phone.prepare(listOf(officialRun), listOf(home))
        AppSettings(context).showDistance = false
        remakeChannel(context, Ringing.MAIN_ZONE) { RingSettings(horn, vibrate = false) }
        shadowOf(context).grantPermissions(EXPORT_PERMISSION)
        answer = exporter.call("export", null, null)!!

        phone.prepare(listOf(ownRun), listOf(home.copy(id = "own", name = "Own zone")))
        // Nothing answers there.
        Store(context).saveLogin("http://127.0.0.1:9", "own@example.com", "own")
        SchoolStore(context).fixes = mapOf("Own School" to SchoolFix("Own School", 44.7, -63.3))
        AppSettings(context).showDistance = true
        remakeChannel(context, Ringing.MAIN_ZONE) { RingSettings(usual, vibrate = true) }
        Session.init(context)
    }

    @After
    fun close() = app.close()

    /** The official app answers with [official]; null: it isn't installed. Then the user opens Settings and taps Import, then [button]. */
    private fun import(official: (() -> Bundle?)?, button: String = "Import") {
        ShadowContentResolver.reset()
        if (official != null) ShadowContentResolver.registerProviderInternal("$OFFICIAL_APP_ID.export", OfficialApp(official))
        app = ActivityScenario.launch(MainActivity::class.java)
        screen.tap("Settings ›")
        screen.tap("Import from Bus Tracker")
        screen.onNodeWithText(button).performClick()
        screen.waitForIdle()
    }

    private fun assertOwnSetupKept() {
        assertEquals(listOf(ownRun), Store(context).runs)
        assertEquals(listOf("Own zone"), ZoneStore(context).zones.map { it.name })
        assertEquals("own@example.com" to "own", Store(context).let { it.email to it.password })
        assertEquals(setOf("Own School"), SchoolStore(context).fixes.keys)
        assertTrue(AppSettings(context).showDistance)
        assertEquals(RingSettings(usual, vibrate = true), ringSettings(context, Ringing.MAIN_ZONE))
    }

    @Test
    fun everythingIsCopied() {
        import({ answer })
        screen.waitFor(phone, "Imported: 1 runs, 1 zones.")
        val store = Store(context)
        assertEquals(listOf(officialRun), store.runs)
        assertEquals(listOf(home), ZoneStore(context).zones)
        assertEquals(listOf(portal.client.base, FakePortal.USER, FakePortal.PASSWORD), listOf(store.portal, store.email, store.password))
        assertEquals(setOf("Sample School"), SchoolStore(context).fixes.keys)
        assertEquals(false, AppSettings(context).showDistance)
        assertEquals(RingSettings(horn, vibrate = false), ringSettings(context, Ringing.MAIN_ZONE))
        assertEquals("the copied run's own time", "tomorrow 06:48", phone.nextStart)
    }

    /** The test build watches its own bus when the user imports. */
    @Test
    fun theBusWatchedStopsFirst() {
        phone.startsAt("7:18", onItsWay)
        assertEquals(setOf(ownRun.key), phone.watching)
        import({ answer })
        screen.waitFor(phone, "Imported")
        phone.runService()
        assertTrue(ownRun.key !in phone.watching)
    }

    @Test
    fun cancelChangesNothing() {
        import({ answer }, button = "Cancel")
        assertOwnSetupKept()
    }

    @Test
    fun withoutTheOfficialAppNothingChanges() {
        import(null)
        screen.waitFor(phone, "Bus Tracker isn't installed")
        assertOwnSetupKept()
    }

    @Test
    fun anOfficialAppThatRefusesChangesNothing() {
        import({ throw SecurityException("not the same key") })
        screen.waitFor(phone, "Bus Tracker refused: it is signed with another key.")
        assertOwnSetupKept()
    }

    /** The official app is a later version, which exports in another way. */
    @Test
    fun anotherFormatChangesNothing() {
        import({ Bundle().apply { putString("config", answer.getString("config")!!.replace("\"format\":1", "\"format\":2")) } })
        screen.waitFor(phone, "export is format 2")
        assertOwnSetupKept()
    }

    /** Any other app on the phone: the answer holds the password. */
    @Test
    fun anAppWithoutThePermissionGetsNothing() {
        import(null)
        shadowOf(context).denyPermissions(EXPORT_PERMISSION)
        assertThrows(SecurityException::class.java) { exporter.call("export", null, null) }
    }
}

/** The official app as the test build sees it. */
private class OfficialApp(private val answer: () -> Bundle?) : ContentProvider() {
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?) = answer()
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?) = null
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}
