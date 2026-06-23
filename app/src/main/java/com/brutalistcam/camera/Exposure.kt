package com.brutalistcam.camera

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Standard photographic exposure scales plus the formatting helpers used by
 * both the manual dials and the gallery technical stamp. Values are clamped to
 * the physical ranges reported by [CameraCharacteristics] at runtime.
 */
object Exposure {

    private const val NANOS_PER_SECOND = 1_000_000_000L

    /** Canonical 1/3-stop ISO sensitivities. Filtered to the sensor range. */
    val STANDARD_ISO: List<Int> = listOf(
        25, 32, 40, 50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640,
        800, 1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000, 6400, 8000,
        10000, 12800,
    )

    /** Sub-second shutter denominators (1/x), fast to slow. */
    private val SHUTTER_DENOMINATORS = listOf(
        8000, 6400, 5000, 4000, 3200, 2500, 2000, 1600, 1250, 1000, 800, 640,
        500, 400, 320, 250, 200, 160, 125, 100, 80, 60, 50, 40, 30, 25, 20, 15,
        13, 10, 8, 6, 5, 4, 3, 2,
    )

    /** Whole-second shutter speeds, fast to slow. */
    private val SHUTTER_SECONDS = listOf(1, 2, 4, 8, 15, 30)

    /** Full ordered shutter scale in nanoseconds, fastest first. */
    val STANDARD_SHUTTER_NANOS: List<Long> = buildList {
        SHUTTER_DENOMINATORS.forEach { add(NANOS_PER_SECOND / it) }
        SHUTTER_SECONDS.forEach { add(it * NANOS_PER_SECOND) }
    }

    fun isoStepsWithin(min: Int, max: Int): List<Int> {
        val filtered = STANDARD_ISO.filter { it in min..max }
        return filtered.ifEmpty { listOf(min, max).distinct() }
    }

    fun shutterStepsWithin(minNanos: Long, maxNanos: Long): List<Long> {
        val filtered = STANDARD_SHUTTER_NANOS.filter { it in minNanos..maxNanos }
        return filtered.ifEmpty { listOf(minNanos, maxNanos).distinct() }
    }

    /** Snap an arbitrary exposure time to the nearest entry in [steps]. */
    fun nearest(value: Long, steps: List<Long>): Long =
        steps.minByOrNull { abs(it - value) } ?: value

    fun nearestIso(value: Int, steps: List<Int>): Int =
        steps.minByOrNull { abs(it - value) } ?: value

    /** Compact dial label: "60" for 1/60s, "1\"" for whole seconds. */
    fun shutterDialLabel(nanos: Long): String = if (nanos < NANOS_PER_SECOND) {
        (NANOS_PER_SECOND.toDouble() / nanos).roundToInt().toString()
    } else {
        "${(nanos.toDouble() / NANOS_PER_SECOND).roundToInt()}\""
    }

    /** Full stamp label: "1/649" for sub-second, "2\"" for whole seconds. */
    fun shutterFullLabel(nanos: Long): String = if (nanos < NANOS_PER_SECOND) {
        "1/${(NANOS_PER_SECOND.toDouble() / nanos).roundToInt()}"
    } else {
        "${(nanos.toDouble() / NANOS_PER_SECOND).roundToInt()}\""
    }

    /** Seconds -> nanoseconds helper used when restoring EXIF exposure values. */
    fun secondsToNanos(seconds: Double): Long = (seconds * NANOS_PER_SECOND).roundToLong()

    /**
     * Exposure-compensation label as a signed mixed fraction: "0", "+2",
     * "-1 2/5", "+1/3". [stepNum]/[stepDen] is the device's AE compensation
     * step (e.g. 1/3 EV); the value is index * step.
     */
    fun evLabel(stepIndex: Int, stepNum: Int, stepDen: Int): String {
        if (stepIndex == 0 || stepDen == 0) return "0"
        val totalNum = stepIndex * stepNum
        val sign = if (totalNum < 0) "-" else "+"
        val abs = kotlin.math.abs(totalNum)
        val whole = abs / stepDen
        val rem = abs % stepDen
        if (rem == 0) return "$sign$whole"
        val g = gcd(rem, stepDen)
        val fraction = "${rem / g}/${stepDen / g}"
        return if (whole == 0) "$sign$fraction" else "$sign$whole $fraction"
    }

    private fun gcd(a: Int, b: Int): Int {
        var x = a
        var y = b
        while (y != 0) {
            val t = y
            y = x % y
            x = t
        }
        return if (x == 0) 1 else x
    }
}
