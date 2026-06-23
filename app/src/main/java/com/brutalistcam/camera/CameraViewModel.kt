package com.brutalistcam.camera

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.brutalistcam.data.AccentColor
import com.brutalistcam.data.AspectRatioOption
import com.brutalistcam.data.CaptureMetadata
import com.brutalistcam.data.PhotoStore
import com.brutalistcam.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.Executor
import kotlin.math.abs

private const val TAG = "CameraViewModel"

/**
 * Owns the Camera2 device/session lifecycle and the unified manual-control
 * state pipeline. UI dial changes flow into [CaptureRequest.Builder] parameters
 * (SENSOR_SENSITIVITY, SENSOR_EXPOSURE_TIME, CONTROL_AE_EXPOSURE_COMPENSATION,
 * LENS_FOCUS_DISTANCE) and the resulting state is exposed as [uiState].
 */
class CameraViewModel(app: Application) : AndroidViewModel(app) {

    private val appContext: Context = app.applicationContext
    private val cameraManager = appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val settingsRepo = SettingsRepository(appContext)
    private val photoStore = PhotoStore(appContext)

    private val _uiState = MutableStateFlow(CameraUiState(deviceModel = shortModel()))
    val uiState = _uiState.asStateFlow()

    private var inventory: CameraInventory? = null

    private val cameraThread = HandlerThread("Camera2Thread").apply { start() }
    private val cameraHandler = Handler(cameraThread.looper)
    private val cameraExecutor = Executor { cameraHandler.post(it) }

    private var cameraDevice: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var previewSurface: Surface? = null
    private var surfaceTexture: SurfaceTexture? = null
    private var previewBuilder: CaptureRequest.Builder? = null

    private var previewSize: Size? = null
    private var captureSize: Size? = null
    private var displayRotation: Int = Surface.ROTATION_0

    init {
        observeSettings()
        discover()
    }

    // ---------------------------------------------------------------------
    // Phase 1: capability discovery + initial state seeding
    // ---------------------------------------------------------------------

    private fun discover() = viewModelScope.launch(Dispatchers.Default) {
        val inv = CameraCapabilities.discover(cameraManager)
        inventory = inv
        val lenses = inv.availableLenses.ifEmpty { listOf(CameraLens.MAIN) }
        val lens = if (CameraLens.MAIN in lenses) CameraLens.MAIN else lenses.first()
        _uiState.update { state -> state.applyLens(lens, inv).copy(
            initializing = false,
            cameraOpen = false,
            hasManualSensor = inv.anyManualSensor,
            availableLenses = lenses,
        ) }
        maybeOpenCamera()
    }

    private fun observeSettings() = viewModelScope.launch {
        // Seed persisted aspect ratio once, then keep accent/owner live.
        val initial = settingsRepo.settings.first()
        _uiState.update {
            it.copy(accent = initial.accent, ownerName = initial.ownerName, aspect = initial.aspect)
        }
        settingsRepo.settings.collect { s ->
            _uiState.update { it.copy(accent = s.accent, ownerName = s.ownerName) }
        }
    }

    /** Recompute the manual-control ranges for [lens] and clamp current values. */
    private fun CameraUiState.applyLens(lens: CameraLens, inv: CameraInventory?): CameraUiState {
        val info = inv?.get(lens)
        val isoSteps = info?.sensitivityRange
            ?.let { Exposure.isoStepsWithin(it.lower, it.upper) }
            ?: Exposure.isoStepsWithin(50, 3200)
        val shutterSteps = info?.exposureRange
            ?.let { Exposure.shutterStepsWithin(it.lower, it.upper) }
            ?: Exposure.shutterStepsWithin(1_000_000_000L / 8000, 1_000_000_000L)
        val seedIso = if (iso in isoSteps) iso else Exposure.nearestIso(100, isoSteps)
        val defaultShutter = 1_000_000_000L / 60
        val seedShutter = if (shutterNanos in shutterSteps) shutterNanos
        else Exposure.nearest(defaultShutter, shutterSteps)
        return copy(
            selectedLens = lens,
            lensLabel = info?.equivFocalLabel ?: lens.focalLabel,
            isoSteps = isoSteps,
            iso = seedIso,
            shutterSteps = shutterSteps,
            shutterNanos = seedShutter,
            evMin = info?.aeCompRange?.lower ?: 0,
            evMax = info?.aeCompRange?.upper ?: 0,
            evStepNum = info?.aeCompStep?.numerator ?: 1,
            evStepDen = info?.aeCompStep?.denominator?.takeIf { it != 0 } ?: 3,
            evIndex = evIndex.coerceIn(
                info?.aeCompRange?.lower ?: 0,
                info?.aeCompRange?.upper ?: 0,
            ),
            minFocusDiopters = info?.minFocusDiopters ?: 0f,
            sensorOrientation = info?.sensorOrientation ?: 90,
        )
    }

