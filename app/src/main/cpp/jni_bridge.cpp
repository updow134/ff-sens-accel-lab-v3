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
constexpr float kMaxValidSamplePx = 360.0f;
std::vector<GestureSample> g_history;
float g_learnedThresholdPx = 165.0f;
float g_learnedBrakeStrength = 0.78f;

float clampFloat(float value, float minVal, float maxVal) {
    return std::max(minVal, std::min(maxVal, value));
}

float computeSCurveBrake(float progress, float peakDamping, float brakeStrength, float impulseSpeed) {
    float p = clampFloat(progress, 0.0f, 1.0f);
    float sCurve = p * p * (3.0f - 2.0f * p);

    if (p < 0.70f) {
        float impulseBoost = clampFloat((impulseSpeed - 1.0f) * 0.16f, -0.10f, 0.25f);
        float gentle = sCurve * 0.20f * brakeStrength;
        return clampFloat(1.0f - gentle + impulseBoost, 0.35f, 1.20f);
    }

    float overRatio = clampFloat((p - 0.70f) / 0.30f, 0.0f, 1.0f);
    float stepHold = 0.54f + 0.36f * overRatio;
    float dampingBoost = 0.76f + 0.45f * clampFloat(peakDamping, 0.0f, 1.0f);
    float totalBrake = clampFloat(stepHold * dampingBoost * (0.65f + 0.35f * brakeStrength), 0.15f, 0.94f);
    return clampFloat(1.0f - totalBrake, 0.06f, 1.0f);
}

void recomputeLearnedModel() {
    if (g_history.empty()) return;

    float sumHeight = 0.0f;
    float sumBrake = 0.0f;
    for (const auto& s : g_history) {
        float targetStop = s.deltaY * 0.74f;
        sumHeight += clampFloat(targetStop, 70.0f, 270.0f);

        float speedFactor = clampFloat(s.velocity / 2000.0f, 0.0f, 1.0f);
        float sampleBrake = clampFloat(
            0.60f + 0.25f * s.peakDamping + 0.15f * speedFactor,
            0.55f,
            0.92f
        );
        sumBrake += sampleBrake;
    }

    float count = static_cast<float>(g_history.size());
    g_learnedThresholdPx = clampFloat(sumHeight / count, 70.0f, 270.0f);
    g_learnedBrakeStrength = clampFloat(sumBrake / count, 0.55f, 0.92f);
}

} // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_com_updow134_ffsenslab_GestureBrakeEngine_nativeResetLearning(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    g_history.clear();
    g_learnedThresholdPx = 165.0f;
    g_learnedBrakeStrength = 0.78f;
}

JNIEXPORT void JNICALL
Java_com_updow134_ffsenslab_GestureBrakeEngine_nativeRecordGesture(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jfloat deltaYAbs,
        jfloat peakVelocityPxPerSec,
        jfloat peakDamping,
        jfloat impulseSpeed) {
    if (deltaYAbs < 20.0f || deltaYAbs > kMaxValidSamplePx) return;
    if (g_history.size() >= kMaxHistory) {
        g_history.erase(g_history.begin());
    }
    g_history.push_back(GestureSample{
        clampFloat(deltaYAbs, 20.0f, kMaxValidSamplePx),
        clampFloat(peakVelocityPxPerSec, 0.0f, 8500.0f),
        clampFloat(peakDamping, 0.0f, 1.0f),
        clampFloat(impulseSpeed, 0.1f, 3.0f)
    });
    recomputeLearnedModel();
}

JNIEXPORT jfloat JNICALL
Java_com_updow134_ffsenslab_GestureBrakeEngine_nativeEvaluateBrakeMultiplier(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jfloat currentDeltaYAbs,
        jfloat currentVelocityPxPerSec,
        jfloat peakDamping,
        jfloat manualThresholdPx,
        jfloat impulseSpeed) {
    float threshold = (manualThresholdPx > 35.0f) ? manualThresholdPx : g_learnedThresholdPx;
    float safeDelta = std::max(0.0f, currentDeltaYAbs);
    float progress = safeDelta / std::max(1.0f, threshold);

    float mult = computeSCurveBrake(progress, peakDamping, g_learnedBrakeStrength, impulseSpeed);

    if (progress >= 0.66f && currentVelocityPxPerSec > 850.0f) {
        float velExcess = clampFloat((currentVelocityPxPerSec - 850.0f) / 2200.0f, 0.0f, 0.45f);
        mult = clampFloat(mult * (1.0f - velExcess), 0.06f, 1.20f);
    }

    return clampFloat(mult, 0.06f, 1.20f);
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
