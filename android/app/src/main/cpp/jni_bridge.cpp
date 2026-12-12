#include <jni.h>
#include <algorithm>
#include <cmath>

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_updow134_ffsensaccellab_NativeEngine_computeNative(
    JNIEnv* env,
    jobject,
    jint dpi,
    jint widthPx,
    jint heightPx,
    jint refreshRate,
    jint fingerMode,
    jdouble extrapolation,
    jdouble pullUpBoost,
    jdouble peakDamping,
    jint combatMode
) {
    double safeDpi = dpi > 0 ? static_cast<double>(dpi) : 450.0;
    double diagIn = std::hypot(static_cast<double>(widthPx), static_cast<double>(heightPx)) / safeDpi;
    double dpiFactor = 440.0 / safeDpi;
    double screenFactor = std::pow(diagIn / 6.5, 0.35);
    double fpsFactor = std::pow(60.0 / static_cast<double>(std::max(60, refreshRate)), 0.15);
    double fingerFactor = (fingerMode == 2) ? 1.03 : ((fingerMode == 4) ? 0.97 : 1.00);

    // S-Curve: fast initial lift, damped top-end ceiling to prevent overshoot above head height
    double rawAccel = (extrapolation > 1.0) ? std::pow(extrapolation, 1.22) : extrapolation;
    double dampFactor = 1.0 - (std::max(0.0, std::min(1.0, peakDamping)) * 0.24);
    double modeFactor = (combatMode == 1) ? 1.06 : ((combatMode == 2) ? 0.89 : 1.00);

    double mult = dpiFactor * screenFactor * fpsFactor * fingerFactor * rawAccel * dampFactor * modeFactor;
    double extra = std::max(0.0, extrapolation - 1.0);

    // Soft-knee saturation prevents uncontrollable 200.0 spikes that cause overshoot
    auto softCap = [](double v) -> double {
        double bounded = std::max(0.0, v);
        if (bounded > 165.0) {
            double excess = bounded - 165.0;
            bounded = 165.0 + (33.0 * std::tanh(excess / 55.0));
        }
        bounded = std::min(198.0, bounded);
        return std::round(bounded * 10.0) / 10.0;
    };

    double geral = softCap(138.0 * mult * (pullUpBoost + extra * 0.26));
    double redDot = softCap(146.0 * mult * 0.94 * (pullUpBoost + extra * 0.20));
    double scope2x = softCap(136.0 * mult * 0.89 * (1.0 + (pullUpBoost - 1.0) * 0.55 + extra * 0.12));
    double scope4x = softCap(122.0 * mult * 0.83 * (1.0 + extra * 0.06));
    double awm = softCap(98.0 * mult * 0.76);
    double freeLook = softCap(geral * 0.78);

    jdouble values[7] = {
        geral,
        redDot,
        scope2x,
        scope4x,
        awm,
        freeLook,
        std::round(mult * 100.0) / 100.0
    };

    jdoubleArray out = env->NewDoubleArray(7);
    if (out != nullptr) {
        env->SetDoubleArrayRegion(out, 0, 7, values);
    }
    return out;
}