    // ---------------------------------------------------------------------
    // Surface + permission handshake
    // ---------------------------------------------------------------------

    fun onPermissionResult(granted: Boolean) {
        _uiState.update { it.copy(permissionGranted = granted) }
        if (granted) maybeOpenCamera()
    }

    fun onSurfaceAvailable(texture: SurfaceTexture, displayRotation: Int) {
        this.surfaceTexture = texture
        this.displayRotation = displayRotation
        maybeOpenCamera()
    }

    fun onDisplayRotationChanged(rotation: Int) {
        displayRotation = rotation
    }

    fun onSurfaceDestroyed() {
        surfaceTexture = null
        cameraHandler.post { closeCamera() }
    }

    private fun maybeOpenCamera() {
        val state = _uiState.value
        if (!state.permissionGranted || surfaceTexture == null || cameraDevice != null) return
        cameraHandler.post { openCamera() }
    }

    // ---------------------------------------------------------------------
    // Camera2 open / configure
    // ---------------------------------------------------------------------

    @SuppressLint("MissingPermission")
    private fun openCamera() {
        val lens = _uiState.value.selectedLens
        val info = inventory?.get(lens) ?: run {
            _uiState.update { it.copy(errorMessage = "NO CAMERA") }
            return
        }
        val texture = surfaceTexture ?: return
        val aspect = _uiState.value.aspect

        val preview = SizeUtils.choosePreviewSize(info.previewSizes, aspect) ?: run {
            _uiState.update { it.copy(errorMessage = "NO PREVIEW SIZE") }
            return
        }
        previewSize = preview
        captureSize = SizeUtils.chooseCaptureSize(info.jpegSizes, aspect) ?: preview

        _uiState.update {
            it.copy(previewWidth = preview.width, previewHeight = preview.height)
        }

        texture.setDefaultBufferSize(preview.width, preview.height)
        previewSurface = Surface(texture)

        imageReader?.close()
        imageReader = ImageReader.newInstance(
            captureSize!!.width,
            captureSize!!.height,
            ImageFormat.JPEG,
            2,
        ).apply {
            setOnImageAvailableListener({ onImageAvailable(it) }, cameraHandler)
        }

        runCatching {
            cameraManager.openCamera(info.cameraId, deviceCallback, cameraHandler)
        }.onFailure { e ->
            Log.e(TAG, "openCamera failed", e)
            _uiState.update { it.copy(errorMessage = "OPEN FAILED") }
        }
    }

    private val deviceCallback = object : CameraDevice.StateCallback() {
        override fun onOpened(device: CameraDevice) {
            cameraDevice = device
            createSession()
        }

        override fun onDisconnected(device: CameraDevice) {
            device.close()
            if (cameraDevice == device) cameraDevice = null
        }

        override fun onError(device: CameraDevice, error: Int) {
            Log.e(TAG, "CameraDevice error: $error")
            device.close()
            if (cameraDevice == device) cameraDevice = null
            _uiState.update { it.copy(errorMessage = "CAMERA ERROR $error") }
        }
    }

    private fun createSession() {
        val device = cameraDevice ?: return
        val preview = previewSurface ?: return
        val reader = imageReader ?: return

        previewBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(preview)
        }

