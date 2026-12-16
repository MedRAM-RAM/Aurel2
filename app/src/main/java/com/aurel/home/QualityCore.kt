package com.aurel.home

/** A starting point for the download limits, from the phone's screen and the free space of the media library. */
object QualityCore {
    class Suggestion(val resolution: Int, val maxGb: Int)

    /** [shortSidePx] is the screen's shorter side; 0 [Suggestion.maxGb] means no limit. */
    fun suggest(shortSidePx: Int, freeBytes: Long): Suggestion {
        val resolution = when {
            shortSidePx >= 1600 -> 2160
            shortSidePx >= 1000 -> 1080
            shortSidePx >= 700 -> 720
            else -> 480
        }
        val freeGb = freeBytes / (1L shl 30)
        val gb = when {
            freeGb < 16 -> 2
            freeGb < 64 -> 4
            freeGb < 256 -> 8
            else -> 0
        }
        return Suggestion(resolution, gb)
    }
}
