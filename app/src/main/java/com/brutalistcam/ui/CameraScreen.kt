package com.brutalistcam.ui

import android.content.res.Configuration
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.brutalistcam.R
import com.brutalistcam.camera.CameraPreview
import com.brutalistcam.camera.CameraUiState
import com.brutalistcam.camera.CameraViewModel
import com.brutalistcam.camera.Exposure
import com.brutalistcam.data.AspectRatioOption
import com.brutalistcam.ui.theme.BrutalDim
import com.brutalistcam.ui.theme.BrutalWhite
import com.brutalistcam.ui.theme.LocalAccent
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Overlay { NONE, ASPECT, SETTINGS, GALLERY }

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun CameraScreen(viewModel: CameraViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val portrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
    var overlay by remember { mutableStateOf(Overlay.NONE) }

    val cameraPermission = rememberPermissionState(android.Manifest.permission.CAMERA)
    LaunchedEffect(cameraPermission.status.isGranted) {
        viewModel.onPermissionResult(cameraPermission.status.isGranted)
    }

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        if (!cameraPermission.status.isGranted) {
            PermissionGate(onGrant = { cameraPermission.launchPermissionRequest() })
        } else if (portrait) {
            PortraitCamera(
                state = state,
                viewModel = viewModel,
                onOpenSettings = { overlay = Overlay.SETTINGS },
                onOpenAspect = { overlay = Overlay.ASPECT },
                onOpenGallery = { overlay = Overlay.GALLERY },
            )
        } else {
            LandscapeCamera(
                state = state,
                viewModel = viewModel,
                onOpenSettings = { overlay = Overlay.SETTINGS },
                onOpenAspect = { overlay = Overlay.ASPECT },
                onOpenGallery = { overlay = Overlay.GALLERY },
            )
        }

        when (overlay) {
            Overlay.ASPECT -> AspectOverlay(
                labels = AspectRatioOption.entries.map { it.label(portrait) },
                selectedIndex = AspectRatioOption.entries.indexOf(state.aspect),
                onSelect = {
                    viewModel.setAspect(AspectRatioOption.entries[it]); overlay = Overlay.NONE
                },
                onDismiss = { overlay = Overlay.NONE },
                modifier = Modifier.fillMaxSize(),
            )
            Overlay.SETTINGS -> SettingsOverlay(
                state = state,
                viewModel = viewModel,
                onClose = { overlay = Overlay.NONE },
            )
            Overlay.GALLERY -> GalleryScreen(
                locationLabel = stringResource(R.string.gallery_default_location),
                todayLabel = stringResource(R.string.gallery_today),
                emptyLabel = stringResource(R.string.gallery_empty),
                destroyConfirmText = stringResource(R.string.gallery_destroy_confirm),
                destroyYes = stringResource(R.string.gallery_destroy_yes),
                destroyNo = stringResource(R.string.gallery_destroy_no),
                onBack = { overlay = Overlay.NONE },
            )
            Overlay.NONE -> Unit
        }
    }
}

/* ------------------------------------------------------------------ */
/* Portrait layout                                                    */
/* ------------------------------------------------------------------ */

