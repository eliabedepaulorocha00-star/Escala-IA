package com.escalaia.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import com.escalaia.app.MainViewModel
import com.escalaia.app.R
import com.escalaia.app.UiState
import com.escalaia.app.ui.screens.DashboardScreen
import com.escalaia.app.ui.screens.ProfilesScreen
import com.escalaia.app.ui.screens.SettingsScreen
import com.escalaia.app.ui.screens.UpscalerScreen

private enum class Destination(val label: String, val icon: Int) {
    DASHBOARD("Painel", R.drawable.ic_dashboard),
    UPSCALER("Upscaler", R.drawable.ic_upscale),
    PROFILES("Perfis", R.drawable.ic_profiles),
    SETTINGS("Ajustes", R.drawable.ic_settings),
}

@Composable
fun AppRoot(viewModel: MainViewModel, state: UiState) {
    var destination by rememberSaveable { mutableStateOf(Destination.DASHBOARD) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                Destination.entries.forEach { item ->
                    NavigationBarItem(
                        selected = item == destination,
                        onClick = { destination = item },
                        icon = { Icon(painterResource(item.icon), contentDescription = null) },
                        label = { Text(item.label) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (destination) {
                Destination.DASHBOARD -> DashboardScreen(viewModel, state)
                Destination.UPSCALER -> UpscalerScreen(viewModel, state)
                Destination.PROFILES -> ProfilesScreen(viewModel, state)
                Destination.SETTINGS -> SettingsScreen(viewModel, state)
            }
        }
    }
}
