package com.updow134.ffsenslab

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat

class TelemetryMonitorService : Service() {

    companion object {
        const val CHANNEL_ID = "ff_sens_lab_telemetry"
        const val NOTIFICATION_ID = 1001
        const val TARGET_PACKAGE = "com.dts.freefireth"
        @Volatile
        var latestState: HudCycleState? = null
            private set

        @Volatile
        var latestTelemetry: TelemetryData? = null
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private var overlay: HudOverlayController? = null
    private var runningLoop = false

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!runningLoop) return
            val snap = NativeBridge.readTelemetry(TARGET_PACKAGE)
            latestTelemetry = snap
            if (snap.isRunning) {
                overlay?.show()
            } else {
                NativeBridge.resetCycle()
                latestState = null
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Monitorando $TARGET_PACKAGE..."))

        overlay = HudOverlayController(this) { state ->
            latestState = state
        }
        runningLoop = true
        handler.post(pollRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onDestroy() {
        runningLoop = false
        handler.removeCallbacks(pollRunnable)
        overlay?.hide()
        NativeBridge.resetCycle()
        latestState = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ff-sens-accel-lab Telemetry",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(content: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ff-sens-accel-lab")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .build()
    }
}
