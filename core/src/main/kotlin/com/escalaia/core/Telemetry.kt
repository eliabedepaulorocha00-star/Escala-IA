package com.escalaia.core

import kotlin.math.ceil

/** Janela deslizante de tempos por quadro. */
class RollingStats(private val capacity: Int = 60) {
    private val values = ArrayDeque<Double>()

    @Synchronized fun add(millis: Double) {
        values.addLast(millis)
        if (values.size > capacity) values.removeFirst()
    }

    @Synchronized fun snapshot(): Stats = Stats.of(values.toList())
}

data class Stats(val count: Int, val median: Double, val p95: Double, val mean: Double) {
    /** Quadros por segundo que o pipeline conseguiria sustentar. */
    val equivalentFps get() = if (mean > 0) 1000.0 / mean else 0.0

    companion object {
        fun of(samples: List<Double>): Stats {
            if (samples.isEmpty()) return Stats(0, 0.0, 0.0, 0.0)
            val s = samples.sorted()
            val median = if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
            val p95 = s[(ceil(s.size * 0.95).toInt() - 1).coerceIn(0, s.size - 1)]
            return Stats(s.size, median, p95, s.average())
        }
    }
}

/** Limitador de FPS para laços de renderização próprios. */
class FramePacer(private val fpsCap: Int) {
    private var next = 0L

    /** Quantos nanossegundos esperar antes de começar o próximo quadro. */
    fun delayNanos(now: Long): Long {
        if (fpsCap <= 0) return 0
        val period = 1_000_000_000L / fpsCap
        // Se atrasou mais de um período, recomeça em vez de disparar quadros acumulados.
        if (next == 0L || now - next > period) next = now
        val wait = (next - now).coerceAtLeast(0)
        next += period
        return wait
    }
}

object Benchmark {
    /** Cena padrão gerada por código: degradês, xadrez fino e círculos. Sempre idêntica. */
    fun scene(size: Int = 192): PixelImage {
        val img = PixelImage(size, size)
        for (y in 0 until size) for (x in 0 until size) {
            val checker = if (((x / 3) + (y / 3)) % 2 == 0) 230 else 25
            val dx = x - size / 2
            val dy = y - size / 2
            val ring = if (((dx * dx + dy * dy) / 90) % 2 == 0) 200 else 60
            val r = if (x < size / 2) x * 255 / size else checker
            val g = if (y < size / 2) y * 255 / size else ring
            val b = (x + y) * 255 / (2 * size)
            img.pixels[y * size + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return img
    }

    /** Aquece, mede [runs] execuções e devolve a estatística. */
    fun run(pipeline: ProcessingPipeline, config: ScalingConfig, runs: Int = 5, checkCancelled: () -> Unit = {}): Stats {
        val image = scene()
        pipeline.process(image, config, checkCancelled)
        return Stats.of(List(runs) { pipeline.process(image, config, checkCancelled).totalMillis })
    }

    /** Limiares iniciais; calibrar com medições em aparelhos reais. */
    fun recommend(medianMillis: Double): Preset = when {
        medianMillis <= 60 -> Preset.PURE_QUALITY
        medianMillis <= 200 -> Preset.BALANCED
        medianMillis <= 600 -> Preset.LOW_POWER
        else -> Preset.ULTRA_PERFORMANCE
    }
}

/** Log em memória, limitado. Não registra nomes de arquivos nem conteúdo do usuário. */
class DiagnosticLog(private val capacity: Int = 300, private val clock: () -> Long = System::currentTimeMillis) {
    private val lines = ArrayDeque<String>()

    @Synchronized fun add(level: String, message: String) {
        lines.addLast("${clock()} $level $message")
        if (lines.size > capacity) lines.removeFirst()
    }

    @Synchronized fun dump(): String = lines.joinToString("\n")
}
