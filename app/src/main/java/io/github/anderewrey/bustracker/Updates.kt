// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker

import android.content.Context
import io.github.anderewrey.bustracker.data.Store
import io.github.anderewrey.bustracker.net.LATEST_RELEASE_API
import io.github.anderewrey.bustracker.net.LatestRelease
import io.github.anderewrey.bustracker.net.fetchLatestRelease
import io.github.anderewrey.bustracker.net.isNewer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * A newer official version on GitHub, shown on the run list (no Play Store, so
 * nothing else tells a parent). Asked once a day, when the app comes to the screen; only the
 * official app asks by itself, test builds don't (DESIGN.md §8, Updates; docs/RELEASING.md, Updates).
 */
object Updates {
    private val _available = MutableStateFlow<LatestRelease?>(null)
    val available: StateFlow<LatestRelease?> = _available

    /** Where to ask; tests answer it themselves. */
    internal var api = LATEST_RELEASE_API

    private fun installedCode(context: Context): Long = packageInfo(context).longVersionCode

    /** The official app: its own app ID, release build. */
    private fun official(context: Context): Boolean = !isTestBuild(context) && !isDebuggable(context)

    /** What the last check found, compared with what is installed now (it may have been updated since). */
    fun init(context: Context) {
        if (!official(context)) return
        _available.value = Store(context).latestRelease?.takeIf { isNewer(it, installedCode(context)) }
    }

    /** Asks GitHub, at most once a day. */
    suspend fun checkDaily(context: Context) {
        if (!official(context)) return
        if (Store(context).updateCheckedOn != LocalDate.now()) checkNow(context)
    }

    /** Asks GitHub and logs the answer. A test build says it in the log only: the run list offers the official app. */
    suspend fun checkNow(context: Context) {
        val latest = withContext(Dispatchers.IO) { runCatching { fetchLatestRelease(api) } }.getOrElse { e ->
            AppLog.log("update check: error ${e.message ?: e.javaClass.simpleName}")
            return
        }
        val store = Store(context)
        store.updateCheckedOn = LocalDate.now()
        store.latestRelease = latest
        val newer = latest?.takeIf { isNewer(it, installedCode(context)) }
        init(context)
        AppLog.log(if (newer != null) "update check: ${newer.name} is out (build-${newer.code})" else "update check: up to date")
    }
}
