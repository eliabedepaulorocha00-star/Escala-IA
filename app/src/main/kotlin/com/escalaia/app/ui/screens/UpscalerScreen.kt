package com.escalaia.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.escalaia.app.MainViewModel
import com.escalaia.app.UiState
import com.escalaia.app.io.ExportFormat
import com.escalaia.app.ui.components.ChipRow
import com.escalaia.app.ui.components.Panel
import com.escalaia.app.ui.components.SwitchRow
import com.escalaia.app.ui.theme.Dimens
import com.escalaia.core.JobStatus

@Composable
fun UpscalerScreen(viewModel: MainViewModel, state: UiState) {
    val jobs by viewModel.queue.items.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        if (uris.isNotEmpty()) viewModel.enqueue(uris)
    }

    LazyColumn(contentPadding = PaddingValues(Dimens.l), verticalArrangement = Arrangement.spacedBy(Dimens.m)) {
        item {
            Panel("Exportação") {
                ChipRow(ExportFormat.entries, state.exportFormat, { it.name }) { viewModel.setExportFormat(it) }
                SwitchRow("Manter metadados essenciais", state.settings.keepMetadata) { v ->
                    viewModel.save { it.copy(keepMetadata = v) }
                }
                SwitchRow("Remover localização", state.settings.stripLocation) { v ->
                    viewModel.save { it.copy(stripLocation = v) }
                }
                Text("Salva em Imagens/EscalaIA com o perfil atual. Mantenha o app aberto durante o lote.")
                if (!viewModel.modelBundled) {
                    Text("Nenhum modelo de IA incluído: a ampliação usa bicúbica.", color = MaterialTheme.colorScheme.tertiary)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.s)) {
                Button(onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) { Text("Adicionar imagens") }
                OutlinedButton(onClick = { viewModel.stopBatch() }) { Text("Parar") }
                TextButton(onClick = { viewModel.queue.clearFinished() }) { Text("Limpar") }
            }
        }
        items(jobs, key = { it.id }) { item ->
            Panel("Imagem ${item.id}") {
                val label = when (item.status) {
                    JobStatus.PENDING -> "Na fila"
                    JobStatus.RUNNING -> "Processando ${(item.progress * 100).toInt()}%"
                    JobStatus.DONE -> "Concluída"
                    JobStatus.FAILED -> "Falhou: ${item.error}"
                    JobStatus.CANCELLED -> "Cancelada"
                }
                Text(label)
                LinearProgressIndicator(progress = { item.progress }, modifier = Modifier.fillMaxWidth())
                if (item.status == JobStatus.PENDING) {
                    TextButton(onClick = { viewModel.queue.cancel(item.id) }) { Text("Cancelar") }
                }
            }
        }
    }
}
