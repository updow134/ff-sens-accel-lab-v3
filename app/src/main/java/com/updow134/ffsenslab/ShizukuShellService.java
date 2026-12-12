package com.updow134.ffsenslab;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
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
    private String activeCaptureSource = "INATIVO";
    private int screenWidthPx = 1080;

    private int currentSlot = 0;
    private int aimSlot = -1;
    private final Map<Integer, Float> slotX = new HashMap<>();
    private final Map<Integer, Float> slotY = new HashMap<>();
    private final Map<Integer, Boolean> slotActive = new HashMap<>();

    public TelemetryListener telemetryListener;

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        detectScreenWidth();
        captureDefaultPointerSpeed();
    }

    @Override
    public void onDestroy() {
        stopGestureMonitoring();
        restoreSystemDefaults();
        executor.shutdownNow();
        super.onDestroy();
    }

    private void detectScreenWidth() {
        try {
            WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            if (wm != null) {
                DisplayMetrics dm = new DisplayMetrics();
                wm.getDefaultDisplay().getRealMetrics(dm);
                if (dm.widthPixels > 0) {
                    screenWidthPx = dm.widthPixels;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public boolean isMonitoring() {
        return monitoringActive.get();
    }

    public String getCaptureSource() {
        return activeCaptureSource;
    }

    public boolean isShizukuReady() {
        try {
            return Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private Process createPrivilegedShellProcess(String command) throws Exception {
        if (isShizukuReady()) {
            try {
                Method m = Shizuku.class.getDeclaredMethod(
                        "newProcess",
                        String[].class,
                        String[].class,
                        String.class
                );
                m.setAccessible(true);
                return (Process) m.invoke(null, new String[]{"sh", "-c", command}, null, null);
            } catch (Throwable ignored) {
            }
        }
        return Runtime.getRuntime().exec(new String[]{"sh", "-c", command});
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
        detectScreenWidth();
        captureDefaultPointerSpeed();

        monitorFuture = executor.submit(() -> {
            if (!isShizukuReady()) {
                monitoringActive.set(false);
                activeCaptureSource = "FALLBACK HUD/SCOPE";
                emitTelemetry(gestureEngine.snapshot(false), "Shizuku OFF • Usando HUD/Osciloscópio");
                return;
            }

            Process process = null;
            try {
                activeCaptureSource = "SHIZUKU GETEVENT";
                emitTelemetry(gestureEngine.snapshot(false), "Shizuku getevent ativo (lado direito)");
                process = createPrivilegedShellProcess("getevent -lt");
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while (monitoringActive.get() && !Thread.currentThread().isInterrupted() && (line = reader.readLine()) != null) {
                        handleGeteventLine(line);
                    }
                }
            } catch (Throwable ex) {
                activeCaptureSource = "FALLBACK HUD/SCOPE";
                String msg = ex.getMessage() != null ? ex.getMessage() : "sem stream";
                emitTelemetry(gestureEngine.snapshot(false), "Fallback ativo (" + msg + ")");
            } finally {
                if (process != null) {
                    process.destroy();
                }
                monitoringActive.set(false);
                activeCaptureSource = "PAUSADO";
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
        activeCaptureSource = "PAUSADO";
        restoreSystemDefaults();
    }

    public void resetAll(boolean clearLearnedHistory) {
        stopGestureMonitoring();
        currentSlot = 0;
        aimSlot = -1;
        slotX.clear();
        slotY.clear();
        slotActive.clear();
        gestureEngine.resetSession(clearLearnedHistory);
        restoreSystemDefaults();
        emitTelemetry(gestureEngine.snapshot(false), "Calibração resetada");
    }

    public void onExternalTouchPulse(float rawY, int actionType, long nowNs) {
        if (actionType == 0) {
            latchedBrakeSpeed = null;
            gestureEngine.onTouchDown(rawY, nowNs);
            emitTelemetry(gestureEngine.snapshot(true), "Impulso HUD/Fallback");
        } else if (actionType == 2) {
            GestureBrakeEngine.GestureTelemetry t = gestureEngine.onTouchMove(rawY, nowNs);
            applyDynamicPointerBrake(t);
            emitTelemetry(t, t.brakingEngaged ? "Freio Curva S ativo" : "Rastreando puxada");
        } else if (actionType == 1) {
            GestureBrakeEngine.GestureTelemetry t = gestureEngine.onTouchUp(rawY, nowNs);
            latchedBrakeSpeed = null;
            restoreSystemDefaults();
            emitTelemetry(t, "Gesto calibrado");
        }
    }

    private void handleGeteventLine(String line) {
        long nowNs = SystemClock.elapsedRealtimeNanos();
        String trimmed = line.trim();
        int lastSpace = trimmed.lastIndexOf(' ');
        if (lastSpace < 0) return;

        String valueToken = trimmed.substring(lastSpace + 1).trim();

        if (trimmed.contains("ABS_MT_SLOT")) {
            try {
                currentSlot = (int) Long.parseLong(valueToken, 16);
            } catch (NumberFormatException ignored) {
            }
            return;
        }

        if (trimmed.contains("ABS_MT_TRACKING_ID")) {
            if ("ffffffff".equalsIgnoreCase(valueToken) || "-1".equals(valueToken)) {
                slotActive.put(currentSlot, false);
                if (currentSlot == aimSlot) {
                    float lastAimY = slotY.containsKey(aimSlot) ? slotY.get(aimSlot) : 0f;
                    GestureBrakeEngine.GestureTelemetry telemetry = gestureEngine.onTouchUp(lastAimY, nowNs);
                    aimSlot = -1;
                    latchedBrakeSpeed = null;
                    restoreSystemDefaults();
                    emitTelemetry(telemetry, "Puxada concluída");
                }
            } else {
                slotActive.put(currentSlot, true);
            }
            return;
        }

        if (trimmed.contains("ABS_MT_POSITION_X")) {
            try {
                float x = (float) Long.parseLong(valueToken, 16);
                slotX.put(currentSlot, x);
                if (aimSlot == -1 && Boolean.TRUE.equals(slotActive.get(currentSlot)) && x >= (screenWidthPx * 0.45f)) {
                    aimSlot = currentSlot;
                    latchedBrakeSpeed = null;
                    float initY = slotY.containsKey(currentSlot) ? slotY.get(currentSlot) : 0f;
                    gestureEngine.onTouchDown(initY, nowNs);
                    emitTelemetry(gestureEngine.snapshot(true), "Dedo de mira travado");
                }
            } catch (NumberFormatException ignored) {
            }
            return;
        }

        if (trimmed.contains("ABS_MT_POSITION_Y")) {
            try {
                float y = (float) Long.parseLong(valueToken, 16);
                slotY.put(currentSlot, y);
                if (aimSlot == -1 && Boolean.TRUE.equals(slotActive.get(currentSlot))) {
                    Float knownX = slotX.get(currentSlot);
                    if (knownX == null || knownX >= (screenWidthPx * 0.45f)) {
                        aimSlot = currentSlot;
                        latchedBrakeSpeed = null;
                        gestureEngine.onTouchDown(y, nowNs);
                    }
                }
                if (currentSlot == aimSlot) {
                    GestureBrakeEngine.GestureTelemetry telemetry = gestureEngine.onTouchMove(y, nowNs);
                    applyDynamicPointerBrake(telemetry);
                    emitTelemetry(telemetry, telemetry.brakingEngaged ? "FREIO CURVA S ATIVO" : "Subindo mira");
                }
            } catch (NumberFormatException ignored) {
            }
            return;
        }

        if (trimmed.contains("BTN_TOUCH") && trimmed.contains("UP")) {
            if (aimSlot != -1) {
                float lastAimY = slotY.containsKey(aimSlot) ? slotY.get(aimSlot) : 0f;
                GestureBrakeEngine.GestureTelemetry telemetry = gestureEngine.onTouchUp(lastAimY, nowNs);
                aimSlot = -1;
                latchedBrakeSpeed = null;
                restoreSystemDefaults();
                emitTelemetry(telemetry, "Gesto calibrado");
            }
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
            Process proc = createPrivilegedShellProcess(cmd);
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
