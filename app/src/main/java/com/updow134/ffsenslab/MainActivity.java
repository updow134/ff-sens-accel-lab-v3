package com.updow134.ffsenslab;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.provider.Settings;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import java.util.Locale;

import rikka.shizuku.Shizuku;

public class MainActivity extends AppCompatActivity {

    private ShizukuShellService shizukuService;
    private boolean isBound = false;
    private boolean hudEnabled = true;

    private TextView tvShizukuBadge;
    private TextView tvCaptureSource;
    private TextView tvBrakeState;
    private TextView tvLearnedThreshold;
    private TextView tvGesturesCount;
    private TextView tvMultiplierVal;
    private TextView tvTelemetryLine;

    private TextView tvDampingVal;
    private TextView tvImpulseVal;
    private TextView tvThresholdVal;

    private SeekBar seekDamping;
    private SeekBar seekImpulse;
    private SeekBar seekThreshold;

    private Button btnPresetBalanced;
    private Button btnPresetFine;
    private Button btnPresetFast;
    private Button btnHudToggle;

    private SCurveScopeView scopeView;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            if (service instanceof ShizukuShellService.LocalBinder) {
                shizukuService = ((ShizukuShellService.LocalBinder) service).getService();
                isBound = true;
                scopeView.attachEngine(shizukuService.gestureEngine, (t, label) -> renderTelemetry(t, label));
                shizukuService.telemetryListener = (telemetry, status) -> renderTelemetry(telemetry, status);
                renderTelemetry(shizukuService.gestureEngine.snapshot(false), "Motor C++17 JNI pronto");
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            shizukuService = null;
            isBound = false;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bindViews();
        setupListeners();
        syncSliderLabels();

        Intent serviceIntent = new Intent(this, ShizukuShellService.class);
        startService(serviceIntent);
        bindService(serviceIntent, connection, Context.BIND_AUTO_CREATE);

        if (canDrawOverlays() && hudEnabled) {
            startService(new Intent(this, TouchTurboService.class));
        }

        renderTelemetry(
                new GestureBrakeEngine.GestureTelemetry(false, false, 0f, 0f, 1f, 165f, 0.78f, 0),
                "Arraste no osciloscópio ou ative o Shizuku"
        );
    }

    private void bindViews() {
        tvShizukuBadge = findViewById(R.id.tv_shizuku_badge);
        tvCaptureSource = findViewById(R.id.tv_capture_source);
        tvBrakeState = findViewById(R.id.tv_brake_state);
        tvLearnedThreshold = findViewById(R.id.tv_learned_threshold);
        tvGesturesCount = findViewById(R.id.tv_gestures_count);
        tvMultiplierVal = findViewById(R.id.tv_multiplier_val);
        tvTelemetryLine = findViewById(R.id.tv_telemetry_line);

        tvDampingVal = findViewById(R.id.tv_damping_val);
        tvImpulseVal = findViewById(R.id.tv_impulse_val);
        tvThresholdVal = findViewById(R.id.tv_threshold_val);

        seekDamping = findViewById(R.id.seek_damping);
        seekImpulse = findViewById(R.id.seek_impulse);
        seekThreshold = findViewById(R.id.seek_threshold);

        btnPresetBalanced = findViewById(R.id.btn_preset_balanced);
        btnPresetFine = findViewById(R.id.btn_preset_fine);
        btnPresetFast = findViewById(R.id.btn_preset_fast);
        btnHudToggle = findViewById(R.id.btn_hud_toggle);

        scopeView = findViewById(R.id.s_curve_scope);
    }

    private void setupListeners() {
        seekDamping.setMax(90);
        seekDamping.setProgress(58);

        seekImpulse.setMax(150);
        seekImpulse.setProgress(50);

        seekThreshold.setMax(60);
        seekThreshold.setProgress(0);

        SeekBar.OnSeekBarChangeListener paramListener = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                syncSliderLabels();
                pushParamsToEngine("Curva recalibrada");
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        };

        seekDamping.setOnSeekBarChangeListener(paramListener);
        seekImpulse.setOnSeekBarChangeListener(paramListener);
        seekThreshold.setOnSeekBarChangeListener(paramListener);

        btnPresetBalanced.setOnClickListener(v -> applyPreset("Equilibrado", 0.68f, 1.00f, 0f, btnPresetBalanced));
        btnPresetFine.setOnClickListener(v -> applyPreset("Controle Fino", 0.85f, 0.85f, 140f, btnPresetFine));
        btnPresetFast.setOnClickListener(v -> applyPreset("Puxada Rápida", 0.55f, 1.20f, 0f, btnPresetFast));
        highlightPreset(btnPresetBalanced);

        Button btnStart = findViewById(R.id.btn_start);
        Button btnStop = findViewById(R.id.btn_stop);
        Button btnReset = findViewById(R.id.btn_reset);
        Button btnOverlayPerm = findViewById(R.id.btn_overlay_perm);
        Button btnShizukuPerm = findViewById(R.id.btn_shizuku_perm);
        Button btnAccessPerm = findViewById(R.id.btn_access_perm);

        btnStart.setOnClickListener(v -> {
            if (shizukuService != null) {
                shizukuService.startGestureMonitoring();
            }
            tvTelemetryLine.setText("Iniciando captura Shizuku.newProcess + filtro lado direito...");
        });

        btnStop.setOnClickListener(v -> {
            if (shizukuService != null) {
                shizukuService.stopGestureMonitoring();
            }
            tvTelemetryLine.setText("Monitoramento pausado e pointer_speed restaurado.");
        });

