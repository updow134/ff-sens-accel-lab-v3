package com.updow134.ffsensaccellab;

interface IShellService {
    void destroy() = 16777114;
    String applySystemBoost(boolean enable, float targetHz, double accelCurve, double pullBoost, double dampingLevel, int combatMode) = 1;
    String readTelemetry() = 2;
}
