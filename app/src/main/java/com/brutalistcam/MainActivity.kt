package com.brutalistcam

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brutalistcam.camera.CameraViewModel
import com.brutalistcam.ui.CameraScreen
import com.brutalistcam.ui.theme.BrutalistCamTheme

class MainActivity : ComponentActivity() {

    private val viewModel: CameraViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            BrutalistCamTheme(accent = state.accent.swatch) {
                CameraScreen(viewModel)
            }
        }
    }

    /** "VOLUME UP: MODE" — the volume-up key toggles AUTO / MANUAL metering. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            viewModel.toggleMode()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
