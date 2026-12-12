package com.updow134.ffsenslab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

public class SCurveScopeView extends View {

    public interface OnGestureProbeListener {
        void onProbeTelemetry(GestureBrakeEngine.GestureTelemetry telemetry, String phaseLabel);
    }

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thresholdPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curvePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint brakeFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private GestureBrakeEngine engine;
    private OnGestureProbeListener probeListener;

    private float peakDamping = 0.68f;
    private float impulseSpeed = 1.00f;
    private float manualThresholdPx = 0f;
    private float currentProgress = 0f;
    private float currentMultiplier = 1.00f;
    private boolean brakingNow = false;

    public SCurveScopeView(Context context) {
        super(context);
        init();
    }

    public SCurveScopeView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setClickable(true);

        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1.5f);
        gridPaint.setColor(Color.parseColor("#1D2942"));

        thresholdPaint.setStyle(Paint.Style.STROKE);
        thresholdPaint.setStrokeWidth(2.2f);
        thresholdPaint.setColor(Color.parseColor("#F59E0B"));
        thresholdPaint.setPathEffect(new DashPathEffect(new float[]{10f, 8f}, 0f));

        curvePaint.setStyle(Paint.Style.STROKE);
        curvePaint.setStrokeWidth(4.5f);
        curvePaint.setStrokeCap(Paint.Cap.ROUND);
        curvePaint.setColor(Color.parseColor("#22D3EE"));

        brakeFillPaint.setStyle(Paint.Style.FILL);
        brakeFillPaint.setColor(Color.parseColor("#26F43F5E"));

        markerPaint.setStyle(Paint.Style.FILL);
        markerPaint.setColor(Color.parseColor("#10B981"));

        labelPaint.setColor(Color.parseColor("#94A3B8"));
        labelPaint.setTextSize(28f);
    }

    public void attachEngine(GestureBrakeEngine engine, OnGestureProbeListener listener) {
        this.engine = engine;
        this.probeListener = listener;
        invalidate();
    }

    public void setCurveParams(float damping, float impulse, float thresholdPx) {
        this.peakDamping = damping;
        this.impulseSpeed = impulse;
        this.manualThresholdPx = thresholdPx;
        invalidate();
    }

    public void syncTelemetry(GestureBrakeEngine.GestureTelemetry telemetry) {
        if (telemetry == null) return;
        float thresh = manualThresholdPx > 40f ? manualThresholdPx : Math.max(40f, telemetry.learnedThresholdPx);
        this.currentProgress = Math.max(0f, Math.min(1.25f, telemetry.deltaYAbs / thresh));
        this.currentMultiplier = telemetry.brakeMultiplier;
        this.brakingNow = telemetry.brakingEngaged;
        invalidate();
    }

    private float evalPreviewMultiplier(float progress) {
        float p = Math.max(0f, Math.min(1f, progress));
        float sCurve = p * p * (3f - 2f * p);
        if (p < 0.72f) {
            float impulseBoost = Math.max(-0.10f, Math.min(0.22f, (impulseSpeed - 1.0f) * 0.14f));
            return Math.max(0.35f, Math.min(1.15f, 1.0f - (sCurve * 0.22f * 0.78f) + impulseBoost));
        }
        float overRatio = Math.max(0f, Math.min(1f, (p - 0.72f) / 0.28f));
        float stepHold = 0.52f + (0.36f * overRatio);
        float dampingBoost = 0.75f + (0.45f * Math.max(0f, Math.min(1f, peakDamping)));
        float totalBrake = Math.max(0.15f, Math.min(0.94f, stepHold * dampingBoost * 0.92f));
        return Math.max(0.06f, Math.min(1.0f, 1.0f - totalBrake));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float padLeft = 24f;
        float padRight = 24f;
        float padTop = 36f;
        float padBottom = 34f;
        float plotW = Math.max(1f, w - padLeft - padRight);
        float plotH = Math.max(1f, h - padTop - padBottom);

        // Grade tática
        for (int i = 0; i <= 4; i++) {
            float gy = padTop + (plotH * i / 4f);
            canvas.drawLine(padLeft, gy, w - padRight, gy, gridPaint);
        }
        for (int j = 0; j <= 5; j++) {
            float gx = padLeft + (plotW * j / 5f);
            canvas.drawLine(gx, padTop, gx, h - padBottom, gridPaint);
        }

        // Zona de frenagem no topo (p >= 0.72)
        float brakeStartX = padLeft + (plotW * 0.72f);
        canvas.drawRect(brakeStartX, padTop, w - padRight, h - padBottom, brakeFillPaint);

        // Linha tracejada do limiar de frenagem
        canvas.drawLine(brakeStartX, padTop, brakeStartX, h - padBottom, thresholdPaint);

        // Curva S completa
        Path curvePath = new Path();
        int steps = 64;
        for (int s = 0; s <= steps; s++) {
            float frac = s / (float) steps;
            float mult = evalPreviewMultiplier(frac);
            float normY = 1f - Math.max(0f, Math.min(1.15f, mult / 1.15f));
            float px = padLeft + (plotW * frac);
            float py = padTop + (plotH * normY);
            if (s == 0) {
                curvePath.moveTo(px, py);
            } else {
                curvePath.lineTo(px, py);
            }
        }
        canvas.drawPath(curvePath, curvePaint);

        // Marcador ativo do gesto atual
        float clampedP = Math.max(0f, Math.min(1f, currentProgress));
        float activeNormY = 1f - Math.max(0f, Math.min(1.15f, currentMultiplier / 1.15f));
        float dotX = padLeft + (plotW * clampedP);
        float dotY = padTop + (plotH * activeNormY);
        markerPaint.setColor(brakingNow ? Color.parseColor("#F43F5E") : Color.parseColor("#10B981"));
        canvas.drawCircle(dotX, dotY, 10f, markerPaint);

        canvas.drawText("IMPULSO", padLeft + 6f, h - 10f, labelPaint);
        canvas.drawText("FREIO TOPO", brakeStartX + 8f, padTop + 24f, labelPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        long now = SystemClock.elapsedRealtimeNanos();
        float y = event.getY();
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            if (engine != null) {
                engine.onTouchDown(y, now);
                GestureBrakeEngine.GestureTelemetry snap = engine.snapshot(true);
                syncTelemetry(snap);
                if (probeListener != null) {
                    probeListener.onProbeTelemetry(snap, "Impulso inicial");
                }
            }
            return true;
        } else if (event.getAction() == MotionEvent.ACTION_MOVE) {
            if (engine != null) {
                GestureBrakeEngine.GestureTelemetry t = engine.onTouchMove(y, now);
                syncTelemetry(t);
                if (probeListener != null) {
                    probeListener.onProbeTelemetry(t, t.brakingEngaged ? "Freio Curva S ativo" : "Subida em curso");
                }
            }
            return true;
        } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
            if (engine != null) {
                GestureBrakeEngine.GestureTelemetry t = engine.onTouchUp(y, now);
                syncTelemetry(t);
                if (probeListener != null) {
                    probeListener.onProbeTelemetry(t, "Amostra calibrada");
                }
            }
            return true;
        }
        return super.onTouchEvent(event);
    }
}
