package com.brutalistcam.camera

import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.max

/**
 * [TextureView] that measures itself to a fixed aspect ratio, fitting entirely
 * inside the parent (letterboxed) so the sensor stream is never stretched.
 */
class AutoFitTextureView(context: Context) : TextureView(context) {
    private var ratioWidth = 0
    private var ratioHeight = 0

    fun setAspectRatio(width: Int, height: Int) {
        if (width < 0 || height < 0) return
        if (ratioWidth == width && ratioHeight == height) return
        ratioWidth = width
        ratioHeight = height
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        if (ratioWidth == 0 || ratioHeight == 0) {
            setMeasuredDimension(width, height)
        } else if (width < height * ratioWidth / ratioHeight) {
            setMeasuredDimension(width, width * ratioHeight / ratioWidth)
        } else {
            setMeasuredDimension(height * ratioWidth / ratioHeight, height)
        }
    }
}

/**
 * Compose wrapper around [AutoFitTextureView]. Reports the [SurfaceTexture] and
 * current display rotation up to the [CameraViewModel] and applies an
 * orientation-correct transform so the back-camera stream stays upright in both
 * portrait and landscape.
 */
@Composable
fun CameraPreview(
    previewWidth: Int,
    previewHeight: Int,
    portrait: Boolean,
    onSurfaceAvailable: (SurfaceTexture, Int) -> Unit,
    onSurfaceDestroyed: () -> Unit,
    onDisplayRotation: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            AutoFitTextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) {
                        val rotation = display?.rotation ?: Surface.ROTATION_0
                        configureTransform(this@apply, width, height, previewWidth, previewHeight, rotation)
                        onSurfaceAvailable(s, rotation)
                    }

                    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {
                        val rotation = display?.rotation ?: Surface.ROTATION_0
                        configureTransform(this@apply, w, h, previewWidth, previewHeight, rotation)
                        onDisplayRotation(rotation)
                    }

                    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean {
                        onSurfaceDestroyed()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(s: SurfaceTexture) = Unit
                }
            }
        },
        update = { view ->
            if (previewWidth > 0 && previewHeight > 0) {
                // Sensor output is landscape; the view is portrait-shaped when the
                // device is portrait, so swap the ratio accordingly.
                if (portrait) view.setAspectRatio(previewHeight, previewWidth)
                else view.setAspectRatio(previewWidth, previewHeight)
                val rotation = view.display?.rotation ?: Surface.ROTATION_0
                configureTransform(view, view.width, view.height, previewWidth, previewHeight, rotation)
            }
        },
    )
}

/**
 * Canonical Camera2 preview transform. [previewWidth]/[previewHeight] are the
 * sensor stream size (landscape). Handles the two landscape rotations by
 * rotating + filling, and flips 180° on reverse-portrait.
 */
private fun configureTransform(
    view: TextureView,
    viewWidth: Int,
    viewHeight: Int,
    previewWidth: Int,
    previewHeight: Int,
    rotation: Int,
) {
    if (viewWidth == 0 || viewHeight == 0 || previewWidth == 0 || previewHeight == 0) return
    val matrix = Matrix()
    val viewRect = RectF(0f, 0f, viewWidth.toFloat(), viewHeight.toFloat())
    val bufferRect = RectF(0f, 0f, previewHeight.toFloat(), previewWidth.toFloat())
    val centerX = viewRect.centerX()
    val centerY = viewRect.centerY()

    if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) {
        bufferRect.offset(centerX - bufferRect.centerX(), centerY - bufferRect.centerY())
        matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL)
        val scale = max(
            viewHeight.toFloat() / previewHeight,
            viewWidth.toFloat() / previewWidth,
        )
        matrix.postScale(scale, scale, centerX, centerY)
        matrix.postRotate(90f * (rotation - 2), centerX, centerY)
    } else if (rotation == Surface.ROTATION_180) {
        matrix.postRotate(180f, centerX, centerY)
    }
    view.setTransform(matrix)
}
