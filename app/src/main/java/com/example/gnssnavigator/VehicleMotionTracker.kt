package com.example.gnssnavigator

import kotlin.math.abs

/**
 * Tracks vehicle heading changes from the phone's fused game-rotation vector.
 * The phone must be rigidly mounted; initial heading is aligned to GNSS course.
 * This deliberately tracks relative yaw only and never treats the phone compass
 * as an absolute vehicle heading.
 */
class VehicleMotionTracker {
    private var lastAzimuthDeg: Double? = null
    private var headingDeg: Double? = null
    private var lastSensorMs: Long = 0L
    private var quietSinceMs: Long = 0L
    private var accelerationQuiet = false

    @Synchronized
    fun onAzimuth(azimuthDeg: Double, nowMs: Long) {
        if (!azimuthDeg.isFinite()) return
        val previous = lastAzimuthDeg
        if (previous != null && headingDeg != null) {
            val delta = wrap180(azimuthDeg - previous)
            // Ignore isolated impossible jumps from sensor/mount disturbances.
            if (abs(delta) <= 45.0) headingDeg = wrap360(headingDeg!! + delta)
        }
        lastAzimuthDeg = azimuthDeg
        lastSensorMs = nowMs
    }

    @Synchronized
    fun calibrate(azimuthDeg: Double, gnssCourseDeg: Double, nowMs: Long) {
        if (!azimuthDeg.isFinite() || !gnssCourseDeg.isFinite()) return
        lastAzimuthDeg = azimuthDeg
        headingDeg = wrap360(gnssCourseDeg)
        lastSensorMs = nowMs
    }

    @Synchronized
    fun heading(nowMs: Long): Double? =
        if (headingDeg != null && lastSensorMs > 0L && nowMs - lastSensorMs <= 2500L) headingDeg else null

    @Synchronized
    fun onLinearAcceleration(x: Float, y: Float, z: Float, nowMs: Long) {
        val magnitude = kotlin.math.sqrt(x * x + y * y + z * z)
        accelerationQuiet = magnitude < 0.35f
        if (accelerationQuiet) {
            if (quietSinceMs == 0L) quietSinceMs = nowMs
        } else quietSinceMs = 0L
    }

    @Synchronized
    fun isStationary(speedMps: Double, nowMs: Long): Boolean =
        speedMps < 0.8 && accelerationQuiet && quietSinceMs > 0L && nowMs - quietSinceMs >= 1800L

    private fun wrap360(value: Double) = (value % 360.0 + 360.0) % 360.0
    private fun wrap180(value: Double): Double {
        var v = (value + 540.0) % 360.0 - 180.0
        if (v == -180.0) v = 180.0
        return v
    }
}
