#include "ffsens_engine.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <fstream>
#include <jni.h>
#include <string>

namespace ffsenslab {

namespace {

int findPidByPackage(const std::string& packageName) {
    if (packageName.empty()) return -1;

    std::string cmd = "pidof " + packageName + " 2>/dev/null";
    FILE* pipe = popen(cmd.c_str(), "r");
    if (!pipe) return -1;

    int pid = -1;
    if (fscanf(pipe, "%d", &pid) != 1) {
        pid = -1;
    }
    pclose(pipe);
    return pid;
}

} // namespace

TelemetrySnapshot readPassiveTelemetry(const std::string& packageName) {
    TelemetrySnapshot snap;
    snap.pid = findPidByPackage(packageName);
    if (snap.pid <= 0) {
        return snap;
    }

    snap.running = true;

    std::string statusPath = "/proc/" + std::to_string(snap.pid) + "/status";
    std::ifstream statusStream(statusPath);
    std::string line;
    while (std::getline(statusStream, line)) {
        if (line.rfind("VmRSS:", 0) == 0) {
            long rss = 0;
            if (sscanf(line.c_str(), "VmRSS: %ld kB", &rss) == 1) {
                snap.rssKb = rss;
            }
            break;
        }
    }

    std::string mapsPath = "/proc/" + std::to_string(snap.pid) + "/maps";
    std::ifstream mapsStream(mapsPath);
    int libCount = 0;
    while (std::getline(mapsStream, line)) {
        if (line.find(".so") != std::string::npos) {
            libCount++;
        }
    }
    snap.soCount = libCount;

    return snap;
}

void HudCycleEngine::reset() {
    mode = 0;
    lastRaw = 0.0f;
    prevDelta = 0.0f;
    activeValue = 0.0f;
    wavePhase = 0.0f;
}

HudCycleResult HudCycleEngine::step(float currentHudValue, bool eliminatedEvent, const HudCycleConfig& cfg) {
    HudCycleResult out;

    if (!std::isfinite(currentHudValue)) {
        currentHudValue = lastRaw;
    }
    currentHudValue = std::clamp(currentHudValue, 0.0f, 1.0f);

    float delta = currentHudValue - lastRaw;
    bool reversed = ((delta > 0.0f && prevDelta < 0.0f) ||
                     (delta < 0.0f && prevDelta > 0.0f)) &&
                    (std::fabs(delta) > 0.02f);

    float effectiveDelta = reversed ? (delta * (1.0f - std::clamp(cfg.reversalDamping, 0.0f, 0.95f))) : delta;

    if (eliminatedEvent && mode != 0) {
        mode = 2; // POST_ELIM_DECAY
    } else if (!eliminatedEvent && currentHudValue >= cfg.criticalThreshold) {
        mode = 1; // CRITICAL_SUSTAIN
        activeValue = std::max(activeValue, cfg.criticalThreshold);
    }

    switch (mode) {
        case 0: { // TRACKING
            activeValue = std::clamp(lastRaw + effectiveDelta, 0.0f, 1.0f);
            break;
        }
        case 1: { // CRITICAL_SUSTAIN
            wavePhase += 0.13f;
            if (wavePhase > 6.2831853f) {
                wavePhase -= 6.2831853f;
            }
            float organicWave = std::sin(wavePhase) * cfg.microWaveAmp;
            float target = std::clamp(cfg.criticalThreshold + organicWave, 0.0f, 1.0f);
            float blend = std::clamp(1.0f - (cfg.sustainHold * 0.25f), 0.05f, 1.0f);
            activeValue = std::clamp(activeValue + ((target - activeValue) * blend), 0.0f, 1.0f);
            break;
        }
        case 2: { // POST_ELIM_DECAY
            activeValue -= std::max(0.001f, cfg.decayPerStep);
            float floorVal = std::clamp(currentHudValue, 0.0f, cfg.criticalThreshold * 0.5f);
            if (activeValue <= floorVal) {
                activeValue = floorVal;
                mode = 0;
            }
            break;
        }
        default: {
            mode = 0;
            activeValue = currentHudValue;
            break;
        }
    }

    prevDelta = delta;
    lastRaw = currentHudValue;

    out.outputValue = activeValue;
    out.modeCode = mode;
    out.atCritical = (mode == 1);
    out.directionReversed = reversed;
    return out;
}

} // namespace ffsenslab

namespace {
ffsenslab::HudCycleEngine gEngine;
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_updow134_ffsenslab_NativeBridge_nativeReadTelemetry(
        JNIEnv* env,
        jobject /* thiz */,
        jstring packageName_) {
    const char* chars = env->GetStringUTFChars(packageName_, nullptr);
    std::string pkg = chars ? chars : "";
    if (chars) {
        env->ReleaseStringUTFChars(packageName_, chars);
    }

    ffsenslab::TelemetrySnapshot snap = ffsenslab::readPassiveTelemetry(pkg);
    jintArray result = env->NewIntArray(4);
    if (!result) return nullptr;

    jint buf[4];
    buf[0] = snap.pid;
    buf[1] = snap.running ? 1 : 0;
    buf[2] = static_cast<jint>(std::min<long>(snap.rssKb, 2147483647L));
    buf[3] = snap.soCount;

    env->SetIntArrayRegion(result, 0, 4, buf);
    return result;
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_updow134_ffsenslab_NativeBridge_nativeStepHudCycle(
        JNIEnv* env,
        jobject /* thiz */,
        jfloat currentHudValue,
        jboolean eliminatedEvent,
        jfloat criticalThreshold,
        jfloat sustainHold,
        jfloat decayPerStep,
        jfloat reversalDamping,
        jfloat microWaveAmp,
        jfloatArray outArray_) {
    ffsenslab::HudCycleConfig cfg;
    cfg.criticalThreshold = criticalThreshold;
    cfg.sustainHold = sustainHold;
    cfg.decayPerStep = decayPerStep;
    cfg.reversalDamping = reversalDamping;
    cfg.microWaveAmp = microWaveAmp;

    ffsenslab::HudCycleResult res = gEngine.step(currentHudValue, eliminatedEvent == JNI_TRUE, cfg);

    if (outArray_ == nullptr) return nullptr;
    jfloat buf[4];
    buf[0] = res.outputValue;
    buf[1] = static_cast<jfloat>(res.modeCode);
    buf[2] = res.atCritical ? 1.0f : 0.0f;
    buf[3] = res.directionReversed ? 1.0f : 0.0f;
    env->SetFloatArrayRegion(outArray_, 0, 4, buf);
    return outArray_;
}

extern "C" JNIEXPORT void JNICALL
Java_com_updow134_ffsenslab_NativeBridge_nativeResetCycle(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    gEngine.reset();
}
