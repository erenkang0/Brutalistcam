package com.brutalistcam.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brutalistcam.data.AccentColor
import com.brutalistcam.ui.theme.BrutalDim
import com.brutalistcam.ui.theme.BrutalDimmer
import com.brutalistcam.ui.theme.BrutalDivider
import com.brutalistcam.ui.theme.BrutalWhite
import com.brutalistcam.ui.theme.LocalAccent
import kotlinx.coroutines.withTimeoutOrNull

const val DESTROY_HOLD_MS = 3000

/* ------------------------------------------------------------------ */
/* Shutter                                                            */
/* ------------------------------------------------------------------ */

/**
 * Large solid accent-coloured circle. Shows a centred plus glyph normally; in
 * [holdToConfirm] mode it shows a cross and must be held [DESTROY_HOLD_MS] to
 * fire [onHoldComplete] (the "HOLD THE SHUTTER 3S TO CONFIRM" destroy action).
 */
@Composable
fun ShutterButton(
    onCapture: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 120.dp,
    holdToConfirm: Boolean = false,
    onHoldComplete: () -> Unit = {},
) {
    val accent = LocalAccent.current
    var pressed by remember { mutableStateOf(false) }
    val ringProgress by animateFloatAsState(
        targetValue = if (pressed && holdToConfirm) 1f else 0f,
        animationSpec = tween(durationMillis = if (pressed) DESTROY_HOLD_MS else 160),
        label = "shutterRing",
    )

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(accent)
            .alpha(if (enabled) 1f else 0.55f)
            .pointerInput(holdToConfirm, enabled) {
                detectTapGestures(
                    onPress = {
                        if (enabled && holdToConfirm) {
                            pressed = true
                            val released = withTimeoutOrNull(DESTROY_HOLD_MS.toLong()) {
                                tryAwaitRelease()
                            }
                            pressed = false
                            if (released == null) onHoldComplete()
                        } else {
                            tryAwaitRelease()
                        }
                    },
                    onTap = { if (enabled && !holdToConfirm) onCapture() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        if (holdToConfirm && ringProgress > 0f) {
            Canvas(modifier = Modifier.size(size * 0.92f)) {
                drawArc(
                    color = Color.Black,
                    startAngle = -90f,
                    sweepAngle = 360f * ringProgress,
                    useCenter = false,
                    style = Stroke(width = this.size.minDimension / 16f),
                )
            }
        }
        ShutterGlyph(isCross = holdToConfirm, dimension = size * 0.28f)
    }
}

@Composable
private fun ShutterGlyph(isCross: Boolean, dimension: Dp) {
    Canvas(modifier = Modifier.size(dimension)) {
        val stroke = size.minDimension / 9f
        if (isCross) {
            drawLine(Color.Black, Offset(0f, 0f), Offset(size.width, size.height), stroke, StrokeCap.Square)
            drawLine(Color.Black, Offset(size.width, 0f), Offset(0f, size.height), stroke, StrokeCap.Square)
        } else {
            val cx = size.width / 2f
            val cy = size.height / 2f
            drawLine(Color.Black, Offset(cx, 0f), Offset(cx, size.height), stroke, StrokeCap.Square)
            drawLine(Color.Black, Offset(0f, cy), Offset(size.width, cy), stroke, StrokeCap.Square)
        }
    }
}

/* ------------------------------------------------------------------ */
/* Status readouts (PRESET / LENS / MODE / FOCUS)                     */
/* ------------------------------------------------------------------ */

@Composable
fun StatusReadout(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = BrutalWhite,
    onClick: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(text = label, color = BrutalDim, fontSize = 10.sp, letterSpacing = 2.sp)
        Spacer(Modifier.height(2.dp))
        Text(text = value, color = valueColor, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

/* ------------------------------------------------------------------ */
/* Vertical value dial (ISO / SPEED)                                  */
/* ------------------------------------------------------------------ */

/** Vertical wheel selector: scrub vertically to change selection (up = next). */
@Composable
fun VerticalValueDial(
    label: String,
    values: List<String>,
    selectedIndex: Int,
    active: Boolean,
    onIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = LocalAccent.current
    var accumulated by remember { mutableFloatStateOf(0f) }
    val stepPx = 46f

    Column(
        modifier = modifier
            .fillMaxHeight()
            .pointerInput(values.size, selectedIndex) {
                detectVerticalDragGestures { _, dragAmount ->
                    accumulated += dragAmount
                    while (accumulated <= -stepPx) {
                        accumulated += stepPx
                        onIndexChange((selectedIndex + 1).coerceAtMost(values.lastIndex))
                    }
                    while (accumulated >= stepPx) {
                        accumulated -= stepPx
                        onIndexChange((selectedIndex - 1).coerceAtLeast(0))
                    }
                }
            }
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text = label, color = BrutalDim, fontSize = 10.sp, letterSpacing = 2.sp)
        Spacer(Modifier.height(8.dp))
        DialValue(values.getOrNull(selectedIndex - 1), BrutalDimmer, 18.sp)
        Spacer(Modifier.height(4.dp))
        DialValue(values.getOrNull(selectedIndex), if (active) accent else BrutalWhite, 28.sp, true)
        Spacer(Modifier.height(4.dp))
        DialValue(values.getOrNull(selectedIndex + 1), BrutalDimmer, 18.sp)
    }
}

@Composable
private fun DialValue(text: String?, color: Color, size: TextUnit, bold: Boolean = false) {
    Text(
        text = text ?: " ",
        color = color,
        fontSize = size,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    )
}

/* ------------------------------------------------------------------ */
/* EV control                                                         */
/* ------------------------------------------------------------------ */

/** Exposure-compensation ruler. Scrub horizontally to nudge by one step. */
@Composable
fun EvControl(
    label: String,
    evLabel: String,
    onNudge: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = LocalAccent.current
    var accumulated by remember { mutableFloatStateOf(0f) }
    val stepPx = 34f

    Column(
        modifier = modifier
            .pointerInput(Unit) {
                detectHorizontalDragGestures { _, dragAmount ->
                    accumulated += dragAmount
                    while (accumulated >= stepPx) { accumulated -= stepPx; onNudge(1) }
                    while (accumulated <= -stepPx) { accumulated += stepPx; onNudge(-1) }
                }
            }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = label, color = accent, fontSize = 10.sp, letterSpacing = 2.sp)
        Spacer(Modifier.height(4.dp))
        EvRuler()
        Spacer(Modifier.height(2.dp))
        Text(text = evLabel, color = BrutalWhite, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun EvRuler() {
    Canvas(modifier = Modifier.width(110.dp).height(14.dp)) {
        val ticks = 21
        val gap = size.width / (ticks - 1)
        for (i in 0 until ticks) {
            val x = i * gap
            val tall = i % 5 == 0
            drawLine(BrutalDim, Offset(x, if (tall) 0f else size.height * 0.35f), Offset(x, size.height), 2f)
        }
        drawLine(BrutalWhite, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), 4f)
    }
}

/* ------------------------------------------------------------------ */
/* Aspect ratio pill + overlay + ratio strip                          */
/* ------------------------------------------------------------------ */

@Composable
fun AspectPill(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color.Black)
            .border(1.dp, BrutalWhite, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text = label, color = BrutalWhite, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** Vertical aspect-ratio strip shown over the collapsed viewfinder. */
@Composable
fun RatioStrip(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = LocalAccent.current
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Text(
                text = label,
                color = if (selected) accent else BrutalDim,
                fontSize = if (selected) 18.sp else 14.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier
                    .clickable { onSelect(index) }
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
fun AspectOverlay(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = LocalAccent.current
    Box(
        modifier = modifier
            .background(Color(0xCC000000))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            labels.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .border(1.dp, if (selected) accent else BrutalDivider, RoundedCornerShape(4.dp))
                        .clickable { onSelect(index) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = label,
                        color = if (selected) accent else BrutalWhite,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/* Accent swatch row                                                  */
/* ------------------------------------------------------------------ */

@Composable
fun AccentSwatchRow(
    selected: AccentColor,
    onSelect: (AccentColor) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AccentColor.entries.forEach { accent ->
            val isSelected = accent == selected
            Box(
                modifier = Modifier
                    .size(if (isSelected) 30.dp else 18.dp)
                    .clip(CircleShape)
                    .background(accent.swatch)
                    .clickable { onSelect(accent) },
            )
        }
    }
}

/* ------------------------------------------------------------------ */
/* Grab handle / focus reticle / setting row                          */
/* ------------------------------------------------------------------ */

@Composable
fun GrabHandle(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .width(120.dp)
            .height(5.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(BrutalWhite),
    )
}

/** Tap-to-focus reticle (a white open square). Caller positions it. */
@Composable
fun FocusReticle(visible: Boolean, modifier: Modifier = Modifier) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(220), label = "focusAlpha")
    val scale by animateFloatAsState(if (visible) 1f else 1.5f, tween(220), label = "focusScale")
    Canvas(modifier = modifier.size(72.dp).alpha(alpha)) {
        val s = size.minDimension * scale
        val left = (size.width - s) / 2f
        val top = (size.height - s) / 2f
        drawRect(
            color = BrutalWhite,
            topLeft = Offset(left, top),
            size = androidx.compose.ui.geometry.Size(s, s),
            style = Stroke(width = 3f),
        )
    }
}

@Composable
fun SettingRow(
    label: String,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    value: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Text(text = label, color = BrutalDim, fontSize = 11.sp, letterSpacing = 2.sp)
        Spacer(Modifier.height(8.dp))
        value()
    }
}

@Composable
fun HDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(BrutalDivider))
}
