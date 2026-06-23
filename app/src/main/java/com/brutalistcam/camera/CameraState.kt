package com.brutalistcam.camera

import com.brutalistcam.data.AccentColor
import com.brutalistcam.data.AspectRatioOption

/**
 * Logical lenses exposed in the UI. [focalLabel] is the 35mm-equivalent label
 * shown in the "LENS" readout (e.g. "24MM"); it is refined at runtime from the
 * physical camera's reported focal length where available.
 */
enum class CameraLens(val focalLabel: String) {
    ULTRA_WIDE("13MM"),
    MAIN("24MM"),
    MACRO("MACRO"),
}

/** Metering mode shown in the "MODE" readout. */
enum class CaptureMode { AUTO, MANUAL }

/**
 * Single source of truth for everything the camera UI renders. Produced by
 * [CameraViewModel] as a [kotlinx.coroutines.flow.StateFlow].
 */
data class CameraUiState(
    val initializing: Boolean = true,
    val cameraOpen: Boolean = false,
    val permissionGranted: Boolean = false,

    // Hardware capability flags (Phase 1 discovery).
    val hasManualSensor: Boolean = false,
    val availableLenses: List<CameraLens> = listOf(CameraLens.MAIN),

    // Active selections.
    val selectedLens: CameraLens = CameraLens.MAIN,
    val lensLabel: String = "24MM",
    val aspect: AspectRatioOption = AspectRatioOption.THREE_TWO,
    val mode: CaptureMode = CaptureMode.AUTO,

    // ISO.
    val iso: Int = 100,
    val isoSteps: List<Int> = emptyList(),

    // Shutter / exposure time (nanoseconds).
    val shutterNanos: Long = 1_000_000_000L / 60,
    val shutterSteps: List<Long> = emptyList(),

    // Exposure compensation (step expressed as the device's rational, e.g. 1/3 EV).
    val evIndex: Int = 0,
    val evMin: Int = 0,
    val evMax: Int = 0,
    val evStepNum: Int = 1,
    val evStepDen: Int = 3,

    // Manual focus (diopters); afEnabled == true means autofocus.
    val afEnabled: Boolean = true,
    val focusDiopters: Float = 0f,
    val minFocusDiopters: Float = 0f,

    // Active stream geometry, surfaced so the preview can size itself without
    // stretching the sensor output.
    val previewWidth: Int = 0,
    val previewHeight: Int = 0,
    val sensorOrientation: Int = 90,

    // Presentation.
    val accent: AccentColor = AccentColor.LIME,
    val ownerName: String = "EREN DOĞU",
    val deviceModel: String = "A55",

    // Transient capture / error feedback.
    val isCapturing: Boolean = false,
    val lastSavedUri: String? = null,
    val errorMessage: String? = null,
) {
    val isManual: Boolean get() = mode == CaptureMode.MANUAL

    /** Human label for the current exposure compensation, e.g. "+2" or "-1 2/5". */
    val evLabel: String get() = Exposure.evLabel(evIndex, evStepNum, evStepDen)

    /** Focus-mode readout value. */
    val focusLabel: String get() = if (afEnabled) "AUTO" else "MF"

    /** Compact shutter label for the dial, e.g. "60" for 1/60s. */
    val shutterLabel: String get() = Exposure.shutterDialLabel(shutterNanos)
}