        val outputs = listOf(OutputConfiguration(preview), OutputConfiguration(reader.surface))
        val config = SessionConfiguration(
            SessionConfiguration.SESSION_REGULAR,
            outputs,
            cameraExecutor,
            sessionCallback,
        )
        runCatching { device.createCaptureSession(config) }.onFailure { e ->
            Log.e(TAG, "createCaptureSession failed", e)
            _uiState.update { it.copy(errorMessage = "SESSION FAILED") }
        }
    }

    private val sessionCallback = object : CameraCaptureSession.StateCallback() {
        override fun onConfigured(configured: CameraCaptureSession) {
            session = configured
            _uiState.update { it.copy(cameraOpen = true, errorMessage = null) }
            applyAndRepeat()
        }

        override fun onConfigureFailed(configured: CameraCaptureSession) {
            Log.e(TAG, "Session configuration failed")
            _uiState.update { it.copy(errorMessage = "CONFIG FAILED") }
        }
    }

    // ---------------------------------------------------------------------
    // Phase 2: bind state -> CaptureRequest
    // ---------------------------------------------------------------------

    private fun applyExposure(builder: CaptureRequest.Builder) {
        val state = _uiState.value
        val manualSupported = inventory?.get(state.selectedLens)?.supportsManual == true
        if (state.isManual && manualSupported) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, state.iso)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, state.shutterNanos)
            builder.set(CaptureRequest.SENSOR_FRAME_DURATION, 0L)
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, state.evIndex)
        }
    }

    private fun applyFocus(builder: CaptureRequest.Builder) {
        val state = _uiState.value
        if (state.afEnabled) {
            builder.set(
                CaptureRequest.CONTROL_AF_MODE,
                CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
            )
        } else {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, state.focusDiopters)
        }
    }

    /** Rebuild the repeating preview request from the current state. */
    private fun applyAndRepeat() = cameraHandler.post {
        val s = session ?: return@post
        val builder = previewBuilder ?: return@post
        applyExposure(builder)
        applyFocus(builder)
        runCatching {
            s.setRepeatingRequest(builder.build(), previewCallback, cameraHandler)
        }.onFailure { Log.e(TAG, "setRepeatingRequest failed", it) }
    }

    /** In AUTO mode, reflect the AE-chosen ISO / shutter back into the readouts. */
    private val previewCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            s: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult,
        ) {
            if (_uiState.value.isManual) return
            val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: return
            val exp = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: return
            val current = _uiState.value
            if (current.iso != iso || abs(current.shutterNanos - exp) > exp / 20) {
                _uiState.update { it.copy(iso = iso, shutterNanos = exp) }
            }
        }
    }

    // ---------------------------------------------------------------------
    // Capture
    // ---------------------------------------------------------------------

    fun capture() = cameraHandler.post {
        val s = session ?: return@post
        val device = cameraDevice ?: return@post
        val reader = imageReader ?: return@post
        _uiState.update { it.copy(isCapturing = true) }

        val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
            addTarget(reader.surface)
            set(CaptureRequest.JPEG_QUALITY, 95.toByte())
            set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation())
        }
        applyExposure(builder)
        applyFocus(builder)
        runCatching { s.capture(builder.build(), null, cameraHandler) }
            .onFailure {
                Log.e(TAG, "capture failed", it)
                _uiState.update { st -> st.copy(isCapturing = false, errorMessage = "CAPTURE FAILED") }
            }
    }

    private fun onImageAvailable(reader: ImageReader) {
        val image = reader.acquireLatestImage() ?: return
        val bytes = try {
            val buffer = image.planes[0].buffer
            ByteArray(buffer.remaining()).also { buffer.get(it) }
        } finally {
            image.close()
        }

        val state = _uiState.value
        val info = inventory?.get(state.selectedLens)
        val portrait = displayRotation == Surface.ROTATION_0 || displayRotation == Surface.ROTATION_180
        val meta = CaptureMetadata(
            aspectLabel = state.aspect.label(portrait),
            focalLabel = state.lensLabel,
            iso = state.iso,
            shutterNanos = state.shutterNanos,
            fNumber = info?.aperture ?: 0f,
            focalLengthMm = info?.focalLengthMm ?: 0f,
            evLabel = state.evLabel,
        )
        viewModelScope.launch(Dispatchers.IO) {
            val uri = photoStore.saveJpeg(bytes, meta)
            _uiState.update { it.copy(isCapturing = false, lastSavedUri = uri?.toString()) }
        }
    }

    private fun jpegOrientation(): Int {
        val sensor = _uiState.value.sensorOrientation
        val deviceDegrees = when (displayRotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        // Back-facing camera: make the JPEG upright for the current device angle.
        return (sensor + deviceDegrees + 360) % 360
    }

    // ---------------------------------------------------------------------
    // Public control setters (UI -> state -> capture request)
    // ---------------------------------------------------------------------

    fun setLens(lens: CameraLens) {
        if (lens == _uiState.value.selectedLens) return
        if (lens !in _uiState.value.availableLenses) return
        _uiState.update { it.applyLens(lens, inventory) }
        restartCamera()
    }

    fun cycleLens() {
        val lenses = _uiState.value.availableLenses
        if (lenses.size < 2) return
        val idx = lenses.indexOf(_uiState.value.selectedLens)
        setLens(lenses[(idx + 1) % lenses.size])
    }

    fun setAspect(aspect: AspectRatioOption) {
        if (aspect == _uiState.value.aspect) return
        _uiState.update { it.copy(aspect = aspect) }
        viewModelScope.launch { settingsRepo.setAspect(aspect) }
        restartCamera()
    }

    fun toggleMode() {
        _uiState.update {
            it.copy(mode = if (it.isManual) CaptureMode.AUTO else CaptureMode.MANUAL)
        }
        applyAndRepeat()
    }

    fun setIso(iso: Int) {
        _uiState.update { it.copy(iso = iso, mode = CaptureMode.MANUAL) }
        applyAndRepeat()
    }

    fun setShutter(nanos: Long) {
        _uiState.update { it.copy(shutterNanos = nanos, mode = CaptureMode.MANUAL) }
        applyAndRepeat()
    }

    fun nudgeEv(delta: Int) {
        _uiState.update {
            it.copy(evIndex = (it.evIndex + delta).coerceIn(it.evMin, it.evMax))
        }
        applyAndRepeat()
    }

    fun toggleAutoFocus() {
        _uiState.update { it.copy(afEnabled = !it.afEnabled) }
        applyAndRepeat()
    }

    fun setFocusDiopters(value: Float) {
        _uiState.update {
            it.copy(afEnabled = false, focusDiopters = value.coerceIn(0f, it.minFocusDiopters))
        }
        applyAndRepeat()
    }

    /** Tap-to-focus. [nx],[ny] are normalised (0..1) over the preview. */
    fun focusAt(nx: Float, ny: Float) = cameraHandler.post {
        val s = session ?: return@post
        val builder = previewBuilder ?: return@post
        val array = inventory?.get(_uiState.value.selectedLens)?.activeArray ?: return@post

        val half = (minOf(array.width(), array.height()) * 0.075f).toInt().coerceAtLeast(50)
        val cx = (array.left + nx.coerceIn(0f, 1f) * array.width()).toInt()
        val cy = (array.top + ny.coerceIn(0f, 1f) * array.height()).toInt()
        val left = (cx - half).coerceIn(array.left, array.right - 1)
        val top = (cy - half).coerceIn(array.top, array.bottom - 1)
        val w = (2 * half).coerceAtMost(array.right - left)
        val h = (2 * half).coerceAtMost(array.bottom - top)
        val region = arrayOf(MeteringRectangle(left, top, w, h, MeteringRectangle.METERING_WEIGHT_MAX))

        builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
        builder.set(CaptureRequest.CONTROL_AF_REGIONS, region)
        if (!_uiState.value.isManual) builder.set(CaptureRequest.CONTROL_AE_REGIONS, region)
        builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
        runCatching { s.capture(builder.build(), null, cameraHandler) }
        builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE)
        runCatching { s.setRepeatingRequest(builder.build(), previewCallback, cameraHandler) }
        _uiState.update { it.copy(afEnabled = true) }
    }

    /** Permanently delete every BrutalistCam frame (the "DESTROY ALL PHOTOS" action). */
    fun destroyAllPhotos(onComplete: (Int) -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            val deleted = photoStore.destroyAll()
            onComplete(deleted)
        }
    }

    fun setAccent(accent: AccentColor) {
        viewModelScope.launch { settingsRepo.setAccent(accent) }
    }

    fun setOwnerName(name: String) {
        viewModelScope.launch { settingsRepo.setOwnerName(name) }
    }

    fun clearError() = _uiState.update { it.copy(errorMessage = null) }

    // ---------------------------------------------------------------------
    // Restart / teardown
    // ---------------------------------------------------------------------

    private fun restartCamera() = cameraHandler.post {
        closeCamera()
        openCamera()
    }

    private fun closeCamera() {
        runCatching { session?.close() }
        session = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
        previewSurface = null
        _uiState.update { it.copy(cameraOpen = false) }
    }

    override fun onCleared() {
        super.onCleared()
        cameraHandler.post {
            closeCamera()
            cameraThread.quitSafely()
        }
    }

    private fun shortModel(): String {
        val model = Build.MODEL ?: "A55"
        // Reduce "SM-A556B" / "Galaxy A55" style strings to a short marketing tag.
        val match = Regex("A\\d{2}").find(model)
        return match?.value ?: model.uppercase()
    }
}
