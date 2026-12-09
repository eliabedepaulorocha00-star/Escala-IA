package com.escalaia.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.escalaia.app.ui.AppRoot
import com.escalaia.app.ui.theme.EscalaTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.ui.collectAsStateWithLifecycle()

            val owner = LocalLifecycleOwner.current
            LaunchedEffect(owner) {
                owner.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.monitorLoop() }
            }
            // FPS cap da própria interface; é uma preferência, o sistema pode ignorar.
            val fps = state.effective.config.fpsCap
            LaunchedEffect(fps) {
                window.attributes = window.attributes.also { it.preferredRefreshRate = fps.toFloat() }
            }

            EscalaTheme(state.settings.themeMode, state.settings.dynamicColor) {
                AppRoot(viewModel, state)
            }
        }
    }
}
