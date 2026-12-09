package com.escalaia.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.escalaia.app.MainViewModel
import com.escalaia.app.UiState
import com.escalaia.app.ui.components.BeforeAfter
import com.escalaia.app.ui.components.ChipRow
import com.escalaia.app.ui.components.Panel
import com.escalaia.app.ui.components.PrecisionSlider
import com.escalaia.app.ui.components.TelemetryCard
import com.escalaia.app.ui.theme.Dimens
import com.escalaia.core.Preset
import com.escalaia.core.ScalingConfig
import com.escalaia.core.ThermalLevel
import kotlin.math.roundToInt

@Composable
fun DashboardScreen(viewModel: MainViewModel, state: UiState) {
    var zoom by rememberSaveable { mutableIntStateOf(1) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    val config = state.settings.config
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { viewModel.choosePreview(it) }
    }

    LazyColumn(
        contentPadding = PaddingValues(Dimens.l),
        verticalArrangement = Arrangement.spacedBy(Dimens.m),
    ) {
        if (state.effective.reasons.isNotEmpty()) item {
            Panel("Ajuste automático ativo") {
                state.effective.reasons.forEach { Text(it, color = MaterialTheme.colorScheme.tertiary) }
            }
        }
        item {
            Panel("Antes / depois") {
                Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                    val original = state.preview.original
                    val processed = state.preview.processed
                    if (original != null && processed != null) {
                        BeforeAfter(original, processed, zoom, Modifier.fillMaxSize())
                    }
                    if (state.preview.processing) CircularProgressIndicator()
                }
                state.preview.note?.let { Text(it, color = MaterialTheme.colorScheme.tertiary) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { ChipRow(listOf(1, 2, 4), zoom, { "${it}x" }) { zoom = it } }
                    OutlinedButton(onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) { Text("Trocar imagem") }
                }
            }
        }
        item { TelemetryGrid(state) }
        item {
            Panel("Perfil") {
                ChipRow(Preset.entries, Preset.byId(state.settings.presetId), { it.label }) { viewModel.applyPreset(it) }
                if (state.settings.presetId == null) Text("Ajuste manual", style = MaterialTheme.typography.labelMedium)
            }
        }
        item {
            Panel("Escala e IA") {
                Text(resolutionSummary(state), color = MaterialTheme.colorScheme.onSurfaceVariant)
                PrecisionSlider("Escala interna", config.internalScale, 0.25f..1f, 0.05f, ::percent) { v ->
                    viewModel.edit { it.copy(internalScale = v) }
                }
                PrecisionSlider("Fator de saída", config.outputScale, 1f..4f, 0.25f, { "%.2fx".format(it) }) { v ->
                    viewModel.edit { it.copy(outputScale = v) }
                }
                PrecisionSlider("Intensidade da IA", config.aiIntensity, 0f..1f, 0.05f, ::percent) { v ->
                    viewModel.edit { it.copy(aiIntensity = v) }
                }
                PrecisionSlider("Nitidez (CAS)", config.sharpness, 0f..1f, 0.05f, ::percent) { v ->
                    viewModel.edit { it.copy(sharpness = v) }
                }
                Text("Limite de FPS")
                ChipRow(ScalingConfig.FPS_OPTIONS, config.fpsCap, { if (it == 0) "Livre" else "$it" }) { v ->
                    viewModel.edit { it.copy(fpsCap = v) }
                }
                TextButton(onClick = { advanced = !advanced }) {
                    Text(if (advanced) "Ocultar limpeza e cor" else "Limpeza e cor")
                }
            }
        }
        if (advanced) item { CleanupAndColor(viewModel, config) }
    }
}

@Composable
private fun TelemetryGrid(state: UiState) {
    val t = state.telemetry
    val hot = state.thermalLevel >= ThermalLevel.HOT
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.s)) {
        TelemetryCard("Quadro", "%.0f".format(state.frame.median), "ms (mediana)", Modifier.weight(1f))
        TelemetryCard("Taxa", "%.1f".format(state.frame.equivalentFps), "FPS do preview", Modifier.weight(1f))
        TelemetryCard(
            "Bateria", t.device.batteryTempC?.let { "%.1f".format(it) } ?: "--", "°C",
            Modifier.weight(1f), alert = hot,
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.s)) {
        TelemetryCard("Memória", "${t.appMemoryMb}", "MB do app", Modifier.weight(1f))
        TelemetryCard("CPU", "${t.appCpuPercent}", "% do app", Modifier.weight(1f))
        TelemetryCard("Térmico", "${t.device.thermalStatus}", state.thermalLevel.name, Modifier.weight(1f), alert = hot)
    }
}

@Composable
private fun CleanupAndColor(viewModel: MainViewModel, c: ScalingConfig) {
    Panel("Limpeza e cor") {
        PrecisionSlider("Redução de ruído", c.denoise, 0f..1f, 0.05f, ::percent) { v -> viewModel.edit { it.copy(denoise = v) } }
        PrecisionSlider("Blocos de compressão", c.deblock, 0f..1f, 0.05f, ::percent) { v -> viewModel.edit { it.copy(deblock = v) } }
        PrecisionSlider("Brilho", c.brightness, -0.5f..0.5f, 0.05f, ::percent) { v -> viewModel.edit { it.copy(brightness = v) } }
        PrecisionSlider("Contraste", c.contrast, 0.5f..1.5f, 0.05f, ::percent) { v -> viewModel.edit { it.copy(contrast = v) } }
        PrecisionSlider("Saturação", c.saturation, 0f..2f, 0.05f, ::percent) { v -> viewModel.edit { it.copy(saturation = v) } }
        PrecisionSlider("Temperatura de cor", c.temperature, -1f..1f, 0.05f, ::percent) { v -> viewModel.edit { it.copy(temperature = v) } }
        PrecisionSlider("Vinheta", c.vignette, 0f..1f, 0.05f, ::percent) { v -> viewModel.edit { it.copy(vignette = v) } }
    }
}

private fun percent(v: Float) = "${(v * 100).roundToInt()}%"

private fun resolutionSummary(state: UiState): String {
    val w = state.preview.sourceWidth
    val h = state.preview.sourceHeight
    val c = state.effective.config
    fun size(f: Float) = "${(w * f).roundToInt()}×${(h * f).roundToInt()}"
    return "Origem ${w}×$h → interna ${size(c.internalScale)} → saída ${size(c.outputScale)}"
}
