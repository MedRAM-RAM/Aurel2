package com.aurel.home

/** When the phone's state says that downloads should wait. Pure Kotlin, unit tested; [DownloadGuard] pauses and resumes. */
object HoldCore {
    const val WIFI = "wifi"
    const val BATTERY = "battery"
    const val HEAT = "heat"

    /** [minBattery] 0 and [hotC] 0 switch those checks off. */
    data class Limits(val wifiOnly: Boolean = false, val minBattery: Int = 0, val hotC: Int = 0)

    /**
     * Why downloads wait now, or null. [was] is the answer of a moment ago: a hold that is on ends only with
     * some margin, so downloads don't start and stop around the limit. An unknown battery level never holds.
     */
    fun reason(l: Limits, metered: Boolean, percent: Int, charging: Boolean, tempC: Float, was: String?): String? = when {
        l.wifiOnly && metered -> WIFI
        l.minBattery > 0 && percent >= 0 && !charging && percent < l.minBattery + (if (was == BATTERY) 5 else 0) -> BATTERY
        l.hotC > 0 && tempC >= l.hotC - (if (was == HEAT) 4 else 0) -> HEAT
        else -> null
    }
}