        btnReset.setOnClickListener(v -> {
            seekDamping.setProgress(58);
            seekImpulse.setProgress(50);
            seekThreshold.setProgress(0);
            highlightPreset(btnPresetBalanced);
            syncSliderLabels();
            if (shizukuService != null) {
                shizukuService.resetAll(true);
            }
            tvTelemetryLine.setText("Memória e curva resetadas.");
        });

        btnHudToggle.setOnClickListener(v -> {
            hudEnabled = !hudEnabled;
            btnHudToggle.setText(hudEnabled ? "HUD: ON" : "HUD: OFF");
            if (hudEnabled) {
                if (!canDrawOverlays()) {
                    openOverlayPermissionScreen();
                } else {
                    startService(new Intent(MainActivity.this, TouchTurboService.class));
                }
            } else {
                stopService(new Intent(MainActivity.this, TouchTurboService.class));
            }
        });

        btnOverlayPerm.setOnClickListener(v -> openOverlayPermissionScreen());

        btnShizukuPerm.setOnClickListener(v -> {
            try {
                if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                    Shizuku.requestPermission(1001);
                }
            } catch (Throwable ignored) {
            }
        });

        btnAccessPerm.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (Throwable ignored) {
            }
        });
    }

    private float currentDamping() {
        return 0.10f + (seekDamping.getProgress() * 0.01f);
    }

    private float currentImpulse() {
        return 0.50f + (seekImpulse.getProgress() * 0.01f);
    }

    private float currentThresholdPx() {
        return seekThreshold.getProgress() * 10f;
    }

    private void syncSliderLabels() {
        float d = currentDamping();
        float i = currentImpulse();
        float t = currentThresholdPx();

        tvDampingVal.setText(String.format(Locale.US, "%.2f", d));
        tvImpulseVal.setText(String.format(Locale.US, "%.2f", i));
        tvThresholdVal.setText(String.format(Locale.US, "%d px", Math.round(t)));

        if (scopeView != null) {
            scopeView.setCurveParams(d, i, t);
        }
    }

    private void applyPreset(String name, float damping, float impulse, float thresholdPx, Button activeBtn) {
        seekDamping.setProgress(Math.round((damping - 0.10f) / 0.01f));
        seekImpulse.setProgress(Math.round((impulse - 0.50f) / 0.01f));
        seekThreshold.setProgress(Math.round(thresholdPx / 10f));
        highlightPreset(activeBtn);
        syncSliderLabels();
        pushParamsToEngine("Preset: " + name);
    }

    private void highlightPreset(Button activeBtn) {
        btnPresetBalanced.setBackgroundResource(activeBtn == btnPresetBalanced ? R.drawable.bg_preset_selected : R.drawable.bg_preset_idle);
        btnPresetFine.setBackgroundResource(activeBtn == btnPresetFine ? R.drawable.bg_preset_selected : R.drawable.bg_preset_idle);
        btnPresetFast.setBackgroundResource(activeBtn == btnPresetFast ? R.drawable.bg_preset_selected : R.drawable.bg_preset_idle);
    }

    private void pushParamsToEngine(String statusLabel) {
        if (shizukuService == null) {
            return;
        }
        GestureBrakeEngine engine = shizukuService.gestureEngine;
        engine.peakDamping = currentDamping();
        engine.impulseSpeed = currentImpulse();
        engine.manualThresholdPx = currentThresholdPx();
        renderTelemetry(engine.snapshot(), statusLabel);
    }

    private boolean canDrawOverlays() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
    }

    private void openOverlayPermissionScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent overlayIntent = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())
            );
            startActivity(overlayIntent);
        }
    }

    private void renderTelemetry(GestureBrakeEngine.GestureTelemetry telemetry, String statusLabel) {
        final boolean shizukuReady = shizukuService != null && shizukuService.isShizukuReady();
        final String sourceTag = shizukuService != null ? shizukuService.getCaptureSource() : "INATIVO";
        runOnUiThread(() -> {
            if (scopeView != null) {
                scopeView.syncTelemetry(telemetry);
            }

            if (tvCaptureSource != null) {
                tvCaptureSource.setText("FONTE: " + sourceTag);
            }

            if (shizukuReady) {
                tvShizukuBadge.setText("SHIZUKU: ATIVO");
                tvShizukuBadge.setTextColor(Color.parseColor("#10B981"));
            } else {
                tvShizukuBadge.setText("SHIZUKU: OFF");
                tvShizukuBadge.setTextColor(Color.parseColor("#F43F5E"));
            }

            if (telemetry.brakingEngaged) {
                tvBrakeState.setText("TRAVA ON");
                tvBrakeState.setTextColor(Color.parseColor("#F43F5E"));
            } else {
                tvBrakeState.setText("LIVRE");
                tvBrakeState.setTextColor(Color.parseColor("#10B981"));
            }

            tvLearnedThreshold.setText(String.format(Locale.US, "%d px", Math.round(telemetry.learnedThresholdPx)));
            tvGesturesCount.setText(String.format(Locale.US, "%d", telemetry.completedGestures));
            tvMultiplierVal.setText(String.format(Locale.US, "%.2fx", telemetry.brakeMultiplier));

            String prefix = (statusLabel != null && !statusLabel.isEmpty()) ? "[" + statusLabel + "] " : "";
            tvTelemetryLine.setText(String.format(
                    Locale.US,
                    "%sΔY: %dpx | Vel: %dpx/s | Freio: %d%%",
                    prefix,
                    Math.round(telemetry.deltaYAbs),
                    Math.round(telemetry.peakVelocityPxPerSec),
                    Math.round(telemetry.learnedBrakeStrength * 100f)
            ));
        });
    }

    @Override
    protected void onDestroy() {
        if (isBound) {
            unbindService(connection);
            isBound = false;
        }
        super.onDestroy();
    }
}