@Composable
private fun PortraitCamera(
    state: CameraUiState,
    viewModel: CameraViewModel,
    onOpenSettings: () -> Unit,
    onOpenAspect: () -> Unit,
    onOpenGallery: () -> Unit,
) {
    var panelExpanded by remember { mutableStateOf(false) }
    var dragAcc by remember { mutableFloatStateOf(0f) }

    Column(Modifier.fillMaxSize()) {
        PreviewArea(
            state = state,
            viewModel = viewModel,
            portrait = true,
            onAspectClick = onOpenAspect,
            onOpenGallery = onOpenGallery,
            modifier = Modifier.fillMaxWidth().weight(if (panelExpanded) 1f else 2.2f),
        )

        // Swipe handle: up = expand / open settings, down = collapse.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .pointerInput(panelExpanded) {
                    detectVerticalDragGestures(
                        onDragEnd = { dragAcc = 0f },
                    ) { _, dy ->
                        dragAcc += dy
                        if (dragAcc < -60f) {
                            if (!panelExpanded) panelExpanded = true else onOpenSettings()
                            dragAcc = 0f
                        } else if (dragAcc > 60f) {
                            if (panelExpanded) panelExpanded = false
                            dragAcc = 0f
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            GrabHandle(modifier = Modifier.clickable { panelExpanded = !panelExpanded })
        }

        if (panelExpanded) {
            ControlPanel(
                state = state,
                viewModel = viewModel,
                modifier = Modifier.fillMaxWidth().weight(1.5f),
            )
        } else {
            RatioStrip(
                labels = AspectRatioOption.entries.map { it.label(true) },
                selectedIndex = AspectRatioOption.entries.indexOf(state.aspect),
                onSelect = { viewModel.setAspect(AspectRatioOption.entries[it]) },
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, bottom = 16.dp),
            )
        }
    }
}

/* ------------------------------------------------------------------ */
/* Landscape layout                                                   */
/* ------------------------------------------------------------------ */

@Composable
private fun LandscapeCamera(
    state: CameraUiState,
    viewModel: CameraViewModel,
    onOpenSettings: () -> Unit,
    onOpenAspect: () -> Unit,
    onOpenGallery: () -> Unit,
) {
    Row(Modifier.fillMaxSize()) {
        PreviewArea(
            state = state,
            viewModel = viewModel,
            portrait = false,
            onAspectClick = onOpenAspect,
            onOpenGallery = onOpenGallery,
            modifier = Modifier.weight(1.35f).fillMaxHeight(),
        )
        Box(Modifier.weight(1f).fillMaxHeight()) {
            ControlPanel(
                state = state,
                viewModel = viewModel,
                modifier = Modifier.fillMaxSize().padding(vertical = 6.dp),
            )
            GrabHandle(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 4.dp)
                    .clickable(onClick = onOpenSettings),
            )
        }
    }
}

/* ------------------------------------------------------------------ */
/* Preview + tap-to-focus + thumbnail + pill                          */
/* ------------------------------------------------------------------ */

@Composable
private fun PreviewArea(
    state: CameraUiState,
    viewModel: CameraViewModel,
    portrait: Boolean,
    onAspectClick: () -> Unit,
    onOpenGallery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var focusVisible by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val reticleHalfPx = with(density) { 36.dp.toPx() }

    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            focusVisible = true
            delay(900)
            focusVisible = false
        }
    }

    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val ratio = state.aspect.ratio
        val targetWh = if (portrait) 1f / ratio else ratio
        val availW = maxWidth.value
        val availH = maxHeight.value
        val (boxW, boxH) = if (availW / availH > targetWh) {
            (availH * targetWh) to availH
        } else {
            availW to (availW / targetWh)
        }

        Box(
            modifier = Modifier
                .size(width = boxW.dp, height = boxH.dp)
                .background(Color(0xFF050505))
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        focusPoint = offset
                        viewModel.focusAt(offset.x / size.width, offset.y / size.height)
                    }
                },
        ) {
            CameraPreview(
                previewWidth = state.previewWidth,
                previewHeight = state.previewHeight,
                portrait = portrait,
                onSurfaceAvailable = viewModel::onSurfaceAvailable,
                onSurfaceDestroyed = viewModel::onSurfaceDestroyed,
                onDisplayRotation = viewModel::onDisplayRotationChanged,
                modifier = Modifier.fillMaxSize(),
            )
            focusPoint?.let { point ->
                FocusReticle(
                    visible = focusVisible,
                    modifier = Modifier.offset {
                        IntOffset(
                            (point.x - reticleHalfPx).roundToInt(),
                            (point.y - reticleHalfPx).roundToInt(),
                        )
                    },
                )
            }
        }

        // Last-shot thumbnail opens the stamped gallery.
        state.lastSavedUri?.let { uri ->
            AsyncImage(
                model = uri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .size(48.dp)
                    .border(1.dp, BrutalWhite)
                    .clickable(onClick = onOpenGallery),
            )
        }

        AspectPill(
            label = state.aspect.label(portrait),
            onClick = onAspectClick,
            modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
        )
    }
}

