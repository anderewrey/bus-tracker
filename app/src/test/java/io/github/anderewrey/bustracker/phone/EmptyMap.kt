// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import android.content.Context
import android.os.Bundle
import org.maplibre.android.MapLibre
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.OnMapReadyCallback
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowViewGroup

/**
 * The map library draws with the phone's graphics chip, which the simulated phone doesn't have: a
 * map that does nothing and never gets ready. Every test has it (robolectric.properties).
 */
@Implements(MapView::class, isInAndroidSdk = false)
class EmptyMap : ShadowViewGroup() {
    @Implementation
    fun initialize(context: Context, options: MapLibreMapOptions) = Unit
    @Implementation
    fun onCreate(state: Bundle?) = Unit
    @Implementation
    fun onStart() = Unit
    @Implementation
    fun onResume() = Unit
    @Implementation
    fun onPause() = Unit
    @Implementation
    fun onStop() = Unit
    @Implementation
    fun onDestroy() = Unit
    @Implementation
    fun getMapAsync(ready: OnMapReadyCallback) = Unit
}

@Implements(MapLibre::class, isInAndroidSdk = false)
class NoMapLibrary {
    companion object {
        @JvmStatic
        @Implementation
        fun getInstance(context: Context): MapLibre? = null
    }
}
