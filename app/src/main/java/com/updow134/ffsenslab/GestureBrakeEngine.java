package com.updow134.ffsenslab;

public class GestureBrakeEngine {

    public static class GestureTelemetry {
        public final boolean active;
        public final boolean brakingEngaged;
        public final float deltaYAbs;
        public final float peakVelocityPxPerSec;
        public final float brakeMultiplier;
        public final float learnedThresholdPx;
        public final float learnedBrakeStrength;
        public final int completedGestures;

        public GestureTelemetry(
                boolean active,
                boolean brakingEngaged,
                float deltaYAbs,
                float peakVelocityPxPerSec,
                float brakeMultiplier,
                float learnedThresholdPx,
                float learnedBrakeStrength,
                int completedGestures
        ) {
            this.active = active;
            this.brakingEngaged = brakingEngaged;
            this.deltaYAbs = deltaYAbs;
            this.peakVelocityPxPerSec = peakVelocityPxPerSec;
            this.brakeMultiplier = brakeMultiplier;
            this.learnedThresholdPx = learnedThresholdPx;
            this.learnedBrakeStrength = learnedBrakeStrength;
            this.completedGestures = completedGestures;
        }
    }

    static {
        System.loadLibrary("ffsenslab_jni");
    }

    private native void nativeResetLearning();
    private native void nativeRecordGesture(
            float deltaYAbs,
            float peakVelocityPxPerSec,
            float peakDamping,
            float impulseSpeed
    );
    private native float nativeEvaluateBrakeMultiplier(
            float currentDeltaYAbs,
            float currentVelocityPxPerSec,
            float peakDamping,
            float manualThresholdPx,
            float impulseSpeed
    );
    private native float nativeGetLearnedThresholdPx();
    private native float nativeGetLearnedBrakeStrength();

    private boolean isTracking = false;
    private float startY = 0f;
    private float lastY = 0f;
    private long lastTimeNs = 0L;
    private float maxDeltaYAbs = 0f;
    private float peakVelocity = 0f;
    private boolean brakeEngaged = false;
    private float currentMultiplier = 1.0f;
    private int completedCount = 0;

    public float peakDamping = 0.68f;
    public float impulseSpeed = 1.0f;
    public float manualThresholdPx = 0f;

    public synchronized void onTouchDown(float y, long timestampNs) {
        isTracking = true;
        startY = y;
        lastY = y;
        lastTimeNs = timestampNs;
        maxDeltaYAbs = 0f;
        peakVelocity = 0f;
        brakeEngaged = false;
        currentMultiplier = 1.0f;
    }

    public synchronized GestureTelemetry onTouchMove(float y, long timestampNs) {
        if (!isTracking) {
            onTouchDown(y, timestampNs);
        }

        float dy = y - startY;
        float upwardDelta = dy < 0f ? Math.abs(dy) : 0f;
        if (upwardDelta > maxDeltaYAbs) {
            maxDeltaYAbs = upwardDelta;
        }

        long diffNs = Math.max(1_000_000L, timestampNs - lastTimeNs);
        float dtSec = diffNs / 1_000_000_000.0f;
        float instantVelocity = Math.abs(y - lastY) / dtSec;
        if (instantVelocity > peakVelocity) {
            peakVelocity = instantVelocity;
        }

        lastY = y;
        lastTimeNs = timestampNs;

        float multiplier = nativeEvaluateBrakeMultiplier(
                upwardDelta,
                instantVelocity,
                peakDamping,
                manualThresholdPx,
                impulseSpeed
        );
        currentMultiplier = multiplier;
        brakeEngaged = multiplier < 0.78f;

        return snapshot(true);
    }

    public synchronized GestureTelemetry onTouchUp(float y, long timestampNs) {
        if (isTracking) {
            onTouchMove(y, timestampNs);
            if (maxDeltaYAbs >= 20f && maxDeltaYAbs <= 360f) {
                nativeRecordGesture(maxDeltaYAbs, peakVelocity, peakDamping, impulseSpeed);
                completedCount += 1;
            }
        }
        isTracking = false;
        brakeEngaged = false;
        currentMultiplier = 1.0f;
        return snapshot(false);
    }

    public synchronized void resetSession(boolean clearLearnedHistory) {
        isTracking = false;
        brakeEngaged = false;
        currentMultiplier = 1.0f;
        maxDeltaYAbs = 0f;
        peakVelocity = 0f;
        if (clearLearnedHistory) {
            nativeResetLearning();
            completedCount = 0;
        }
    }

    public synchronized GestureTelemetry snapshot() {
        return snapshot(isTracking);
    }

    public synchronized GestureTelemetry snapshot(boolean active) {
        return new GestureTelemetry(
                active,
                brakeEngaged,
                maxDeltaYAbs,
                peakVelocity,
                currentMultiplier,
                nativeGetLearnedThresholdPx(),
                nativeGetLearnedBrakeStrength(),
                completedCount
        );
    }
}
