#pragma once

#include <string>
#include <cstdint>

namespace ffsenslab {

struct TelemetrySnapshot {
    int pid = -1;
    bool running = false;
    long rssKb = 0;
    int soCount = 0;
};

struct HudCycleConfig {
    float criticalThreshold = 0.78f;
    float sustainHold = 0.88f;
    float decayPerStep = 0.045f;
    float reversalDamping = 0.55f;
    float microWaveAmp = 0.0025f;
};

struct HudCycleResult {
    float outputValue = 0.0f;
    int modeCode = 0;       // 0 = TRACKING, 1 = CRITICAL_SUSTAIN, 2 = POST_ELIM_DECAY
    bool atCritical = false;
    bool directionReversed = false;
};

class HudCycleEngine {
public:
    void reset();
    HudCycleResult step(float currentHudValue, bool eliminatedEvent, const HudCycleConfig& cfg);

private:
    int mode = 0;
    float lastRaw = 0.0f;
    float prevDelta = 0.0f;
    float activeValue = 0.0f;
    float wavePhase = 0.0f;
};

TelemetrySnapshot readPassiveTelemetry(const std::string& packageName);

} // namespace ffsenslab
