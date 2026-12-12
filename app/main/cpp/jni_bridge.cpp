#include <jni.h>
#include <algorithm>
#include <cmath>
#include <vector>

namespace {

struct GestureSample {
    float deltaY;
    float velocity;
    float peakDamping;
    float impulseSpeed;
};

constexpr size_t kMaxHistory = 32;
std::vector<GestureSample> g_history;
float g_learnedThresholdPx = 220.0f;
float g_learnedBrakeStrength = 0.65f;

float clampFloat(float value, float minVal, float maxVal) {
    return std::max(minVal, std::min(maxVal, value));
}

float computeBrakeFactor(float progress, float peakDamping, float brakeStrength) {
    // Progress is normalized [0.0..1.0] approaching the pull ceiling
    float p = clampFloat(progress, 0.0f, 1.0f);
    // Aggressive non-linear deceleration near the end of the upward pull
    float ramp = p * p * (3.0f - 2.0f * p);
    float endBoost = std::pow(p, 2.5f);
    float combined = clampFloat((0.6f * ramp + 0.4f * endBoost) * (0.5f + peakDamping) * brakeStrength, 0.0f, 0.92f);
    return 1.0f - combined;
}

void recomputeLearnedModel() {
    if (g_history.empty()) {
        return;
    }

    float sumHeight = 0.0f;
    float sumBrake = 0.0f;
    for (const auto& s : g_history) {
        // Aim slightly conservative on average pull height so overshoot is reduced
        float targetStop = s.deltaY * 0.82f;
        sumHeight += clampFloat(targetStop, 90.0f, 650.0f);

        float speedFactor = clampFloat(s.velocity / 2500.0f, 0.0f, 1.0f);
        float sampleBrake = clampFloat(0.45f + 0.35f * s.peakDamping + 0.15f * speedFactor, 0.35f, 0.90f);
        sumBrake += sampleBrake;
    }

    float count = static_cast<float>(g_history.size());
    g_learnedThresholdPx = clampFloat(sumHeight / count, 90.0f, 650.0f);
    g_learnedBrakeStrength = clampFloat(sumBrake / count, 0.35f, 0.90f);
}

} // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_com_updow134_ffsenslab_GestureBrakeEngine_nativeResetLearning(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    g_history.clear();
    g_learnedThresholdPx = 220.0f;
    g_learnedBrakeStrength = 0.65f;
}

JNIEXPORT void JNICALL
Java_com_updow134_ffsenslab_GestureBrakeEngine_nativeRecordGesture(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jfloat deltaYAbs,
        jfloat peakVelocityPxPerSec,
        jfloat peakDamping,
        jfloat impulseSpeed) {
    if (deltaYAbs < 25.0f) {
        return;
    }
    if (g_history.size() >= kMaxHistory) {
        g_history.erase(g_history.begin());
    }
    GestureSample sample{
        clampFloat(deltaYAbs, 25.0f, 1200.0f),
        clampFloat(peakVelocityPxPerSec, 0.0f, 8000.0f),
        clampFloat(peakDamping, 0.0f, 1.0f),
        clampFloat(impulseSpeed, 0.1f, 3.0f)
    };
    g_history.push_back(sample);
    recomputeLearnedModel();
}

JNIEXPORT jfloat JNICALL
Java_com_updow134_ffsenslab_GestureBrakeEngine_nativeEvaluateBrakeMultiplier(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jfloat currentDeltaYAbs,
        jfloat currentVelocityPxPerSec,
        jfloat peakDamping,
        jfloat manualThresholdPx) {
    float threshold = (manualThresholdPx > 40.0f) ? manualThresholdPx : g_learnedThresholdPx;
    float safeDelta = std::max(0.0f, currentDeltaYAbs);
    float progress = safeDelta / std::max(1.0f, threshold);

    float baseMultiplier = computeBrakeFactor(progress, peakDamping, g_learnedBrakeStrength);

    // Extra damping when rapid upward swipe velocity spikes near threshold
    if (progress >= 0.70f && currentVelocityPxPerSec > 1200.0f) {
        float velExcess = clampFloat((currentVelocityPxPerSec - 1200.0f) / 3000.0f, 0.0f, 0.35f);
        baseMultiplier = clampFloat(baseMultiplier * (1.0f - velExcess), 0.08f, 1.0f);
    }

    return clampFloat(baseMultiplier, 0.08f, 1.0f);
}

JNIEXPORT jfloat JNICALL
Java_com_updow134_ffsenslab_GestureBrakeEngine_nativeGetLearnedThresholdPx(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    return g_learnedThresholdPx;
}

JNIEXPORT jfloat JNICALL
Java_com_updow134_ffsenslab_GestureBrakeEngine_nativeGetLearnedBrakeStrength(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    return g_learnedBrakeStrength;
}

} // extern "C"
