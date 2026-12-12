package com.updow134.ffsenslab

data class TelemetryData(
    val pid: Int,
    val isRunning: Boolean,
    val rssKb: Long,
    val mappedSoCount: Int
)

data class HudCycleState(
    val outputValue: Float,
    val modeCode: Int,
    val atCritical: Boolean,
    val directionReversed: Boolean
) {
    val modeName: String
        get() = when (modeCode) {
            1 -> "CRITICAL_SUSTAIN"
            2 -> "POST_ELIM_DECAY"
            else -> "TRACKING"
        }
}

object NativeBridge {
    init {
        System.loadLibrary("ffsenslab_native")
    }

    private external fun nativeReadTelemetry(packageName: String): IntArray?
    private external fun nativeStepHudCycle(
        currentHudValue: Float,
        eliminatedEvent: Boolean,
        criticalThreshold: Float,
        sustainHold: Float,
        decayPerStep: Float,
        reversalDamping: Float,
        microWaveAmp: Float,
        outArray: FloatArray
    ): FloatArray?
    private external fun nativeResetCycle()

    private val scratchOut = FloatArray(4)

    fun readTelemetry(packageName: String): TelemetryData {
        val raw = nativeReadTelemetry(packageName) ?: return TelemetryData(-1, false, 0L, 0)
        if (raw.size < 4) return TelemetryData(-1, false, 0L, 0)
        return TelemetryData(
            pid = raw[0],
            isRunning = raw[1] == 1,
            rssKb = raw[2].toLong(),
            mappedSoCount = raw[3]
        )
    }

    fun stepHudCycle(
        currentHudValue: Float,
        eliminatedEvent: Boolean,
        criticalThreshold: Float = 0.78f,
        sustainHold: Float = 0.88f,
        decayPerStep: Float = 0.045f,
        reversalDamping: Float = 0.55f,
        microWaveAmp: Float = 0.0025f
    ): HudCycleState {
        nativeStepHudCycle(
            currentHudValue = currentHudValue,
            eliminatedEvent = eliminatedEvent,
            criticalThreshold = criticalThreshold,
            sustainHold = sustainHold,
            decayPerStep = decayPerStep,
            reversalDamping = reversalDamping,
            microWaveAmp = microWaveAmp,
            outArray = scratchOut
        )
        return HudCycleState(
            outputValue = scratchOut[0],
            modeCode = scratchOut[1].toInt(),
            atCritical = scratchOut[2] >= 0.5f,
            directionReversed = scratchOut[3] >= 0.5f
        )
    }

    fun resetCycle() {
        nativeResetCycle()
    }
}
