// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker

import io.github.anderewrey.bustracker.data.clockSeconds
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.anderewrey.bustracker.data.Run
import io.github.anderewrey.bustracker.data.mainZoneOf
import io.github.anderewrey.bustracker.data.ownDaysText
import io.github.anderewrey.bustracker.data.Store
import io.github.anderewrey.bustracker.net.LATEST_APK
import io.github.anderewrey.bustracker.net.BadPortal
import io.github.anderewrey.bustracker.net.portalAddress
import io.github.anderewrey.bustracker.monitor.EXTRA_OUTAGE
import io.github.anderewrey.bustracker.monitor.EXTRA_RUN
import io.github.anderewrey.bustracker.monitor.EXTRA_SCREEN
import io.github.anderewrey.bustracker.monitor.MonitorService
import io.github.anderewrey.bustracker.monitor.SCREEN_BUSPLANNER
import io.github.anderewrey.bustracker.monitor.SCREEN_CHANGES
import io.github.anderewrey.bustracker.monitor.SCREEN_RUNS
import io.github.anderewrey.bustracker.ui.ChangesScreen
import io.github.anderewrey.bustracker.ui.ImportRow
import io.github.anderewrey.bustracker.ui.RunScreen
import io.github.anderewrey.bustracker.ui.OverviewScreen
import io.github.anderewrey.bustracker.ui.SchoolScreen
import io.github.anderewrey.bustracker.ui.SettingsScreen
import io.github.anderewrey.bustracker.ui.WatchingDaysScreen
import io.github.anderewrey.bustracker.ui.BusPlannerScreen
import io.github.anderewrey.bustracker.ui.AutoStartRow
import io.github.anderewrey.bustracker.monitor.Scheduler
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.Alignment
import io.github.anderewrey.bustracker.monitor.ensureChannels
import io.github.anderewrey.bustracker.monitor.testRing
import io.github.anderewrey.bustracker.ui.MapScreen
import io.github.anderewrey.bustracker.ui.AlarmSwitch
import io.github.anderewrey.bustracker.ui.DetailLine
import io.github.anderewrey.bustracker.ui.RunTitle
import io.github.anderewrey.bustracker.ui.rememberAlarmState
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope

class MainActivity : ComponentActivity() {
    /** The pages open above the run list, the last one shown. */
    private val pages = mutableStateOf(emptyList<Page>())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ensureChannels(this)
        Store(this).dropObsolete()
        // Also covers the first start after installing this version, before any rescan.
        if (Store(this).runs.isNotEmpty()) Scheduler.reschedule(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        // Started again by Android, the app shows the run list: the notification was already opened.
        if (savedInstanceState == null) follow(intent)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) { App(pages) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // A period under way with its Alarm switch on but not watching (phone off at its start): start it.
        if (Session.runs.value.isNotEmpty()) {
            Session.catchUp(this)
            // Today's BusPlanner notices on every run's card, watched or not.
            lifecycleScope.launch { Session.refreshNotices(this@MainActivity) }
        }
        // A newer official version on GitHub, asked at most once a day (DESIGN.md §8, Updates).
        lifecycleScope.launch { Updates.checkDaily(this@MainActivity) }
    }

    /** Where a notification leads replaces the pages left open. Opening a run's notification answers its alarm, as Silence does. */
    private fun follow(intent: Intent) {
        pagesOf(intent)?.let { pages.value = it }
        val key = intent.getStringExtra(EXTRA_RUN) ?: return
        if (intent.getBooleanExtra(EXTRA_OUTAGE, false)) MonitorService.acknowledgeOutage(this, key) else MonitorService.silence(this, key)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }
}

private enum class View { MAP, SETUP, CHANGES, WATCHING_DAYS, BUSPLANNER, OVERVIEW, SCHOOL, SETTINGS, DEBUG }

/** A page open above the run list: a [view], and the run's key or the school's name it is about. */
private data class Page(val view: View, val about: String = "")

/** Where a notification leads: a run's map, Changes, BusPlanner or the run list. Null for the app's icon or a test alarm. */
private fun pagesOf(intent: Intent): List<Page>? = when (intent.getStringExtra(EXTRA_SCREEN)) {
    SCREEN_CHANGES -> listOf(Page(View.CHANGES))
    SCREEN_RUNS -> emptyList()
    SCREEN_BUSPLANNER -> listOf(Page(View.BUSPLANNER))
    else -> intent.getStringExtra(EXTRA_RUN)?.takeIf { key -> Session.runs.value.any { it.key == key } }?.let { listOf(Page(View.MAP, it)) }
}

