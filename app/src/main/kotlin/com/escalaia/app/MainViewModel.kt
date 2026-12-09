package com.escalaia.app

import android.app.Application
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.escalaia.app.ai.Engine
import com.escalaia.app.data.SettingsRepository
import com.escalaia.app.io.ExportFormat
import com.escalaia.app.io.ImageIo
import com.escalaia.app.io.toBitmap
import com.escalaia.app.system.DeviceMonitor
import com.escalaia.app.system.GameModeController
import com.escalaia.app.system.ShizukuShell
import com.escalaia.app.system.Telemetry
import com.escalaia.core.AppRule
import com.escalaia.core.AppSettings
import com.escalaia.core.Backend
import com.escalaia.core.BatchQueue
import com.escalaia.core.Benchmark
import com.escalaia.core.ConfigResolver
import com.escalaia.core.DiagnosticLog
import com.escalaia.core.EffectiveConfig
import com.escalaia.core.JobStatus
import com.escalaia.core.PixelImage
import com.escalaia.core.Preset
import com.escalaia.core.RollingStats
import com.escalaia.core.ScalingConfig
import com.escalaia.core.SettingsCodec
import com.escalaia.core.Stats
import com.escalaia.core.ThermalGovernor
import com.escalaia.core.ThermalLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class Preview(
    val original: ImageBitmap? = null,
    val processed: ImageBitmap? = null,
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    val processing: Boolean = false,
    val note: String? = null,
)

data class BenchmarkRow(val label: String, val stats: Stats?)

data class InstalledApp(val packageName: String, val label: String, val isGame: Boolean)

