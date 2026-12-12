package com.updow134.ffsensaccellab

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import rikka.shizuku.Shizuku
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var hwDpi = 450
    private var hwWidth = 1080
    private var hwHeight = 2340
    private var hwHz = 120

    private var shellService: IShellService? = null
    private var pendingBoostAfterPermission = false
    private var pendingAccel = 1.65
    private var pendingPull = 1.18
    private var pendingDamping = 0.55
    private var pendingFingers = 2
    private var pendingCombatMode = 0

    private val shizukuReqCode = 2026

    private val hudModeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == TouchTurboService.ACTION_CYCLE_MODE) {
                pendingCombatMode = intent.getIntExtra("modeIndex", 0)
                if (shellService != null || Settings.System.canWrite(this@MainActivity)) {
                    executePrivilegedBoost(
                        true,
                        pendingFingers,
                        pendingAccel,
                        pendingPull,
                        pendingDamping,
                        pendingCombatMode
                    )
                }
            }
        }
    }

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(packageName, ShizukuShellService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("ff_shell_daemon")
            .debuggable(false)
            .version(BuildConfig.VERSION_CODE)
    }

    private val userServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            shellService = IShellService.Stub.asInterface(service)
            if (pendingBoostAfterPermission) {
                pendingBoostAfterPermission = false
                executePrivilegedBoost(
                    true,
                    pendingFingers,
                    pendingAccel,
                    pendingPull,
                    pendingDamping,
                    pendingCombatMode
                )
            }
            notifyWebState()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shellService = null
            notifyWebState()
        }
    }

    private val permissionListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == shizukuReqCode) {
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    bindShizukuService()
                } else {
                    pendingBoostAfterPermission = false
                    Toast.makeText(this, "Permissão Shizuku recusada", Toast.LENGTH_SHORT).show()
                    notifyWebState()
                }
            }
        }

    private val binderListener = Shizuku.OnBinderReceivedListener {
        if (hasShizukuPermission()) {
            bindShizukuService()
        }
        notifyWebState()
    }

    @SuppressLint("SetJavaScriptEnabled", "UnspecifiedRegisterReceiverFlag")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.parseColor("#050507")
        window.navigationBarColor = Color.parseColor("#050507")

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        hwWidth = metrics.widthPixels.coerceAtLeast(720)
        hwHeight = metrics.heightPixels.coerceAtLeast(1280)
        hwDpi = metrics.densityDpi.coerceAtLeast(160)

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        hwHz = (wm.defaultDisplay?.refreshRate ?: 120f).roundToInt().coerceAtLeast(60)

        val filter = IntentFilter(TouchTurboService.ACTION_CYCLE_MODE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(hudModeReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(hudModeReceiver, filter)
        }

        Shizuku.addRequestPermissionResultListener(permissionListener)
        Shizuku.addBinderReceivedListenerSticky(binderListener)

        if (isShizukuAlive() && hasShizukuPermission()) {
            bindShizukuService()
        }

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#050507"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            addJavascriptInterface(NativeBridge(), "AndroidNative")
        }

        setContentView(webView)
        webView.loadUrl("file:///android_asset/index.html")
    }

    override fun onResume() {
        super.onResume()
        if (isShizukuAlive() && hasShizukuPermission() && shellService == null) {
            bindShizukuService()
        }
        notifyWebState()
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(hudModeReceiver)
        } catch (_: Exception) {
        }
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        Shizuku.removeBinderReceivedListener(binderListener)
        try {
            Shizuku.unbindUserService(userServiceArgs, userServiceConnection, true)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    private fun isShizukuAlive(): Boolean {
        return try {
            Shizuku.pingBinder()
        } catch (_: Exception) {
            false
        }
    }

    private fun hasShizukuPermission(): Boolean {
        return try {
            if (Shizuku.isPreV11()) false
            else Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }
    }

    private fun bindShizukuService() {
        try {
            if (shellService == null) {
                Shizuku.bindUserService(userServiceArgs, userServiceConnection)
            }
        } catch (_: Exception) {
        }
    }

    private fun notifyWebState() {
        runOnUiThread {
            if (::webView.isInitialized) {
                webView.evaluateJavascript("if(window.syncNativeState){window.syncNativeState();}", null)
            }
        }
    }

    private fun modeTitle(mode: Int): String = when (mode) {
        1 -> "PUXADA RÁPIDA"
        2 -> "CONTROLE FINO"
        else -> "EQUILIBRADO"
    }

    private fun startTurboForeground(combatMode: Int) {
        val profile = modeTitle(combatMode)
        val svcIntent = Intent(this, TouchTurboService::class.java).apply {
            action = TouchTurboService.ACTION_START
            putExtra("profile", profile)
            putExtra("modeIndex", combatMode)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(svcIntent)
        } else {
            startService(svcIntent)
        }
    }

    private fun stopTurboForeground() {
        val svcIntent = Intent(this, TouchTurboService::class.java).apply {
            action = TouchTurboService.ACTION_STOP
        }
        startService(svcIntent)
    }

    private fun executePrivilegedBoost(
        enable: Boolean,
        fingers: Int,
        accel: Double,
        pull: Double,
        damping: Double,
        combatMode: Int
    ): Boolean {
        val svc = shellService
        if (svc != null) {
            return try {
                svc.applySystemBoost(enable, hwHz.toFloat(), accel, pull, damping, combatMode)
                if (enable) startTurboForeground(combatMode) else stopTurboForeground()
                runOnUiThread {
                    Toast.makeText(
                        this,
                        if (enable) "CURVA S ANTI-OVERSHOOT APLICADA (${modeTitle(combatMode)})" else "PARÂMETROS RESTAURADOS",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                notifyWebState()
                true
            } catch (_: Exception) {
                false
            }
        }

        if (Settings.System.canWrite(this)) {
            return try {
                val ptr = when (combatMode) {
                    1 -> 7
                    2 -> 3
                    else -> (7 - (damping * 3.0)).roundToInt().coerceIn(3, 6)
                }
                Settings.System.putInt(contentResolver, "pointer_speed", if (enable) ptr else 0)
                Settings.System.putFloat(contentResolver, "peak_refresh_rate", if (enable) hwHz.toFloat() else 60f)
                Settings.System.putFloat(contentResolver, "min_refresh_rate", if (enable) hwHz.toFloat() else 60f)
                if (enable) startTurboForeground(combatMode) else stopTurboForeground()
                runOnUiThread {
                    Toast.makeText(
                        this,
                        if (enable) "MODO DIRETO ATIVO (+$ptr / ${hwHz}HZ)" else "SISTEMA RESTAURADO",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                notifyWebState()
                true
            } catch (_: Exception) {
                false
            }
        }
        return false
    }

    inner class NativeBridge {

        @JavascriptInterface
        fun getSystemState(): String {
            val shizukuRunning = isShizukuAlive()
            val shizukuGranted = shizukuRunning && hasShizukuPermission()
            val serviceConnected = shellService != null
            val telemetry = if (serviceConnected) {
                try {
                    shellService?.readTelemetry() ?: ""
                } catch (_: Exception) {
                    ""
                }
            } else {
                ""
            }

            val ptr = try {
                Settings.System.getInt(contentResolver, "pointer_speed", 0)
            } catch (_: Exception) {
                0
            }

            val obj = JSONObject()
            obj.put("model", Build.MODEL.uppercase(Locale.ROOT))
            obj.put("dpi", hwDpi)
            obj.put("width", hwWidth)
            obj.put("height", hwHeight)
            obj.put("hz", hwHz)
            obj.put("shizukuAlive", shizukuRunning)
            obj.put("shizukuGranted", shizukuGranted)
            obj.put("shellConnected", serviceConnected)
            obj.put("turboRunning", TouchTurboService.isRunning)
            obj.put("combatMode", pendingCombatMode)
            obj.put("canOverlay", Settings.canDrawOverlays(this@MainActivity))
            obj.put("canWrite", Settings.System.canWrite(this@MainActivity))
            obj.put("pointerSpeed", ptr)
            obj.put("telemetry", telemetry)
            return obj.toString()
        }

        @JavascriptInterface
        fun computeCpp(
            fingers: Int,
            accel: Double,
            pull: Double,
            damping: Double,
            combatMode: Int
        ): String {
            pendingFingers = fingers
            pendingAccel = accel
            pendingPull = pull
            pendingDamping = damping
            pendingCombatMode = combatMode

            val res = NativeEngine.computeNative(
                hwDpi, hwWidth, hwHeight, hwHz, fingers, accel, pull, damping, combatMode
            )
            if (TouchTurboService.isRunning) {
                startTurboForeground(combatMode)
            }
            val obj = JSONObject()
            obj.put("gen", res[0])
            obj.put("red", res[1])
            obj.put("x2", res[2])
            obj.put("x4", res[3])
            obj.put("awm", res[4])
            obj.put("free", res[5])
            obj.put("gain", res[6])
            return obj.toString()
        }

        @JavascriptInterface
        fun connectAndBoost(
            fingers: Int,
            accel: Double,
            pull: Double,
            damping: Double,
            combatMode: Int
        ): String {
            runOnUiThread {
                webView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
            pendingFingers = fingers
            pendingAccel = accel
            pendingPull = pull
            pendingDamping = damping
            pendingCombatMode = combatMode

            if (shellService != null) {
                executePrivilegedBoost(true, fingers, accel, pull, damping, combatMode)
                return "APPLIED_SHIZUKU"
            }

            if (isShizukuAlive()) {
                if (!hasShizukuPermission()) {
                    pendingBoostAfterPermission = true
                    runOnUiThread {
                        Shizuku.requestPermission(shizukuReqCode)
                    }
                    return "REQUESTING_SHIZUKU"
                } else {
                    pendingBoostAfterPermission = true
                    bindShizukuService()
                    return "BINDING_SHIZUKU"
                }
            }

            if (Settings.System.canWrite(this@MainActivity)) {
                executePrivilegedBoost(true, fingers, accel, pull, damping, combatMode)
                return "APPLIED_FALLBACK"
            }

            runOnUiThread {
                val launchShizuku = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                if (launchShizuku != null) {
                    Toast.makeText(
                        this@MainActivity,
                        "Inicie o serviço no Shizuku e volte ao app",
                        Toast.LENGTH_LONG
                    ).show()
                    startActivity(launchShizuku)
                } else {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:$packageName")
                        )
                    )
                }
            }
            return "OPENED_SETUP"
        }

        @JavascriptInterface
        fun resetSystem(): String {
            runOnUiThread {
                webView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            }
            executePrivilegedBoost(false, 2, 1.0, 1.0, 0.0, 0)
            return "RESET_DONE"
        }

        @JavascriptInterface
        fun requestHudOverlay() {
            runOnUiThread {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                } else {
                    startTurboForeground(pendingCombatMode)
                    Toast.makeText(this@MainActivity, "HUD FLUTUANTE INTERATIVO ATIVO", Toast.LENGTH_SHORT).show()
                    notifyWebState()
                }
            }
        }

        @JavascriptInterface
        fun launchFreeFire() {
            runOnUiThread {
                val ffMax = packageManager.getLaunchIntentForPackage("com.dts.freefiremax")
                val ffStd = packageManager.getLaunchIntentForPackage("com.dts.freefireth")
                val target = ffMax ?: ffStd
                if (target != null) {
                    startActivity(target)
                } else {
                    Toast.makeText(this@MainActivity, "Free Fire não encontrado no aparelho", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun hapticTick() {
            runOnUiThread {
                webView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            }
        }
    }
}
