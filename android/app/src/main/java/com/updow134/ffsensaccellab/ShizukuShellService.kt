package com.updow134.ffsensaccellab

import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.system.exitProcess

class ShizukuShellService : IShellService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    private fun execSh(cmd: String): String {
        return try {
            val proc = Runtime.getRuntime().exec(arrayOf("sh", "-c", cmd))
            val out = BufferedReader(InputStreamReader(proc.inputStream)).readText().trim()
            val err = BufferedReader(InputStreamReader(proc.errorStream)).readText().trim()
            proc.waitFor()
            if (out.isNotEmpty()) out else err
        } catch (e: Exception) {
            "ERR:${e.message}"
        }
    }

    /**
     * combatMode:
     * 0 = BALANCED (Equilibrado - Curva S)
     * 1 = RUSH_FAST (Puxada Rápida Curta Distância / SMG / 12)
     * 2 = PRECISION_HOLD (Controle Fino Anti-Overshoot / AR / Miras)
     */
    override fun applySystemBoost(
        enable: Boolean,
        targetHz: Float,
        accelCurve: Double,
        pullBoost: Double,
        dampingLevel: Double,
        combatMode: Int
    ): String {
        val hzStr = String.format(Locale.US, "%.1f", targetHz)

        val longPressMs = if (enable) {
            val baseLp = (175 - ((accelCurve - 1.0) * 45.0)).toInt().coerceIn(95, 160)
            if (combatMode == 1) (baseLp - 10).coerceAtLeast(90) else baseLp
        } else {
            400
        }

        val multiTapMs = if (enable) {
            (165 - ((pullBoost - 1.0) * 85.0)).toInt().coerceIn(100, 160)
        } else {
            300
        }

        // Anti-overshoot pointer calibration: reduces top-end jitter when dampingLevel is high or combatMode == 2
        val pointerVal = if (!enable) {
            0
        } else {
            when (combatMode) {
                1 -> 7
                2 -> (5 - (dampingLevel * 2.0)).roundToInt().coerceIn(2, 4)
                else -> (7 - (dampingLevel * 3.0)).roundToInt().coerceIn(3, 6)
            }
        }

        val gameMode = if (enable) "performance" else "standard"
        val fixedPerf = if (enable) "true" else "false"
        val animScale = if (enable) "0.5" else "1.0"

        val script = buildString {
            append("pm grant com.updow134.ffsensaccellab android.permission.WRITE_SECURE_SETTINGS 2>/dev/null; ")
            append("settings put system pointer_speed $pointerVal; ")
            append("settings put secure long_press_timeout $longPressMs; ")
            append("settings put secure multi_press_timeout $multiTapMs; ")
            append("settings put secure tap_duration_threshold 0.05; ")
            append("settings put secure touch_blocking_period 0.0; ")
            append("settings put system peak_refresh_rate $hzStr; ")
            append("settings put system min_refresh_rate $hzStr; ")
            append("settings put global window_animation_scale $animScale; ")
            append("settings put global transition_animation_scale $animScale; ")
            append("settings put global animator_duration_scale $animScale; ")
            append("cmd game mode $gameMode com.dts.freefireth 2>/dev/null; ")
            append("cmd game mode $gameMode com.dts.freefiremax 2>/dev/null; ")
            append("cmd power set-fixed-performance-mode-enabled $fixedPerf 2>/dev/null; ")
            append("echo APPLIED")
        }

        return execSh(script)
    }

    override fun readTelemetry(): String {
        val ptr = execSh("settings get system pointer_speed")
        val lp = execSh("settings get secure long_press_timeout")
        val hz = execSh("settings get system peak_refresh_rate")
        val ffMode = execSh("cmd game mode com.dts.freefireth 2>/dev/null || echo standard")
        return "PTR=$ptr|LP=$lp|HZ=$hz|FF=$ffMode"
    }
}
