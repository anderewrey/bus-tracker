// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.monitor

import io.github.anderewrey.bustracker.net.Reading

/** An "updated" time further behind the clock than this, repeated twice, means stale data. */
private const val STALE_S = 90L
/** Network failures in a row after which the next check loads the page again, in case it is not only the network. */
private const val NETWORK_RELOAD_AFTER = 2

/** What a run's failed or doubtful checks mean for its next one. No Android here, so tests can replay it. */
class CheckHealth {
    /** The last check failed or came back empty: the next one loads the page first. */
    var needsReload = false
        private set
    /** Network failures in a row. */
    private var networkFailures = 0
    /** BusPlanner's "updated" time seen by the last check, and how many checks in a row weren't live. */
    private var lastUpdated: String? = null
    private var stale = 0

    /**
     * Whether [r], [behind] seconds behind the clock, is the second check in a row without live
     * data: a bus with no time at all, or the same time again while well behind the clock.
     */
    fun isStale(r: Reading, behind: Long): Boolean {
        val noTime = r.busLat != null && r.updated == null
        val stuck = r.updated != null && r.updated == lastUpdated && behind > STALE_S
        if (!needsReload && (noTime || stuck)) stale++ else stale = 0
        return stale >= 2
    }

    /** The app logs in again because of stale data. */
    fun renewed() {
        stale = 0
    }

    /** The check got an answer; an empty one loads the page again. */
    fun answered(r: Reading) {
        lastUpdated = r.updated
        networkFailures = 0
        needsReload = r.busLat == null && r.stopLat == null && r.updated == null && r.bulletin == null
    }

    /**
     * The request didn't reach the portal. Seen 2026-11-09: a few seconds of failed address
     * lookups and timeouts while Android still said online. The portal's session is fine: the next
     * check is the plain Refresh again, and only a second failure in a row loads the page again.
     */
    fun networkFailed() {
        networkFailures++
        if (networkFailures >= NETWORK_RELOAD_AFTER) needsReload = true
    }

    /** Any other failure. */
    fun failed() {
        needsReload = true
    }
}
