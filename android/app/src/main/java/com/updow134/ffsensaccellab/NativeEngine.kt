package com.updow134.ffsensaccellab

object NativeEngine {
    init {
        System.loadLibrary("ffsensengine")
    }

    external fun computeNative(
        dpi: Int,
        widthPx: Int,
        heightPx: Int,
        refreshRate: Int,
        fingerMode: Int,
        extrapolation: Double,
        pullUpBoost: Double,
        peakDamping: Double,
        combatMode: Int
    ): DoubleArray
}