/* ------------------------------------------------------------------ */
/* Control panel: 3 blocks (status / exposure / dials)               */
/* ------------------------------------------------------------------ */

@Composable
private fun ControlPanel(
    state: CameraUiState,
    viewModel: CameraViewModel,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        StatusBlock(state, viewModel, Modifier.weight(1f).fillMaxHeight())
        ExposureBlock(state, viewModel, Modifier.weight(1.3f).fillMaxHeight())
        DialsBlock(state, viewModel, Modifier.weight(1.5f).fillMaxHeight())
    }
}

@Composable
private fun StatusBlock(state: CameraUiState, viewModel: CameraViewModel, modifier: Modifier) {
    val accent = LocalAccent.current
    Column(modifier = modifier, verticalArrangement = Arrangement.SpaceEvenly) {
        StatusReadout(
            label = stringResource(R.string.rail_preset_label),
            value = stringResource(R.string.rail_preset_value),
            valueColor = BrutalDim,
        )
        StatusReadout(
            label = stringResource(R.string.rail_lens_label),
            value = state.lensLabel,
            onClick = viewModel::cycleLens,
        )
        StatusReadout(
            label = stringResource(R.string.rail_mode_label),
            value = if (state.isManual) stringResource(R.string.mode_manual) else stringResource(R.string.mode_auto),
            valueColor = if (state.isManual) accent else BrutalWhite,
            onClick = viewModel::toggleMode,
        )
        StatusReadout(
            label = stringResource(R.string.rail_focus_label),
            value = state.focusLabel,
            valueColor = if (!state.afEnabled) accent else BrutalWhite,
            onClick = viewModel::toggleAutoFocus,
        )
    }
}

@Composable
private fun ExposureBlock(state: CameraUiState, viewModel: CameraViewModel, modifier: Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly,
    ) {
        EvControl(
            label = stringResource(R.string.rail_ev_label),
            evLabel = state.evLabel,
            onNudge = viewModel::nudgeEv,
        )
        ShutterButton(
            onCapture = viewModel::capture,
            enabled = !state.isCapturing && state.cameraOpen,
        )
    }
}