data class UiState(
    val settings: AppSettings = AppSettings(),
    val effective: EffectiveConfig = EffectiveConfig(AppSettings().config),
    val telemetry: Telemetry = Telemetry(),
    val thermalLevel: ThermalLevel = ThermalLevel.NORMAL,
    val frame: Stats = Stats.of(emptyList()),
    val preview: Preview = Preview(),
    val benchmark: List<BenchmarkRow> = emptyList(),
    val recommended: Preset? = null,
    val benchmarking: Boolean = false,
    val exportFormat: ExportFormat = ExportFormat.PNG,
    val apps: List<InstalledApp> = emptyList(),
    val shizuku: ShizukuShell.Status = ShizukuShell.Status.NOT_RUNNING,
    val gameBusy: Boolean = false,
    val message: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val context get() = getApplication<Application>()
    private val repository = SettingsRepository(application)
    private val log = DiagnosticLog()
    private val engine = Engine(application) { log.add("WARN", it) }
    private val monitor = DeviceMonitor(application)
    private val governor = ThermalGovernor()
    private val shizuku = ShizukuShell()
    private val games = GameModeController(application, shizuku)
    private var stopListening: (() -> Unit)? = null
    private val frameStats = RollingStats()

    private val state = MutableStateFlow(UiState())
    val ui = state.asStateFlow()

    private val previewSource = MutableStateFlow(Benchmark.scene(256))

    val queue = BatchQueue<Uri> { uri, progress -> processFile(uri, progress) }
    private var batchJob: Job? = null

    val modelBundled get() = engine.modelBundled

    init {
        viewModelScope.launch {
            repository.settings.collect { settings -> state.update { it.copy(settings = settings).resolved() } }
        }
        viewModelScope.launch { renderPreviews() }
        stopListening = shizuku.listen { refreshShizuku() }
        refreshShizuku()
    }

    fun refreshShizuku() = state.update { it.copy(shizuku = shizuku.status()) }

    fun requestShizuku() = shizuku.requestPermission()

    fun applyGame(rule: AppRule) {
        saveRule(rule)
        runGame { games.apply(rule) }
    }

    fun restoreGame(packageName: String) = runGame { games.restore(packageName) }

    private fun runGame(action: suspend () -> Result<String>) = viewModelScope.launch {
        state.update { it.copy(gameBusy = true) }
        val result = action()
        log.add(if (result.isSuccess) "INFO" else "ERROR", "Game Mode: ${result.exceptionOrNull()?.message ?: result.getOrNull()}")
        state.update {
            it.copy(gameBusy = false, message = result.getOrElse { e -> "Falhou: ${e.message}" })
        }
    }

    /** Chamado pela UI apenas enquanto está visível. */
    suspend fun monitorLoop() {
        while (currentCoroutineContext().isActive) {
            refreshDevice()
            delay(1_000)
        }
    }

    private suspend fun refreshDevice() {
        val telemetry = withContext(Dispatchers.Default) { monitor.sample() }
        val limit = state.value.settings.config.thermalLimitC
        val level = governor.update(telemetry.device, limit, SystemClock.elapsedRealtime())
        if (level != state.value.thermalLevel) log.add("INFO", "Nível térmico: $level")
        state.update { it.copy(telemetry = telemetry, thermalLevel = level).resolved() }
    }

    private fun UiState.resolved() =
        copy(effective = ConfigResolver.resolve(settings, telemetry.device, thermalLevel))

    private suspend fun renderPreviews() {
        combine(previewSource, state.map { it.effective.config }.distinctUntilChanged()) { s, c -> s to c }
            .collectLatest { (source, config) ->
                delay(150) // debounce de ajustes em sequência
                val job = currentCoroutineContext()
                state.update { it.copy(preview = it.preview.copy(processing = true)) }
                try {
                    val result = engine.use(config.backend) { it.process(source, config, { job.ensureActive() }) }
                    frameStats.add(result.totalMillis)
                    val original = source.toBitmap().asImageBitmap()
                    val processed = result.image.toBitmap().asImageBitmap()
                    state.update {
                        it.copy(
                            frame = frameStats.snapshot(),
                            preview = Preview(original, processed, source.width, source.height, false, result.note),
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.add("ERROR", "Preview: ${e.javaClass.simpleName}: ${e.message}")
                    state.update { it.copy(preview = it.preview.copy(processing = false, note = e.message)) }
                }
            }
    }

    /** Preview usa um recorte central em 1:1, para comparar detalhes reais. */
    fun choosePreview(uri: Uri) = viewModelScope.launch {
        runCatching {
            withContext(Dispatchers.Default) { centerCrop(ImageIo.decode(context, uri), 256) }
        }.onSuccess { previewSource.value = it }
            .onFailure { report("Não foi possível abrir a imagem", it) }
    }

    private fun centerCrop(src: PixelImage, size: Int): PixelImage {
        val w = minOf(size, src.width)
        val h = minOf(size, src.height)
        val out = PixelImage(w, h)
        for (y in 0 until h) for (x in 0 until w) {
            out.pixels[y * w + x] = src[(src.width - w) / 2 + x, (src.height - h) / 2 + y]
        }
        return out
    }

    fun applyPreset(preset: Preset) = save { s ->
        s.copy(config = preset.config.copy(backend = s.config.backend), presetId = preset.id)
    }

    fun edit(change: (ScalingConfig) -> ScalingConfig) = save { s ->
        s.copy(config = change(s.config).sanitized(), presetId = null)
    }

    fun save(change: (AppSettings) -> AppSettings) {
        viewModelScope.launch { repository.update(change) }
    }

    fun setExportFormat(format: ExportFormat) = state.update { it.copy(exportFormat = format) }

    fun enqueue(uris: List<Uri>) {
        queue.add(uris)
        if (batchJob?.isActive == true) return
        batchJob = viewModelScope.launch {
            while (queue.items.value.any { it.status == JobStatus.PENDING }) queue.run()
        }
    }

    fun stopBatch() {
        queue.items.value.forEach { queue.cancel(it.id) }
        batchJob?.cancel()
    }

    private suspend fun processFile(uri: Uri, progress: (Float) -> Unit) {
        refreshDevice() // proteção térmica vale também no meio do lote
        val snapshot = state.value
        val config = snapshot.effective.config
        val job = currentCoroutineContext()
        try {
            val source = withContext(Dispatchers.IO) { ImageIo.decode(context, uri) }
            val result = engine.use(config.backend) { it.process(source, config, { job.ensureActive() }, progress) }
            withContext(Dispatchers.IO) {
                ImageIo.save(
                    context, result.image, uri, snapshot.exportFormat,
                    snapshot.settings.keepMetadata, snapshot.settings.stripLocation,
                )
            }
            log.add("INFO", "Item ok em ${result.totalMillis.toInt()} ms: ${result.timings.joinToString { "${it.stage}=${it.millis.toInt()}" }}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log.add("ERROR", "Lote: ${e.javaClass.simpleName}: ${e.message}")
            throw e
        }
    }

    fun runBenchmark() = viewModelScope.launch {
        if (state.value.benchmarking) return@launch
        state.update { it.copy(benchmarking = true, benchmark = emptyList(), recommended = null) }
        val job = currentCoroutineContext()
        val backends = if (engine.modelBundled) listOf(Backend.CPU, Backend.GPU, Backend.NPU) else listOf(Backend.CPU)
        try {
            for (backend in backends) {
                val stats = engine.use(backend) { pipeline ->
                    if (engine.modelBundled && engine.activeBackend != backend) null
                    else Benchmark.run(pipeline, Preset.BALANCED.config, checkCancelled = { job.ensureActive() })
                }
                val label = if (engine.modelBundled) backend.name else "CPU (sem modelo de IA)"
                log.add("INFO", "Benchmark $label: ${stats?.median ?: "indisponível"}")
                state.update { it.copy(benchmark = it.benchmark + BenchmarkRow(label, stats)) }
            }
            val best = state.value.benchmark.mapNotNull { it.stats?.median }.minOrNull()
            state.update { it.copy(recommended = best?.let(Benchmark::recommend)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            report("Benchmark falhou", e)
        } finally {
            state.update { it.copy(benchmarking = false) }
        }
    }

    fun exportSettings(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")!!.use {
                it.write(SettingsCodec.encode(state.value.settings).toByteArray())
            }
        }.onSuccess { say("Preset exportado") }.onFailure { report("Falha ao exportar", it) }
    }

    fun importSettings(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            val text = context.contentResolver.openInputStream(uri)!!.bufferedReader().use { reader ->
                val buffer = CharArray(70_000) // o codec recusa acima de 64 Ki
                var total = 0
                while (total < buffer.size) {
                    val read = reader.read(buffer, total, buffer.size - total)
                    if (read < 0) break
                    total += read
                }
                String(buffer, 0, total)
            }
            val imported = SettingsCodec.decode(text).getOrThrow()
            repository.update { imported }
        }.onSuccess { say("Preset importado") }.onFailure { report("Preset inválido", it) }
    }

    fun resetSettings() = save { AppSettings() }

    fun loadApps() = viewModelScope.launch {
        val apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map {
                    val info = it.activityInfo.applicationInfo
                    InstalledApp(info.packageName, info.loadLabel(pm).toString(), info.category == ApplicationInfo.CATEGORY_GAME)
                }
                .distinctBy { it.packageName }
                .sortedWith(compareByDescending<InstalledApp> { it.isGame }.thenBy { it.label.lowercase() })
        }
        state.update { it.copy(apps = apps) }
    }

    fun saveRule(rule: AppRule) = save { s ->
        s.copy(appRules = s.appRules.filterNot { it.packageName == rule.packageName } + rule)
    }

    fun deleteRule(packageName: String) = save { s ->
        s.copy(appRules = s.appRules.filterNot { it.packageName == packageName })
    }

    fun diagnostics(): String {
        val t = state.value.telemetry
        val soc = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE
        return buildString {
            appendLine("EscalaIA diagnóstico")
            appendLine("Aparelho: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("SoC: $soc, núcleos: ${Runtime.getRuntime().availableProcessors()}")
            appendLine("Heap máx.: ${Runtime.getRuntime().maxMemory() / 1_048_576} MB, saída máx.: ${engine.maxOutputPixels} px")
            appendLine("Modelo de IA incluído: ${engine.modelBundled}, backend ativo: ${engine.activeBackend ?: "nenhum"}")
            appendLine("Status térmico: ${t.device.thermalStatus}, bateria: ${t.device.batteryTempC} °C")
            appendLine()
            append(log.dump())
        }
    }

    fun clearMessage() = state.update { it.copy(message = null) }
    private fun say(message: String) = state.update { it.copy(message = message) }
    private fun report(title: String, error: Throwable) {
        log.add("ERROR", "$title: ${error.message}")
        say("$title: ${error.message ?: error.javaClass.simpleName}")
    }

    override fun onCleared() {
        stopListening?.invoke()
        engine.close()
    }
}