/** The app's pages, from the [opened] ones. A link adds a page, Back removes the last one. */
@Composable
private fun App(opened: MutableState<List<Page>>) {
    val context = LocalContext.current
    var saved by opened
    var loggedIn by remember { mutableStateOf(Store(context).hasLogin) }
    val runs by Session.runs.collectAsState()
    val changes by Session.changes.collectAsState()
    // Without a login or without its run, a page has nothing to show.
    val pages = saved.filter { page ->
        when (page.view) {
            View.MAP, View.SETUP -> runs.any { it.key == page.about }
            View.DEBUG -> true
            else -> loggedIn
        }
    }
    fun open(view: View, about: String = "") { saved = pages + Page(view, about) }
    val back = { saved = pages.dropLast(1) }
    val imported = { loggedIn = Store(context).hasLogin }

    BackHandler(enabled = pages.isNotEmpty(), onBack = back)
    val page = pages.lastOrNull()
    key(page) {
        when (page?.view) {
            View.MAP -> MapScreen(runs.first { it.key == page.about }, onSetup = { open(View.SETUP, page.about) }, onBack = back)
            View.SETUP -> RunScreen(runs.first { it.key == page.about }, onBack = back, onChanges = { open(View.CHANGES) })
            View.CHANGES -> ChangesScreen(changes, onBack = back)
            View.WATCHING_DAYS -> WatchingDaysScreen(runs, onBack = back)
            View.BUSPLANNER -> BusPlannerScreen(onBack = back, onShowChanges = { open(View.CHANGES) }, onLogout = {
                runs.forEach { MonitorService.stop(context, it.key) }
                Session.logout(context)
                saved = emptyList()
                loggedIn = false
            })
            View.OVERVIEW -> OverviewScreen(
                onBack = back,
                onChanges = { open(View.CHANGES) },
                onSchool = { open(View.SCHOOL, it) },
                onRun = { open(View.SETUP, it.key) },
            )
            View.SCHOOL -> SchoolScreen(page.about, onBack = back)
            View.SETTINGS -> SettingsScreen(onBack = back, onDebug = { open(View.DEBUG) }, onImported = imported)
            View.DEBUG -> DebugScreen(onBack = back)
            null if !loggedIn -> LoginScreen(onDebug = { open(View.DEBUG) }, onImported = imported) { loggedIn = true }
            null -> RunsScreen(
                runs = runs,
                changes = changes.size,
                onShowChanges = { open(View.CHANGES) },
                onOpenMap = { open(View.MAP, it.key) },
                onSetup = { open(View.SETUP, it.key) },
                onWatchingDays = { open(View.WATCHING_DAYS) },
                onBusPlanner = { open(View.BUSPLANNER) },
                onOverview = { open(View.OVERVIEW) },
                onSettings = { open(View.SETTINGS) },
            )
        }
    }
}

@Composable
private fun LoginScreen(onDebug: () -> Unit, onImported: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // A login saved before the portal field keeps its email: only the portal and password are typed.
    val saved = remember { Store(context) }
    var portal by remember { mutableStateOf(saved.portal?.removePrefix("https://") ?: "") }
    var email by remember { mutableStateOf(saved.email ?: "") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.safeDrawingPadding().padding(24.dp).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Debug at the top right, as on the runs screen, away from "Log in".
        Row(Modifier.fillMaxWidth()) {
            Text("BusPlanner login", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onDebug) { Text("Debug") }
        }
        OutlinedTextField(
            portal, { portal = it.trim() }, label = { Text("Portal address") }, singleLine = true,
            placeholder = { Text("example.mybusplanner.ca") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            email, { email = it.trim() }, label = { Text("Email") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            password, { password = it }, label = { Text("Password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = !busy && portal.isNotEmpty() && email.isNotEmpty() && password.isNotEmpty(),
            onClick = {
                val address = try {
                    portalAddress(portal)
                } catch (e: BadPortal) {
                    error = e.message
                    return@Button
                }
                busy = true
                error = null
                scope.launch {
                    try {
                        Session.loginAndScan(context, address, email, password)
                        onDone()
                    } catch (e: Exception) {
                        error = e.message ?: e.javaClass.simpleName
                        // The login worked, but not the scan after it: watching didn't start again.
                        if (saved.hasLogin) error += ". The bus isn't watched: log in again."
                    } finally {
                        busy = false
                    }
                }
            },
        ) { Text(if (busy) "Logging in and scanning…" else "Log in") }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        // A test build starts empty: one tap copies the official app's setup instead.
        ImportRow(confirm = false, onDone = onImported)
    }
}

@Composable
internal fun RunsScreen(
    runs: List<Run>,
    changes: Int,
    onShowChanges: () -> Unit,
    onOpenMap: (Run) -> Unit,
    onSetup: (Run) -> Unit,
    onWatchingDays: () -> Unit,
    onBusPlanner: () -> Unit,
    onOverview: () -> Unit,
    onSettings: () -> Unit,
) {
    val status by Session.status.collectAsState()

    Column(Modifier.safeDrawingPadding().padding(16.dp)) {
        Text("Bus runs", style = MaterialTheme.typography.headlineSmall)
        // Under the title so the three fit on a phone: what comes from BusPlanner, the setup,
        // and how the phone reacts.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            HeaderLink("BusPlanner ›", onBusPlanner)
            HeaderLink("Schools & zones ›", onOverview)
            HeaderLink("Settings ›", onSettings)
        }
        // No Play Store: this card is how a parent learns a new version is out.
        val update by Updates.available.collectAsState()
        val uri = LocalUriHandler.current
        update?.let { latest ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Bus Tracker ${latest.name} is out", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { uri.openUri(LATEST_APK) }) { Text("Download ›") }
                }
            }
        }
        if (changes > 0) Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (changes == 1) "Bus schedule changed" else "Bus schedule changed: $changes changes",
                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onShowChanges) { Text("See changes") }
            }
        }
        if (runs.isEmpty()) Text("No bus run found on this account.", Modifier.padding(vertical = 8.dp))
        else AutoStartRow(runs, onWatchingDays)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f)) {
            items(runs.groupBy { it.bus }.toList(), key = { it.first }) { (bus, own) ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(bus, Modifier.padding(start = 8.dp, top = 4.dp), style = MaterialTheme.typography.titleMedium)
                        own.forEach { RunRow(it, status[it.key], onOpenMap, onSetup) }
                    }
                }
            }
        }
    }
}

