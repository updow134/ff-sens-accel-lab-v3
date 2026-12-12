package com.updow134.ffsenslab

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicBoolean

class ShizukuShellService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): ShizukuShellService = this@ShizukuShellService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val monitoringActive = AtomicBoolean(false)
    private var monitorJob: Job? = null

    val gestureEngine = GestureBrakeEngine()

    private var defaultPointerSpeed: String? = null
    private var lastAppliedPointerSpeed: Int? = null
    private var currentY = 0f

    var onTelemetryUpdate: ((GestureTelemetry, String) -> Unit)? = null

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onCreate() {
        super.onCreate()
        captureDefaultPointerSpeed()
    }

    override fun onDestroy() {
        stopGestureMonitoring()
        restoreSystemDefaults()
        serviceScope.cancel()
        super.onDestroy()
    }

    fun isShizukuReady(): Boolean {
        return try {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    fun startGestureMonitoring() {
        if (monitoringActive.getAndSet(true)) return
        captureDefaultPointerSpeed()

        monitorJob = serviceScope.launch {
            if (!isShizukuReady()) {
                monitoringActive.set(false)
                onTelemetryUpdate?.invoke(gestureEngine.snapshot(false), "Shizuku indisponível")
                return@launch
            }

            try {
                // Passive read of Linux input touch events via shell
                val process = Runtime.getRuntime().exec(arrayOf("sh", "-c", "getevent -lt"))
                BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                    while (isActive && monitoringActive.get()) {
                        val line = reader.readLine() ?: break
                        handleGeteventLine(line)
                    }
                }
                process.destroy()
            } catch (ex: Throwable) {
                onTelemetryUpdate?.invoke(
                    gestureEngine.snapshot(false),
                    "Leitura getevent restrita ou encerrada: ${ex.message ?: "erro"}"
                )
            } finally {
                monitoringActive.set(false)
                restoreSystemDefaults()
            }
        }
    }

    fun stopGestureMonitoring() {
        monitoringActive.set(false)
        monitorJob?.cancel()
        monitorJob = null
        restoreSystemDefaults()
    }

    fun resetAll(clearLearnedHistory: Boolean = true) {
        stopGestureMonitoring()
        gestureEngine.resetSession(clearLearnedHistory = clearLearnedHistory)
        restoreSystemDefaults()
        onTelemetryUpdate?.invoke(gestureEngine.snapshot(false), "Reset aplicado")
    }

    private fun handleGeteventLine(line: String) {
        val nowNs = SystemClock.elapsedRealtimeNanos()
        val trimmed = line.trim()

        if (trimmed.contains("ABS_MT_POSITION_Y")) {
            val hexPart = trimmed.substringAfterLast(" ").trim()
            val parsedY = hexPart.toLongOrNull(16)?.toFloat()
            if (parsedY != null) {
                currentY = parsedY
                val telemetry = gestureEngine.onTouchMove(currentY, nowNs)
                applyDynamicPointerBrake(telemetry)
                onTelemetryUpdate?.invoke(telemetry, "Arrasto em análise")
            }
            return
        }

        if (trimmed.contains("BTN_TOUCH") && trimmed.contains("DOWN")) {
            gestureEngine.onTouchDown(currentY, nowNs)
            onTelemetryUpdate?.invoke(gestureEngine.snapshot(true), "Início da puxada")
            return
        }

        if (trimmed.contains("BTN_TOUCH") && trimmed.contains("UP")) {
            val telemetry = gestureEngine.onTouchUp(currentY, nowNs)
            restoreSystemDefaults()
            onTelemetryUpdate?.invoke(telemetry, "Fim da puxada — limiar calibrado")
        }
    }

    private fun applyDynamicPointerBrake(telemetry: GestureTelemetry) {
        if (!isShizukuReady()) return

        // Map brakeMultiplier [0.08..1.0] to Android pointer_speed [-7..7]
        val targetSpeed = if (!telemetry.brakingEngaged) {
            0
        } else {
            ((-7f + (telemetry.brakeMultiplier * 7f)).toInt()).coerceIn(-7, 4)
        }

        if (lastAppliedPointerSpeed != targetSpeed) {
            lastAppliedPointerSpeed = targetSpeed
            runShellCommand("settings put system pointer_speed $targetSpeed")
        }
    }

    private fun captureDefaultPointerSpeed() {
        if (defaultPointerSpeed == null && isShizukuReady()) {
            val current = runShellCommand("settings get system pointer_speed")?.trim()
            if (!current.isNullOrEmpty() && current != "null") {
                defaultPointerSpeed = current
            } else {
                defaultPointerSpeed = "0"
            }
        }
    }

    fun restoreSystemDefaults() {
        lastAppliedPointerSpeed = null
        val fallback = defaultPointerSpeed ?: "0"
        if (isShizukuReady()) {
            runShellCommand("settings put system pointer_speed $fallback")
        }
    }

    private fun runShellCommand(cmd: String): String? {
        return try {
            val proc = Runtime.getRuntime().exec(arrayOf("sh", "-c", cmd))
            val out = proc.inputStream.bufferedReader().readText()
            proc.waitFor()
            out
        } catch (_: Throwable) {
            null
        }
    }
}
