package com.updow134.ffsenslab;

import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.IBinder;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import rikka.shizuku.Shizuku;

public class ShizukuShellService extends Service {

    public interface TelemetryListener {
        void onTelemetry(GestureBrakeEngine.GestureTelemetry telemetry, String status);
    }

    public class LocalBinder extends Binder {
        public ShizukuShellService getService() {
            return ShizukuShellService.this;
        }
    }

    private final IBinder binder = new LocalBinder();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean monitoringActive = new AtomicBoolean(false);
    private Future<?> monitorFuture;

    public final GestureBrakeEngine gestureEngine = new GestureBrakeEngine();

    private String defaultPointerSpeed = null;
    private Integer lastAppliedPointerSpeed = null;
    private Integer latchedBrakeSpeed = null;
    private float currentY = 0f;

    public TelemetryListener telemetryListener;

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        captureDefaultPointerSpeed();
    }

    @Override
    public void onDestroy() {
        stopGestureMonitoring();
        restoreSystemDefaults();
        executor.shutdownNow();
        super.onDestroy();
    }

    public boolean isMonitoring() {
        return monitoringActive.get();
    }

    public boolean isShizukuReady() {
        try {
            return Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void emitTelemetry(GestureBrakeEngine.GestureTelemetry telemetry, String status) {
        TelemetryListener listener = telemetryListener;
        if (listener != null) {
            listener.onTelemetry(telemetry, status);
        }
    }

    public void startGestureMonitoring() {
        if (monitoringActive.getAndSet(true)) {
            return;
        }
        captureDefaultPointerSpeed();

        monitorFuture = executor.submit(() -> {
            if (!isShizukuReady()) {
                monitoringActive.set(false);
                emitTelemetry(gestureEngine.snapshot(false), "Shizuku indisponível");
                return;
            }

            Process process = null;
            try {
                process = Runtime.getRuntime().exec(new String[]{"sh", "-c", "getevent -lt"});
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while (monitoringActive.get() && !Thread.currentThread().isInterrupted() && (line = reader.readLine()) != null) {
                        handleGeteventLine(line);
                    }
                }
            } catch (Throwable ex) {
                String msg = ex.getMessage() != null ? ex.getMessage() : "erro";
                emitTelemetry(gestureEngine.snapshot(false), "Leitura getevent encerrada: " + msg);
            } finally {
                if (process != null) {
                    process.destroy();
                }
                monitoringActive.set(false);
                restoreSystemDefaults();
            }
        });
    }

    public void stopGestureMonitoring() {
        monitoringActive.set(false);
        if (monitorFuture != null) {
            monitorFuture.cancel(true);
            monitorFuture = null;
        }
        restoreSystemDefaults();
    }

    public void resetAll(boolean clearLearnedHistory) {
        stopGestureMonitoring();
        gestureEngine.resetSession(clearLearnedHistory);
        restoreSystemDefaults();
        emitTelemetry(gestureEngine.snapshot(false), "Reset aplicado");
    }

    private void handleGeteventLine(String line) {
        long nowNs = SystemClock.elapsedRealtimeNanos();
        String trimmed = line.trim();

        if (trimmed.contains("ABS_MT_POSITION_Y")) {
            int lastSpace = trimmed.lastIndexOf(' ');
            if (lastSpace >= 0) {
                String hexPart = trimmed.substring(lastSpace + 1).trim();
                try {
                    long parsed = Long.parseLong(hexPart, 16);
                    currentY = (float) parsed;
                    GestureBrakeEngine.GestureTelemetry telemetry = gestureEngine.onTouchMove(currentY, nowNs);
                    applyDynamicPointerBrake(telemetry);
                    emitTelemetry(telemetry, "Curva S ativa");
                } catch (NumberFormatException ignored) {
                }
            }
            return;
        }

        if (trimmed.contains("BTN_TOUCH") && trimmed.contains("DOWN")) {
            latchedBrakeSpeed = null;
            gestureEngine.onTouchDown(currentY, nowNs);
            emitTelemetry(gestureEngine.snapshot(true), "Impulso inicial");
            return;
        }

        if (trimmed.contains("BTN_TOUCH") && trimmed.contains("UP")) {
            GestureBrakeEngine.GestureTelemetry telemetry = gestureEngine.onTouchUp(currentY, nowNs);
            latchedBrakeSpeed = null;
            restoreSystemDefaults();
            emitTelemetry(telemetry, "Gesto calibrado");
        }
    }

    private void applyDynamicPointerBrake(GestureBrakeEngine.GestureTelemetry telemetry) {
        if (!isShizukuReady()) {
            return;
        }

        int targetSpeed;
        if (!telemetry.brakingEngaged) {
            targetSpeed = 0;
        } else {
            int computed = Math.round(-7f + (telemetry.brakeMultiplier * 6f));
            if (computed < -7) computed = -7;
            if (computed > -4) computed = -4;
            int latched = latchedBrakeSpeed != null ? Math.min(latchedBrakeSpeed, computed) : computed;
            latchedBrakeSpeed = latched;
            targetSpeed = latched;
        }

        if (lastAppliedPointerSpeed == null || lastAppliedPointerSpeed != targetSpeed) {
            lastAppliedPointerSpeed = targetSpeed;
            runShellCommand("settings put system pointer_speed " + targetSpeed);
        }
    }

    private void captureDefaultPointerSpeed() {
        if (defaultPointerSpeed == null && isShizukuReady()) {
            String current = runShellCommand("settings get system pointer_speed");
            if (current != null) {
                String clean = current.trim();
                defaultPointerSpeed = (!clean.isEmpty() && !"null".equals(clean)) ? clean : "0";
            }
        }
    }

    public void restoreSystemDefaults() {
        lastAppliedPointerSpeed = null;
        latchedBrakeSpeed = null;
        String fallback = defaultPointerSpeed != null ? defaultPointerSpeed : "0";
        if (isShizukuReady()) {
            runShellCommand("settings put system pointer_speed " + fallback);
        }
    }

    private String runShellCommand(String cmd) {
        try {
            Process proc = Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String l;
                while ((l = br.readLine()) != null) {
                    sb.append(l).append('\n');
                }
            }
            proc.waitFor();
            return sb.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }
}
