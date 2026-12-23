/**
 * NexaMusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.nexamusic.music.utils

import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import kotlin.system.currentTimeMillis

/**
 * Cheap, cached thermal/power-saver check for decorative visual work.
 *
 * Audio playback and the AI DJ are never affected; only GPU/CPU-heavy ornament
 * (backdrop blur capture, decorative canvas video decoding, animated meshes and
 * brand glow) steps down when the phone is warm or in Battery Saver. The state
 * is sampled at most once every 8 seconds so checking it in a frame loop is
 * free, and it recovers automatically once the device cools down.
 */
object ThermalGuard {
    private const val CHECK_INTERVAL_MS = 8_000L

    private val reduced = mutableStateOf(false)
    private var lastCheckMs = 0L

    /** Compose-readable state; call [shouldReduceHeavyEffects] periodically to refresh it. */
    fun reducedState(): State<Boolean> = reduced

    @Synchronized
    fun shouldReduceHeavyEffects(context: Context): Boolean {
        val now = currentTimeMillis()
        if (now - lastCheckMs >= CHECK_INTERVAL_MS) {
            lastCheckMs = now
            val power = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                power?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
            } else {
                PowerManager.THERMAL_STATUS_NONE
            }
            reduced.value = power?.isPowerSaveMode == true ||
                thermal >= PowerManager.THERMAL_STATUS_LIGHT
        }
        return reduced.value
    }
}
