package com.brutalistcam.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.brutalistcam.data.CapturedPhoto
import com.brutalistcam.data.PhotoStore
import com.brutalistcam.ui.theme.BrutalDim
import com.brutalistcam.ui.theme.BrutalWhite
import com.brutalistcam.ui.theme.LocalAccent
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Full-screen gallery. Each frame is shown with the timestamp/location header
 * and the technical stamp overlay (e.g. `4:3 | 24MM | ISO 50 | S 1/649 | EV 0`).
 */
@Composable
fun GalleryScreen(
    locationLabel: String,
    todayLabel: String,
    emptyLabel: String,
    destroyConfirmText: String,
    destroyYes: String,
    destroyNo: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val store = remember { PhotoStore(context) }
    val scope = rememberCoroutineScope()

    var photos by remember { mutableStateOf<List<CapturedPhoto>>(emptyList()) }
    var confirmDestroy by remember { mutableStateOf(false) }
    var reloadTick by remember { mutableStateOf(0) }

    LaunchedEffect(reloadTick) {
        photos = store.loadAll()
    }

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize()) {
            GalleryTopBar(
                onBack = onBack,
                onDestroyAll = { confirmDestroy = true },
                destroyEnabled = photos.isNotEmpty(),
            )

            if (photos.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(text = emptyLabel, color = BrutalDim, fontSize = 16.sp, letterSpacing = 2.sp)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(photos, key = { it.uri.toString() }) { photo ->
                        GalleryItem(photo = photo, locationLabel = locationLabel, todayLabel = todayLabel)
                    }
                }
            }
        }

        if (confirmDestroy) {
            DestroyConfirm(
                text = destroyConfirmText,
                yes = destroyYes,
                no = destroyNo,
                onConfirm = {
                    confirmDestroy = false
                    scope.launch {
                        store.destroyAll()
                        reloadTick++
                    }
                },
                onCancel = { confirmDestroy = false },
            )
        }
    }
}

@Composable
private fun GalleryTopBar(onBack: () -> Unit, onDestroyAll: () -> Unit, destroyEnabled: Boolean) {
    val accent = LocalAccent.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "← KEEP SHOOTING",
            color = BrutalWhite,
            fontSize = 13.sp,
            letterSpacing = 2.sp,
            modifier = Modifier.clickable(onClick = onBack),
        )
        Text(
            text = "DESTROY ALL PHOTOS",
            color = if (destroyEnabled) accent else BrutalDim,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp,
            modifier = Modifier.clickable(enabled = destroyEnabled, onClick = onDestroyAll),
        )
    }
}

@Composable
private fun GalleryItem(photo: CapturedPhoto, locationLabel: String, todayLabel: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(Color(0xFF0A0A0A)),
    ) {
        AsyncImage(
            model = photo.uri,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // Header: timestamp + location pointer.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopStart)
                .padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            StampText(formatHeader(photo.takenAtMillis, todayLabel))
            StampText(locationLabel)
        }
        // Footer: technical stamp.
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp),
        ) {
            StampText(photo.stamp.toString())
        }
    }
}

@Composable
private fun StampText(text: String) {
    Text(
        text = text,
        color = BrutalWhite,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        modifier = Modifier
            .background(Color(0x99000000))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun DestroyConfirm(
    text: String,
    yes: String,
    no: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xDD000000)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = text, color = BrutalWhite, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier.padding(top = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
            ) {
                Text(
                    text = no,
                    color = BrutalDim,
                    fontSize = 16.sp,
                    letterSpacing = 2.sp,
                    modifier = Modifier.clickable(onClick = onCancel),
                )
                Text(
                    text = yes,
                    color = Color(0xFFFF2D16),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                    modifier = Modifier.clickable(onClick = onConfirm),
                )
            }
        }
    }
}

private fun formatHeader(millis: Long, todayLabel: String): String {
    val dt = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    val now = ZonedDateTime.now()
    val time = String.format("%02d:%02d", dt.hour, dt.minute)
    return if (dt.toLocalDate() == now.toLocalDate()) {
        "$todayLabel $time"
    } else {
        String.format("%02d.%02d %s", dt.dayOfMonth, dt.monthValue, time)
    }
}