@Composable
private fun DialsBlock(state: CameraUiState, viewModel: CameraViewModel, modifier: Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly) {
        if (state.shutterSteps.isNotEmpty()) {
            VerticalValueDial(
                label = stringResource(R.string.rail_speed_label),
                values = state.shutterSteps.map { Exposure.shutterDialLabel(it) },
                selectedIndex = nearestIndex(state.shutterSteps, state.shutterNanos),
                active = state.isManual,
                onIndexChange = { viewModel.setShutter(state.shutterSteps[it]) },
                modifier = Modifier.weight(1f),
            )
        }
        if (state.isoSteps.isNotEmpty()) {
            VerticalValueDial(
                label = stringResource(R.string.rail_iso_label),
                values = state.isoSteps.map { it.toString() },
                selectedIndex = nearestIndexInt(state.isoSteps, state.iso),
                active = state.isManual,
                onIndexChange = { viewModel.setIso(state.isoSteps[it]) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/* ------------------------------------------------------------------ */
/* Settings overlay (vertical list + hold-to-destroy)                 */
/* ------------------------------------------------------------------ */

@Composable
private fun SettingsOverlay(
    state: CameraUiState,
    viewModel: CameraViewModel,
    onClose: () -> Unit,
) {
    val accent = LocalAccent.current
    var destroyArmed by remember { mutableStateOf(false) }
    var destroyedCount by remember { mutableStateOf<Int?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(horizontalAlignment = Alignment.Start) {
                GrabHandle(modifier = Modifier.clickable(onClick = onClose))
                Text(
                    text = stringResource(R.string.keep_shooting),
                    color = BrutalWhite,
                    fontSize = 11.sp,
                    letterSpacing = 2.sp,
                    modifier = Modifier.padding(top = 6.dp).clickable(onClick = onClose),
                )
            }
            Text(text = "SETTINGS", color = BrutalDim, fontSize = 11.sp, letterSpacing = 2.sp)
        }

        SettingRow(label = stringResource(R.string.settings_copyright_label)) {
            Text(
                text = stringResource(
                    R.string.settings_ownership_format,
                    state.ownerName,
                    state.deviceModel,
                ),
                color = BrutalWhite,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 26.sp,
            )
        }
        HDivider()
        SettingRow(label = stringResource(R.string.settings_format_label)) {
            Text(
                text = stringResource(R.string.settings_format_value),
                color = accent,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        HDivider()
        SettingRow(
            label = stringResource(R.string.settings_gallery_label),
            onClick = { destroyArmed = true; destroyedCount = null },
        ) {
            Text(
                text = stringResource(R.string.settings_gallery_value),
                color = Color(0xFFFF2D16),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            if (destroyArmed) {
                BlinkingText("HOLD THE SHUTTER 3S TO CONFIRM")
            }
            destroyedCount?.let {
                Text(text = "DESTROYED $it", color = BrutalDim, fontSize = 12.sp, letterSpacing = 2.sp)
            }
        }
        HDivider()
        SettingRow(label = stringResource(R.string.settings_volume_up_label)) {
            Text(
                text = stringResource(R.string.settings_volume_up_value),
                color = accent,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        HDivider()
        SettingRow(label = stringResource(R.string.settings_ui_colour_label)) {
            AccentSwatchRow(selected = state.accent, onSelect = viewModel::setAccent)
        }

        // Shutter at the bottom: shows X + hold-to-confirm only when armed.
        if (destroyArmed) {
            Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                ShutterButton(
                    onCapture = {},
                    holdToConfirm = true,
                    onHoldComplete = {
                        viewModel.destroyAllPhotos { destroyedCount = it }
                        destroyArmed = false
                    },
                )
            }
        }
    }
}

@Composable
private fun BlinkingText(text: String) {
    val transition = rememberInfiniteTransition(label = "blink")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.15f,
        animationSpec = infiniteRepeatable(tween(500), RepeatMode.Reverse),
        label = "blinkAlpha",
    )
    Text(
        text = text,
        color = Color(0xFFFF2D16),
        fontSize = 12.sp,
        letterSpacing = 1.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 8.dp).alpha(alpha),
    )
}

/* ------------------------------------------------------------------ */
/* Permission gate                                                    */
/* ------------------------------------------------------------------ */

@Composable
private fun PermissionGate(onGrant: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(R.string.permission_rationale),
                color = BrutalWhite,
                fontSize = 16.sp,
                letterSpacing = 2.sp,
            )
            Box(
                modifier = Modifier
                    .padding(top = 20.dp)
                    .border(1.dp, BrutalWhite, RoundedCornerShape(4.dp))
                    .clickable(onClick = onGrant)
                    .padding(horizontal = 24.dp, vertical = 10.dp),
            ) {
                Text(
                    text = stringResource(R.string.permission_grant),
                    color = BrutalWhite,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                )
            }
        }
    }
}

private fun nearestIndex(steps: List<Long>, value: Long): Int {
    val exact = steps.indexOf(value)
    if (exact >= 0) return exact
    var best = 0
    var bestDelta = Long.MAX_VALUE
    steps.forEachIndexed { i, s ->
        val d = abs(s - value)
        if (d < bestDelta) { bestDelta = d; best = i }
    }
    return best
}

private fun nearestIndexInt(steps: List<Int>, value: Int): Int {
    val exact = steps.indexOf(value)
    if (exact >= 0) return exact
    var best = 0
    var bestDelta = Int.MAX_VALUE
    steps.forEachIndexed { i, s ->
        val d = abs(s - value)
        if (d < bestDelta) { bestDelta = d; best = i }
    }
    return best
}
