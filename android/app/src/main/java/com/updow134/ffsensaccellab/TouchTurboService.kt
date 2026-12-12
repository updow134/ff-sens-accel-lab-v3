package com.updow134.ffsensaccellab

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

class TouchTurboService : Service() {

    companion object {
        const val CHANNEL_ID = "ff_sens_turbo_channel"
        const val NOTIF_ID = 1337
        const val ACTION_START = "ACTION_START_TURBO"
        const val ACTION_STOP = "ACTION_STOP_TURBO"
        const val ACTION_CYCLE_MODE = "com.updow134.ffsensaccellab.CYCLE_COMBAT_MODE"

        @Volatile
        var isRunning: Boolean = false
        @Volatile
        var currentProfile: String = "EQUILIBRADO • 2D"
        @Volatile
        var currentModeIndex: Int = 0
    }

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            removeOverlay()
            isRunning = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val profileText = intent?.getStringExtra("profile")
        if (!profileText.isNullOrBlank()) {
            currentProfile = profileText
        }
        if (intent?.hasExtra("modeIndex") == true) {
            currentModeIndex = intent.getIntExtra("modeIndex", 0)
        }

        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())
        isRunning = true
        showOrUpdateOverlay()
        return START_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "FF Sens & Accel Turbo Engine",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Mantém o perfil de amortecimento e resposta de toque ativo no Free Fire"
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingOpen = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        return builder
            .setContentTitle("FF SENS TURBO // ATIVO")
            .setContentText("Modo: $currentProfile • Anti-Overshoot")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pendingOpen)
            .setOngoing(true)
            .build()
    }

    private fun modeLabel(idx: Int): String = when (idx) {
        1 -> "PUXADA RÁPIDA"
        2 -> "CONTROLE FINO"
        else -> "EQUILIBRADO"
    }

    private fun showOrUpdateOverlay() {
        if (!Settings.canDrawOverlays(this)) return

        if (overlayView != null) {
            (overlayView as? LinearLayout)?.findViewWithTag<TextView>("hud_label")?.text =
                "FF [$currentProfile] ↻"
            return
        }

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val badge = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EB090A0E"))
                setStroke(dp(1), Color.parseColor("#FF2A3C"))
                cornerRadius = 4f * d
            }
        }

        val dot = View(this).apply {
            setBackgroundColor(Color.parseColor("#FF2A3C"))
            layoutParams = LinearLayout.LayoutParams(dp(6), dp(6)).apply { marginEnd = dp(6) }
        }
        badge.addView(dot)

        val tv = TextView(this).apply {
            tag = "hud_label"
            text = "FF [$currentProfile] ↻"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 10f
            typeface = Typeface.MONOSPACE
        }
        badge.addView(tv)

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(48)
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        badge.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 6 || abs(dy) > 6) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    windowManager?.updateViewLayout(badge, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        currentModeIndex = (currentModeIndex + 1) % 3
                        val nextLabel = modeLabel(currentModeIndex)
                        currentProfile = nextLabel
                        tv.text = "FF [$nextLabel] ↻"
                        Toast.makeText(this, "Modo Tático: $nextLabel", Toast.LENGTH_SHORT).show()
                        sendBroadcast(Intent(ACTION_CYCLE_MODE).apply {
                            setPackage(packageName)
                            putExtra("modeIndex", currentModeIndex)
                        })
                    }
                    true
                }
                else -> false
            }
        }

        overlayView = badge
        windowManager?.addView(badge, params)
    }

    private fun removeOverlay() {
        overlayView?.let {
            try {
                windowManager?.removeView(it)
            } catch (_: Exception) {
            }
        }
        overlayView = null
    }

    override fun onDestroy() {
        removeOverlay()
        isRunning = false
        super.onDestroy()
    }
}
