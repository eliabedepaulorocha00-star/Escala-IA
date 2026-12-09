package com.escalaia.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.escalaia.app.InstalledApp
import com.escalaia.app.MainViewModel
import com.escalaia.app.UiState
import com.escalaia.app.system.ShizukuShell
import com.escalaia.app.ui.components.ChipRow
import com.escalaia.app.ui.components.Panel
import com.escalaia.app.ui.components.PrecisionSlider
import com.escalaia.app.ui.theme.Dimens
import com.escalaia.core.AppRule
import com.escalaia.core.GameModeCommands
import com.escalaia.core.Preset
import com.escalaia.core.ScalingConfig

@Composable
fun ProfilesScreen(viewModel: MainViewModel, state: UiState) {
    val context = LocalContext.current
    var editing by remember { mutableStateOf<InstalledApp?>(null) }
    LaunchedEffect(Unit) { viewModel.loadApps(); viewModel.refreshShizuku() }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { viewModel.exportSettings(it) }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importSettings(it) }
    }
    val rules = state.settings.appRules.associateBy { it.packageName }

    LazyColumn(contentPadding = PaddingValues(Dimens.l), verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
        item {
            Panel("Presets em JSON") {
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.s)) {
                    Button(onClick = { exporter.launch("escalaia-preset.json") }) { Text("Exportar") }
                    OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
                        Text("Importar")
                    }
                    TextButton(onClick = { viewModel.resetSettings() }) { Text("Resetar") }
                }
            }
        }
        item {
            Panel("Shizuku") {
                when (state.shizuku) {
                    ShizukuShell.Status.READY -> Text("Conectado. O app pode aplicar o Game Mode nos jogos.")
                    ShizukuShell.Status.NO_PERMISSION -> {
                        Text("Shizuku ligado, falta autorizar o EscalaIA.")
                        Button(onClick = { viewModel.requestShizuku() }) { Text("Autorizar") }
                    }
                    ShizukuShell.Status.NOT_RUNNING -> {
                        Text("Shizuku desligado. Abra o app Shizuku e inicie o serviço (depuração sem fio).")
                        OutlinedButton(onClick = { viewModel.refreshShizuku() }) { Text("Verificar de novo") }
                    }
                }
            }
        }
        item {
            Panel("Regras por app") {
                Text("As regras aparecem no painel flutuante. Elas não alteram o gráfico de outros apps sozinhas.")
                OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) {
                    Text("Conceder acesso ao uso")
                }
            }
        }
        items(state.apps, key = { it.packageName }) { app ->
            Column(
                Modifier.fillMaxWidth().heightIn(min = Dimens.touch).clickable { editing = app }.padding(Dimens.s),
            ) {
                Text(app.label + if (app.isGame) "  · jogo" else "")
                val rule = rules[app.packageName]
                Text(
                    rule?.let { Preset.byId(it.presetId)?.label } ?: "Sem regra",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    editing?.let { app ->
        RuleDialog(
            app = app,
            current = rules[app.packageName],
            shizukuReady = state.shizuku == ShizukuShell.Status.READY && !state.gameBusy,
            onApplyNow = { viewModel.applyGame(it) },
            onRestoreNow = { viewModel.restoreGame(app.packageName) },
            onSave = { viewModel.saveRule(it); editing = null },
            onDelete = { viewModel.deleteRule(app.packageName); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun RuleDialog(
    app: InstalledApp,
    current: AppRule?,
    shizukuReady: Boolean,
    onApplyNow: (AppRule) -> Unit,
    onRestoreNow: () -> Unit,
    onSave: (AppRule) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var preset by remember { mutableStateOf(Preset.byId(current?.presetId) ?: Preset.BALANCED) }
    var limit by remember { mutableFloatStateOf(current?.thermalLimitC ?: 41f) }
    var downscale by remember { mutableFloatStateOf(current?.gameDownscale ?: 1f) }
    var fps by remember { mutableIntStateOf(current?.gameFps ?: 0) }

    fun copy(commands: List<String>) {
        val text = commands.joinToString("\n") { "adb shell $it" }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("adb", text))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(app.label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
                ChipRow(Preset.entries, preset, { it.label }) { preset = it }
                PrecisionSlider("Limite térmico", limit, 35f..46f, 1f, { "${it.toInt()} °C" }) { limit = it }
                if (app.isGame) {
                    PrecisionSlider("Resolução do jogo", downscale, 0.3f..1f, 0.05f, { "${(it * 100).toInt()}%" }) { downscale = it }
                    ChipRow(ScalingConfig.FPS_OPTIONS, fps, { if (it == 0) "Livre" else "$it" }) { fps = it }
                    Text("Game Mode (Android 13+): precisa de ADB ou Shizuku e de reiniciar o jogo. Sem IA.")
                    OutlinedButton(onClick = { copy(GameModeCommands.apply(app.packageName, downscale, fps)) }) {
                        Text("Copiar comandos")
                    }
                    TextButton(onClick = { copy(GameModeCommands.reset(app.packageName)) }) { Text("Copiar reversão") }
                    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.s)) {
                        Button(
                            enabled = shizukuReady,
                            onClick = { onApplyNow(AppRule(app.packageName, preset.id, limit, downscale, fps)) },
                        ) { Text("Aplicar agora") }
                        OutlinedButton(enabled = shizukuReady, onClick = onRestoreNow) { Text("Restaurar") }
                    }
                    if (!shizukuReady) Text("Aplicar e restaurar precisam do Shizuku conectado.", style = MaterialTheme.typography.labelMedium)
                }
                if (current != null) TextButton(onClick = onDelete) { Text("Remover regra") }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(AppRule(app.packageName, preset.id, limit, downscale, fps)) }) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
    )
}
