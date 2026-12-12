package com.updow134.ffsenslab

import kotlin.math.abs

data class GestureTelemetry(
    val active: Boolean,
    val brakingEngaged: Boolean,
    val deltaYAbs: Float,
    val peakVelocityPxPerSec: Float,
    val brakeMultiplier: Float,
    val learnedThresholdPx: Float,
    val learnedBrakeStrength: Float,
    val completedGestures: Int
)

class GestureBrakeEngine {

    init {
        System.loadLibrary("ffsenslab_jni")
    }

    private external fun nativeResetLearning()
    private external fun nativeRecordGesture(
        deltaYAbs: Float,
        peakVelocityPxPerSec: Float,
        peakDamping: Float,
        impulseSpeed: Float
    )
    private external fun nativeEvaluateBrakeMultiplier(
        currentDeltaYAbs: Float,
        currentVelocityPxPerSec: Float,
        peakDamping: Float,
        manualThresholdPx: Float
    ): Float
    private external fun nativeGetLearnedThresholdPx(): Float
    private external fun nativeGetLearnedBrakeStrength(): Float

    private var isTracking = false
    private var startY = 0f
    private var lastY = 0f
    private var lastTimeNs = 0L
    private var maxDeltaYAbs = 0f
    private var peakVelocity = 0f
    private var brakeEngaged = false
    private var currentMultiplier = 1.0f
    private var completedCount = 0

    var peakDamping: Float = 0.65f
    var impulseSpeed: Float = 1.0f
    var manualThresholdPx: Float = 0f

    @Synchronized
    fun onTouchDown(y: Float, timestampNs: Long) {
        isTracking = true
        startY = y
        lastY = y
        lastTimeNs = timestampNs
        maxDeltaYAbs = 0f
        peakVelocity = 0f
        brakeEngaged = false
        currentMultiplier = 1.0f
    }

    @Synchronized
    fun onTouchMove(y: Float, timestampNs: Long): GestureTelemetry {
        if (!isTracking) {
            onTouchDown(y, timestampNs)
        }

        val dy = y - startY
        // In Android touch coordinates, moving up decreases Y; track upward magnitude primarily
        val upwardDelta = if (dy < 0f) abs(dy) else 0f
        if (upwardDelta > maxDeltaYAbs) {
            maxDeltaYAbs = upwardDelta
        }

        val dtSec = ((timestampNs - lastTimeNs).coerceAtLeast(1_000_000L)) / 1_000_000_000.0f
        val instantVelocity = abs(y - lastY) / dtSec
        if (instantVelocity > peakVelocity) {
            peakVelocity = instantVelocity
        }

        lastY = y
        lastTimeNs = timestampNs

        val multiplier = nativeEvaluateBrakeMultiplier(
            upwardDelta,
            instantVelocity,
            peakDamping,
            manualThresholdPx
        )
        currentMultiplier = multiplier
        brakeEngaged = multiplier < 0.72f

        return snapshot(active = true)
    }

    @Synchronized
    fun onTouchUp(y: Float, timestampNs: Long): GestureTelemetry {
        if (isTracking) {
            onTouchMove(y, timestampNs)
            if (maxDeltaYAbs >= 25f) {
                nativeRecordGesture(maxDeltaYAbs, peakVelocity, peakDamping, impulseSpeed)
                completedCount += 1
            }
        }
        isTracking = false
        brakeEngaged = false
        currentMultiplier = 1.0f
        return snapshot(active = false)
    }

    @Synchronized
    fun resetSession(clearLearnedHistory: Boolean = false) {
        isTracking = false
        brakeEngaged = false
        currentMultiplier = 1.0f
        maxDeltaYAbs = 0f
        peakVelocity = 0f
        if (clearLearnedHistory) {
            nativeResetLearning()
            completedCount = 0
        }
    }

    @Synchronized
    fun snapshot(active: Boolean = isTracking): GestureTelemetry {
        return GestureTelemetry(
            active = active,
            brakingEngaged = brakeEngaged,
            deltaYAbs = maxDeltaYAbs,
            peakVelocityPxPerSec = peakVelocity,
            brakeMultiplier = currentMultiplier,
            learnedThresholdPx = nativeGetLearnedThresholdPx(),
            learnedBrakeStrength = nativeGetLearnedBrakeStrength(),
            completedGestures = completedCount
        )
    }
}
