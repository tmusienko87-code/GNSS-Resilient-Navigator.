package com.example.gnssnavigator

import android.content.Context
import java.io.File

/** Checks for a preloaded Mapsforge map. The map is deliberately local-only. */
object OfflineMap {
    fun isKyivMapPresent(context: Context): Boolean =
        try { context.assets.open("maps/kyiv.map").close(); true } catch (_: Exception) { false }
}
