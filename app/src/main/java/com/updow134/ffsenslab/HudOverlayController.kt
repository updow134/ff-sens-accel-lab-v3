package com.updow134.ffsenslab

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

class HudOverlayController(
    private val context: Context,
    private val onStateUpdated: (HudCycleState) -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var hudView: View? = null
    private var statusText: TextView? = null
    private var params = WindowManager.LayoutParams()
    private var isAttached = false

    private var pendingElimination = false
    private var lastY = 0f
    private var normalizedHudPos = 0.25f

    private var criticalThreshold = 0.78f
    private var sustainHold = 0.88f
    private var decayPerStep = 0.045f
    private var reversalDamping = 0.55f
    private var microWaveAmp = 0.0025f

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            pendingElimination = true
            pushCycleStep(normalizedHudPos)
            return true
        }
    })

    fun configureCycle(
        criticalThreshold: Float = this.criticalThreshold,
        sustainHold: Float = this.sustainHold,
        decayPerStep: Float = this.decayPerStep,
        reversalDamping: Float = this.reversalDamping,
        microWaveAmp: Float = this.microWaveAmp
    ) {
        this.criticalThreshold = criticalThreshold.coerceIn(0.1f, 0.99f)
        this.sustainHold = sustainHold.coerceIn(0.0f, 0.98f)
        this.decayPerStep = decayPerStep.coerceIn(0.002f, 0.25f)
        this.reversalDamping = reversalDamping.coerceIn(0.0f, 0.95f)
        this.microWaveAmp = microWaveAmp.coerceIn(0.0f, 0.02f)
    }

    fun triggerEliminationGesture() {
        pendingElimination = true
        pushCycleStep(normalizedHudPos)
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (isAttached) return

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 16)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 28f
                setColor(Color.parseColor("#CC141820"))
                setStroke(3, Color.parseColor("#4DA3FF"))
            }
        }

        val tv = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            text = "FF | HUD 0.25 | TRACKING"
        }
        container.addView(tv)
        statusText = tv

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 80
            y = 260
        }

        container.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = event.rawY - lastY
                    lastY = event.rawY
                    params.y = (params.y + dy.toInt()).coerceAtLeast(0)
                    windowManager.updateViewLayout(container, params)

                    normalizedHudPos = (1.0f - (params.y / 1400f)).coerceIn(0.0f, 1.0f)
                    pushCycleStep(normalizedHudPos)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    true
                }
                else -> false
            }
        }

        hudView = container
        windowManager.addView(container, params)
        isAttached = true
    }

    fun pushCycleStep(hudValue: Float) {
        normalizedHudPos = hudValue.coerceIn(0.0f, 1.0f)
        val consumeElim = pendingElimination
        pendingElimination = false

        val state = NativeBridge.stepHudCycle(
            currentHudValue = normalizedHudPos,
            eliminatedEvent = consumeElim,
            criticalThreshold = criticalThreshold,
            sustainHold = sustainHold,
            decayPerStep = decayPerStep,
            reversalDamping = reversalDamping,
            microWaveAmp = microWaveAmp
        )

        val borderColor = when {
            state.atCritical -> Color.parseColor("#FF5252")
            state.modeCode == 2 -> Color.parseColor("#FFD166")
            else -> Color.parseColor("#4DA3FF")
        }

        (hudView?.background as? GradientDrawable)?.setStroke(3, borderColor)
        statusText?.text = "FF | HUD ${"%.2f".format(state.outputValue)} | ${state.modeName}"
        onStateUpdated(state)
    }

    fun hide() {
        if (!isAttached) return
        hudView?.let { windowManager.removeView(it) }
        hudView = null
        statusText = null
        isAttached = false
    }
}
