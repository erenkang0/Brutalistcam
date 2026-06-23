package com.brutalistcam.camera

import android.util.Size
import com.brutalistcam.data.AspectRatioOption
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Size selection helpers that keep the sensor stream aspect-accurate. */
object SizeUtils {

    private const val ASPECT_TOLERANCE = 0.03f
    private const val MAX_PREVIEW_LONG_EDGE = 1920

    private fun Size.longEdge(): Int = max(width, height)
    private fun Size.shortEdge(): Int = min(width, height)
    private fun Size.aspect(): Float = longEdge().toFloat() / shortEdge().toFloat()
    private fun Size.area(): Long = width.toLong() * height.toLong()

    private fun matchesAspect(size: Size, target: AspectRatioOption): Boolean =
        abs(size.aspect() - target.ratio) < ASPECT_TOLERANCE

    /** Largest JPEG/capture size that matches the requested aspect ratio. */
    fun chooseCaptureSize(sizes: List<Size>, aspect: AspectRatioOption): Size? {
        if (sizes.isEmpty()) return null
        return sizes.filter { matchesAspect(it, aspect) }.maxByOrNull { it.area() }
            ?: sizes.maxByOrNull { it.area() }
    }

    /**
     * Preview size matching the aspect ratio, capped so the preview buffer
     * stays reasonable. Falls back to the closest-aspect size available.
     */
    fun choosePreviewSize(sizes: List<Size>, aspect: AspectRatioOption): Size? {
        if (sizes.isEmpty()) return null
        val capped = sizes.filter { it.longEdge() <= MAX_PREVIEW_LONG_EDGE }
            .ifEmpty { sizes }
        return capped.filter { matchesAspect(it, aspect) }.maxByOrNull { it.area() }
            ?: capped.minByOrNull { abs(it.aspect() - aspect.ratio) }
    }
}
