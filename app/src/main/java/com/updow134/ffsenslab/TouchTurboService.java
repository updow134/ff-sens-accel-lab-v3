package com.updow134.ffsenslab;

import android.annotation.SuppressLint;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.TextView;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class TouchTurboService extends Service {

    private WindowManager windowManager;
    private View hudView;
    private ShizukuShellService shizukuService;
    private boolean isBound = false;

    private int currentModeIndex = 0;
    private final List<String> modes = Arrays.asList("EQUILIBRADO", "CONTROLE FINO", "PUXADA RÁPIDA");

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            if (service instanceof ShizukuShellService.LocalBinder) {
                shizukuService = ((ShizukuShellService.LocalBinder) service).getService();
                isBound = true;
                applyModePreset(modes.get(currentModeIndex));
                shizukuService.telemetryListener = (telemetry, status) -> updateHudStatus(telemetry, status);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            shizukuService = null;
            isBound = false;
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        bindService(
                new Intent(this, ShizukuShellService.class),
                connection,
                Context.BIND_AUTO_CREATE
        );
        attachHudOverlay();
    }

    @SuppressLint("ClickableViewAccessibility")
    private void attachHudOverlay() {
        LayoutInflater inflater = LayoutInflater.from(this);
        View view = inflater.inflate(R.layout.overlay_hud_compact, null);

        ImageButton btnCycle = view.findViewById(R.id.btn_cycle_mode);
        TextView tvMode = view.findViewById(R.id.tv_hud_mode);

        if (btnCycle != null) {
            btnCycle.setOnClickListener(v -> {
                currentModeIndex = (currentModeIndex + 1) % modes.size();
                String nextMode = modes.get(currentModeIndex);
                if (tvMode != null) {
                    tvMode.setText(nextMode);
                }
                applyModePreset(nextMode);
            });
        }

        int layoutFlag = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = 42;
        params.y = 190;

        final int[] initialXY = new int[2];
        final float[] initialTouchXY = new float[2];

        view.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    initialXY[0] = params.x;
                    initialXY[1] = params.y;
                    initialTouchXY[0] = event.getRawX();
                    initialTouchXY[1] = event.getRawY();
                    if (shizukuService != null) {
                        shizukuService.gestureEngine.onTouchDown(event.getRawY(), SystemClock.elapsedRealtimeNanos());
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    params.x = initialXY[0] + (int) (event.getRawX() - initialTouchXY[0]);
                    params.y = initialXY[1] + (int) (event.getRawY() - initialTouchXY[1]);
                    if (windowManager != null) {
                        windowManager.updateViewLayout(view, params);
                    }
                    if (shizukuService != null) {
                        shizukuService.gestureEngine.onTouchMove(event.getRawY(), SystemClock.elapsedRealtimeNanos());
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (shizukuService != null) {
                        shizukuService.gestureEngine.onTouchUp(event.getRawY(), SystemClock.elapsedRealtimeNanos());
                    }
                    return true;
                default:
                    return false;
            }
        });

        hudView = view;
        if (windowManager != null) {
            windowManager.addView(view, params);
        }
    }

    private void applyModePreset(String mode) {
        if (shizukuService == null) {
            return;
        }
        GestureBrakeEngine engine = shizukuService.gestureEngine;
        if ("CONTROLE FINO".equals(mode)) {
            engine.peakDamping = 0.85f;
            engine.impulseSpeed = 0.85f;
        } else if ("PUXADA RÁPIDA".equals(mode)) {
            engine.peakDamping = 0.55f;
            engine.impulseSpeed = 1.20f;
        } else {
            engine.peakDamping = 0.68f;
            engine.impulseSpeed = 1.00f;
        }
    }

    private void updateHudStatus(GestureBrakeEngine.GestureTelemetry telemetry, String status) {
        if (hudView == null) {
            return;
        }
        hudView.post(() -> {
            TextView tvStatus = hudView.findViewById(R.id.tv_hud_status);
            TextView tvBadge = hudView.findViewById(R.id.tv_hud_brake_badge);
            if (tvStatus != null) {
                String brakeTag = telemetry.brakingEngaged ? "FREIO ON" : "LIVRE";
                tvStatus.setText(String.format(Locale.US, "%s • %.2fx", brakeTag, telemetry.brakeMultiplier));
            }
            if (tvBadge != null) {
                tvBadge.setText(telemetry.brakingEngaged ? "TRAVA" : "LIVRE");
                tvBadge.setTextColor(telemetry.brakingEngaged ? Color.parseColor("#F43F5E") : Color.parseColor("#10B981"));
            }
        });
    }

    @Override
    public void onDestroy() {
        if (hudView != null && windowManager != null) {
            try {
                windowManager.removeView(hudView);
            } catch (Throwable ignored) {
            }
        }
        hudView = null;
        if (isBound) {
            unbindService(connection);
            isBound = false;
        }
        super.onDestroy();
    }
}
