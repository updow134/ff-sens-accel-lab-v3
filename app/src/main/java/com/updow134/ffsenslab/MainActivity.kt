package com.updow134.ffsenslab

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var btnToggle: Button
    private var serviceRunning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        btnToggle = findViewById(R.id.btnToggleService)

        btnToggle.setOnClickListener {
            if (!canDrawOverlays()) {
                requestOverlayPermission()
                return@setOnClickListener
            }

            if (!serviceRunning) {
                val intent = Intent(this, TelemetryMonitorService::class.java)
                ContextCompat.startForegroundService(this, intent)
                serviceRunning = true
                btnToggle.text = "Parar Monitoramento"
            } else {
                stopService(Intent(this, TelemetryMonitorService::class.java))
                serviceRunning = false
                btnToggle.text = "Iniciar Monitoramento"
            }
            refreshTelemetryPreview()
        }

        refreshTelemetryPreview()
    }

    private fun refreshTelemetryPreview() {
        val snap = NativeBridge.readTelemetry(TelemetryMonitorService.TARGET_PACKAGE)
        tvStatus.text = if (snap.isRunning) {
            "Alvo ativo | PID: ${snap.pid} | RSS: ${snap.rssKb} KB | .so: ${snap.mappedSoCount}"
        } else {
            "Alvo inativo (${TelemetryMonitorService.TARGET_PACKAGE})"
        }
    }

    private fun canDrawOverlays(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
    }

    private fun requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }
    }
}
