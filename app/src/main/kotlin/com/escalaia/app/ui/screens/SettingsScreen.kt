package com.escalaia.app.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.escalaia.app.MainViewModel
import com.escalaia.app.UiState
import com.escalaia.app.overlay.OverlayService
import com.escalaia.app.ui.components.ChipRow
import com.escalaia.app.ui.components.Panel
import com.escalaia.app.ui.components.PrecisionSlider
import com.escalaia.app.ui.components.SwitchRow
import com.escalaia.app.ui.theme.Dimens
import com.escalaia.core.Backend
import com.escalaia.core.ThemeMode

@Composable
fun SettingsScreen(viewModel: MainViewModel, state: UiState) {
    val context = LocalContext.current
    val settings = state.settings

    fun startOverlay() {
        if (!Settings.canDrawOverlays(context)) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
            )
        } else {
            context.startForegroundService(Intent(context, OverlayService::class.java))
        }
    }
    // O serviço funciona mesmo se a notificação for negada.
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { startOverlay() }

    LazyColumn(contentPadding = PaddingValues(Dimens.l), verticalArrangement = Arrangement.spacedBy(Dimens.m)) {
        item {
            Panel("Aceleração") {
                ChipRow(Backend.entries, settings.config.backend, { it.name }) { v -> viewModel.edit { it.copy(backend = v) } }
                Button(onClick = { viewModel.runBenchmark() }, enabled = !state.benchmarking) {
                    Text(if (state.benchmarking) "Medindo…" else "Benchmark rápido")
                }
                state.benchmark.forEach { row ->
                    val stats = row.stats
                    Text(
                        if (stats == null) "${row.label}: indisponível"
                        else "${row.label}: ${"%.0f".format(stats.median)} ms (p95 ${"%.0f".format(stats.p95)})",
                    )
                }
                state.recommended?.let { preset ->
                    Text("Recomendado: ${preset.label}", color = MaterialTheme.colorScheme.secondary)
                    OutlinedButton(onClick = { viewModel.applyPreset(preset) }) { Text("Aplicar") }
                }
            }
        }
        item {
            Panel("Temperatura e bateria") {
                SwitchRow("Proteção térmica", settings.thermalProtection) { v -> viewModel.save { it.copy(thermalProtection = v) } }
                PrecisionSlider("Limite da bateria", settings.config.thermalLimitC, 35f..46f, 1f, { "${it.toInt()} °C" }) { v ->
                    viewModel.edit { it.copy(thermalLimitC = v) }
                }
                SwitchRow("Economia fora da tomada", settings.batterySaverMode) { v -> viewModel.save { it.copy(batterySaverMode = v) } }
                PrecisionSlider("Ativar abaixo de", settings.batteryThreshold.toFloat(), 5f..80f, 5f, { "${it.toInt()}%" }) { v ->
                    viewModel.save { it.copy(batteryThreshold = v.toInt()) }
                }
            }
        }
        item {
            Panel("Painel flutuante") {
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.s)) {
                    Button(onClick = {
                        if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else startOverlay()
                    }) { Text("Ativar") }
                    OutlinedButton(onClick = { context.stopService(Intent(context, OverlayService::class.java)) }) {
                        Text("Desativar")
                    }
                }
            }
        }
        item {
            Panel("Aparência") {
                ChipRow(
                    ThemeMode.entries, settings.themeMode,
                    { when (it) { ThemeMode.DARK -> "Escuro"; ThemeMode.LIGHT -> "Claro"; ThemeMode.SYSTEM -> "Sistema" } },
                ) { v -> viewModel.save { it.copy(themeMode = v) } }
                if (Build.VERSION.SDK_INT >= 31) {
                    SwitchRow("Cores dinâmicas (Material You)", settings.dynamicColor) { v -> viewModel.save { it.copy(dynamicColor = v) } }
                }
            }
        }
        item {
            Panel("Diagnóstico") {
                Text("O relatório traz modelo do aparelho, capacidades, tempos e erros. Revise antes de enviar.")
                OutlinedButton(onClick = {
                    val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, viewModel.diagnostics())
                    context.startActivity(Intent.createChooser(share, "Compartilhar diagnóstico"))
                }) { Text("Compartilhar relatório") }
            }
        }
    }
}
