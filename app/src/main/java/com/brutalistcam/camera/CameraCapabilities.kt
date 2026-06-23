package com.brutalistcam.camera

import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.util.Log
import android.util.Range
import android.util.Rational
import android.util.Size
import kotlin.math.sqrt

private const val TAG = "CameraCaps"

/** Full-frame (36x24) diagonal in mm, used for 35mm-equivalent focal length. */
private const val FULL_FRAME_DIAGONAL_MM = 43.266f

/**
 * Everything we need to know about one physical/logical camera to drive
 * manual capture and preview sizing.
 */
data class LensInfo(
    val lens: CameraLens,
    val cameraId: String,
    val supportsManual: Boolean,
    val hasOis: Boolean,
    val sensitivityRange: Range<Int>?,
    val exposureRange: Range<Long>?,
    val aeCompRange: Range<Int>,
    val aeCompStep: Rational,
    val minFocusDiopters: Float,
    val focalLengthMm: Float,
    val aperture: Float,
    val equivFocalLabel: String,
    val sensorOrientation: Int,
    val activeArray: Rect?,
    val previewSizes: List<Size>,
    val jpegSizes: List<Size>,
)

/** Result of Phase 1 discovery across the device's back cameras. */
class CameraInventory(val lenses: Map<CameraLens, LensInfo>) {
    val availableLenses: List<CameraLens>
        get() = CameraLens.entries.filter { lenses.containsKey(it) }

    operator fun get(lens: CameraLens): LensInfo? = lenses[lens]

    val anyManualSensor: Boolean get() = lenses.values.any { it.supportsManual }
}

/**
 * PHASE 1 — Hardware Capability Discovery.
 *
 * Queries [CameraManager]/[CameraCharacteristics] to map the device's back
 * camera IDs, detect MANUAL_SENSOR support, read the manual-control ranges
 * and the available stream sizes, then classifies the lenses into
 * ultra-wide / main / macro by 35mm-equivalent focal length and resolution.
 */
object CameraCapabilities {

    fun discover(cameraManager: CameraManager): CameraInventory {
        val candidates = mutableListOf<RawCamera>()

        for (id in cameraManager.cameraIdList) {
            val chars = runCatching { cameraManager.getCameraCharacteristics(id) }.getOrNull()
                ?: continue
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            if (facing != CameraMetadata.LENS_FACING_BACK) continue
            candidates += readRawCamera(id, chars)
        }

        if (candidates.isEmpty()) {
            Log.w(TAG, "No back-facing cameras reported by Camera2.")
            return CameraInventory(emptyMap())
        }

        val classified = classify(candidates)
        classified.forEach { (lens, info) ->
            Log.i(
                TAG,
                "Mapped $lens -> id=${info.cameraId} equiv=${info.equivFocalLabel} " +
                    "manual=${info.supportsManual} ois=${info.hasOis} " +
                    "iso=${info.sensitivityRange} exp=${info.exposureRange}",
            )
        }
        return CameraInventory(classified)
    }

    private data class RawCamera(
        val id: String,
        val supportsManual: Boolean,
        val hasOis: Boolean,
        val sensitivityRange: Range<Int>?,
        val exposureRange: Range<Long>?,
        val aeCompRange: Range<Int>,
        val aeCompStep: Rational,
        val minFocusDiopters: Float,
        val focalLengthMm: Float,
        val aperture: Float,
        val equivFocal: Float,
        val pixelArea: Long,
        val sensorOrientation: Int,
        val activeArray: Rect?,
        val previewSizes: List<Size>,
        val jpegSizes: List<Size>,
    )

    private fun readRawCamera(id: String, chars: CameraCharacteristics): RawCamera {
        val capabilities = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            ?: IntArray(0)
        val supportsManual = capabilities.contains(
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR,
        )

        val ois = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
            ?: IntArray(0)
        val hasOis = ois.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)

        val focal = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            ?.firstOrNull() ?: 0f
        val aperture = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
            ?.firstOrNull() ?: 0f
        val physical = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val diagonal = physical?.let { sqrt(it.width * it.width + it.height * it.height) } ?: 0f
        val equiv = if (diagonal > 0f && focal > 0f) {
            focal * (FULL_FRAME_DIAGONAL_MM / diagonal)
        } else {
            0f
        }

        val pixel = chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val pixelArea = pixel?.let { it.width.toLong() * it.height.toLong() } ?: 0L

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val previewSizes = map?.getOutputSizes(android.graphics.SurfaceTexture::class.java)
            ?.toList().orEmpty()
        val jpegSizes = map?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()

        return RawCamera(
            id = id,
            supportsManual = supportsManual,
            hasOis = hasOis,
            sensitivityRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE),
            exposureRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE),
            aeCompRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
                ?: Range(0, 0),
            aeCompStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)
                ?: Rational(1, 3),
            minFocusDiopters = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)
                ?: 0f,
            focalLengthMm = focal,
            aperture = aperture,
            equivFocal = equiv,
            pixelArea = pixelArea,
            sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90,
            activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE),
            previewSizes = previewSizes,
            jpegSizes = jpegSizes,
        )
    }

    /**
     * Classify back cameras: widest field of view -> ULTRA_WIDE, highest
     * resolution "normal" lens -> MAIN, a remaining low-res lens -> MACRO.
     */
    private fun classify(cameras: List<RawCamera>): Map<CameraLens, LensInfo> {
        val byFov = cameras.sortedBy { it.equivFocal }
        val result = linkedMapOf<CameraLens, RawCamera>()

        // Ultra-wide = shortest 35mm-equivalent focal length (when distinct).
        val ultraWide = byFov.firstOrNull()
        // Main = highest resolution sensor that is not the ultra-wide.
        val main = cameras
            .filter { it.id != ultraWide?.id }
            .maxByOrNull { it.pixelArea }
            ?: cameras.maxByOrNull { it.pixelArea }

        if (main != null) result[CameraLens.MAIN] = main
        if (ultraWide != null && ultraWide.id != main?.id) {
            result[CameraLens.ULTRA_WIDE] = ultraWide
        }
        // Macro = any remaining back camera (typically the low-res 5MP sensor).
        cameras.firstOrNull { raw -> result.values.none { it.id == raw.id } }
            ?.let { result[CameraLens.MACRO] = it }

        return result.mapValues { (lens, raw) -> raw.toLensInfo(lens) }
    }

    private fun RawCamera.toLensInfo(lens: CameraLens): LensInfo {
        val label = if (equivFocal > 0f) "${equivFocal.toInt()}MM" else lens.focalLabel
        return LensInfo(
            lens = lens,
            cameraId = id,
            supportsManual = supportsManual,
            hasOis = hasOis,
            sensitivityRange = sensitivityRange,
            exposureRange = exposureRange,
            aeCompRange = aeCompRange,
            aeCompStep = aeCompStep,
            minFocusDiopters = minFocusDiopters,
            focalLengthMm = focalLengthMm,
            aperture = aperture,
            equivFocalLabel = label,
            sensorOrientation = sensorOrientation,
            activeArray = activeArray,
            previewSizes = previewSizes,
            jpegSizes = jpegSizes,
        )
    }
}