/**
 * One run, a block of its own on its bus's card: each opens its own map, what a parent wants while
 * waiting, and the map links to the run's setup. The bell keeps its own tap.
 */
@Composable
private fun RunRow(run: Run, status: RunStatus?, onOpenMap: (Run) -> Unit, onSetup: (Run) -> Unit) {
    val alarm = rememberAlarmState(run)
    val zones by Session.zones.collectAsState()
    Surface(onClick = { onOpenMap(run) }, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row {
                    RunTitle(run, run.plannedLine, MaterialTheme.typography.titleSmall, Modifier.weight(1f, fill = false))
                    // "›": everything that opens something says so.
                    Text(" ›", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }
                // Each run has its own: the pickup and the dropoff may be at different stops.
                Text(run.address, style = MaterialTheme.typography.bodyMedium)
                // The run's own days, when they aren't the usual Mon–Fri.
                DetailLine(ownDaysText(run.days))
                // A run no longer watched shows no line about its bus (DESIGN.md §4).
                shownStatus(status, alarm.watching, null)?.let { shown ->
                    Text(
                        shown.line, style = MaterialTheme.typography.bodyMedium,
                        color = if (shown.old) MaterialTheme.colorScheme.error else Color.Unspecified,
                    )
                    // The GPS time not with the street, on one line with the last check.
                    DetailLine(shown.reading?.reported?.let { "GPS $it" }, shown.checkedAt?.let { "checked ${clockSeconds(it)}" })
                }
                // The period's times are on the run's page, not here.
                if (alarm.watching || alarm.period == null) DetailLine(alarm.status)
                if (alarm.on && mainZoneOf(run, zones) == null) TextButton(onClick = { onSetup(run) }, contentPadding = PaddingValues(0.dp)) {
                    Text("No alarm: set a main zone ›", color = MaterialTheme.colorScheme.error)
                }
            }
            AlarmSwitch(run, alarm)
        }
    }
}

/** A link of the run list's header, with less padding than a TextButton so three fit on a phone. */
@Composable
private fun HeaderLink(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(text) }
}

private val FILE_STAMP = DateTimeFormatter.ofPattern("yyMMdd-HHmm")

@Composable
fun DebugScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lines by AppLog.lines.collectAsState()
    val listState = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) listState.scrollToItem(lines.lastIndex) }
    // Exports every kept day file as one zip, where the user chooses (e.g. Downloads), to share it from there.
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val saved = runCatching { context.contentResolver.openOutputStream(uri)!!.use { AppLog.exportZip(it) } }
        AppLog.log(if (saved.isSuccess) "logs exported" else "logs not exported: ${saved.exceptionOrNull()?.message}")
    }

    Column(Modifier.safeDrawingPadding().padding(8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            TextButton(onClick = onBack) { Text("Back") }
            Text("Debug", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).padding(top = 6.dp))
            TextButton(onClick = {
                val clip = context.getSystemService(ClipboardManager::class.java)
                clip.setPrimaryClip(ClipData.newPlainText("Bus Tracker log", (listOf(AppLog.build) + lines).joinToString("\n")))
            }) { Text("Copy") }
            TextButton(onClick = {
                export.launch("bustracker-logs-${LocalDateTime.now().format(FILE_STAMP)}.zip")
            }) { Text("Export") }
            TextButton(onClick = { AppLog.clearScreen() }) { Text("Clear") }
        }
        Text(AppLog.version, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp))
        Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { testRing(context) }) { Text("Test alarm") }
            // The answer is a line of the log below.
            OutlinedButton(onClick = { scope.launch { Updates.checkNow(context) } }) { Text("Check for update") }
        }
        if (lines.isEmpty()) Text("Nothing logged yet.", Modifier.padding(8.dp))
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(lines) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
        }
    }
}
