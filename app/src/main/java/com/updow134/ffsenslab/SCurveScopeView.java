package com.updow134.ffsenslab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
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
    private final Paint curveGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curvePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint areaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint brakeFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markerHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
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
        gridPaint.setStrokeWidth(1.3f);
        gridPaint.setColor(Color.parseColor("#182540"));

        thresholdPaint.setStyle(Paint.Style.STROKE);
        thresholdPaint.setStrokeWidth(2.2f);
        thresholdPaint.setColor(Color.parseColor("#F59E0B"));
        thresholdPaint.setPathEffect(new DashPathEffect(new float[]{12f, 8f}, 0f));

        curveGlowPaint.setStyle(Paint.Style.STROKE);
        curveGlowPaint.setStrokeWidth(11f);
        curveGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        curveGlowPaint.setColor(Color.parseColor("#3322D3EE"));

        curvePaint.setStyle(Paint.Style.STROKE);
        curvePaint.setStrokeWidth(4.5f);
        curvePaint.setStrokeCap(Paint.Cap.ROUND);
        curvePaint.setColor(Color.parseColor("#22D3EE"));

        areaPaint.setStyle(Paint.Style.FILL);

        brakeFillPaint.setStyle(Paint.Style.FILL);
        brakeFillPaint.setColor(Color.parseColor("#1EF43F5E"));

        markerHaloPaint.setStyle(Paint.Style.FILL);
        markerHaloPaint.setColor(Color.parseColor("#4010B981"));

        markerPaint.setStyle(Paint.Style.FILL);
        markerPaint.setColor(Color.parseColor("#10B981"));

        labelPaint.setColor(Color.parseColor("#94A3B8"));
        labelPaint.setTextSize(26f);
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
        float thresh = manualThresholdPx > 35f ? manualThresholdPx : Math.max(35f, telemetry.learnedThresholdPx);
        this.currentProgress = Math.max(0f, Math.min(1.25f, telemetry.deltaYAbs / thresh));
        this.currentMultiplier = telemetry.brakeMultiplier;
        this.brakingNow = telemetry.brakingEngaged;
        invalidate();
    }

    private float evalPreviewMultiplier(float progress) {
        float p = Math.max(0f, Math.min(1f, progress));
        float sCurve = p * p * (3f - 2f * p);
        if (p < 0.70f) {
            float impulseBoost = Math.max(-0.10f, Math.min(0.25f, (impulseSpeed - 1.0f) * 0.16f));
            return Math.max(0.35f, Math.min(1.20f, 1.0f - (sCurve * 0.20f * 0.78f) + impulseBoost));
        }
        float overRatio = Math.max(0f, Math.min(1f, (p - 0.70f) / 0.30f));
        float stepHold = 0.54f + (0.36f * overRatio);
        float dampingBoost = 0.76f + (0.45f * Math.max(0f, Math.min(1f, peakDamping)));
        float totalBrake = Math.max(0.15f, Math.min(0.94f, stepHold * dampingBoost * 0.92f));
        return Math.max(0.06f, Math.min(1.0f, 1.0f - totalBrake));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float padLeft = 22f;
        float padRight = 22f;
        float padTop = 34f;
        float padBottom = 32f;
        float plotW = Math.max(1f, w - padLeft - padRight);
        float plotH = Math.max(1f, h - padTop - padBottom);

        for (int i = 0; i <= 4; i++) {
            float gy = padTop + (plotH * i / 4f);
            canvas.drawLine(padLeft, gy, w - padRight, gy, gridPaint);
        }
        for (int j = 0; j <= 6; j++) {
            float gx = padLeft + (plotW * j / 6f);
            canvas.drawLine(gx, padTop, gx, h - padBottom, gridPaint);
        }

        float brakeStartX = padLeft + (plotW * 0.70f);
        canvas.drawRect(brakeStartX, padTop, w - padRight, h - padBottom, brakeFillPaint);
        canvas.drawLine(brakeStartX, padTop, brakeStartX, h - padBottom, thresholdPaint);

        Path curvePath = new Path();
        Path areaPath = new Path();
        int steps = 72;
        for (int s = 0; s <= steps; s++) {
            float frac = s / (float) steps;
            float mult = evalPreviewMultiplier(frac);
            float normY = 1f - Math.max(0f, Math.min(1.20f, mult / 1.20f));
            float px = padLeft + (plotW * frac);
            float py = padTop + (plotH * normY);
            if (s == 0) {
                curvePath.moveTo(px, py);
                areaPath.moveTo(px, h - padBottom);
                areaPath.lineTo(px, py);
            } else {
                curvePath.lineTo(px, py);
                areaPath.lineTo(px, py);
            }
            if (s == steps) {
                areaPath.lineTo(px, h - padBottom);
                areaPath.close();
            }
        }

        areaPaint.setShader(new LinearGradient(
                0f, padTop, 0f, h - padBottom,
                Color.parseColor("#3822D3EE"),
                Color.parseColor("#00060911"),
                Shader.TileMode.CLAMP
        ));
        canvas.drawPath(areaPath, areaPaint);
        canvas.drawPath(curvePath, curveGlowPaint);
        canvas.drawPath(curvePath, curvePaint);

        float clampedP = Math.max(0f, Math.min(1f, currentProgress));
        float activeNormY = 1f - Math.max(0f, Math.min(1.20f, currentMultiplier / 1.20f));
        float dotX = padLeft + (plotW * clampedP);
        float dotY = padTop + (plotH * activeNormY);

        markerHaloPaint.setColor(brakingNow ? Color.parseColor("#4DF43F5E") : Color.parseColor("#4D10B981"));
        markerPaint.setColor(brakingNow ? Color.parseColor("#F43F5E") : Color.parseColor("#10B981"));
        canvas.drawCircle(dotX, dotY, 18f, markerHaloPaint);
        canvas.drawCircle(dotX, dotY, 9f, markerPaint);

        canvas.drawText("IMPULSO", padLeft + 6f, h - 9f, labelPaint);
        canvas.drawText("FREIO CAPA", brakeStartX + 8f, padTop + 22f, labelPaint);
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
