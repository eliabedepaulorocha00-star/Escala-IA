package com.escalaia.core

import kotlin.math.roundToInt

/** Rede de super-resolução de entrada fixa. Tensor RGB intercalado (NHWC), valores 0..1. */
interface TileModel : AutoCloseable {
    val inputSize: Int
    val scale: Int
    val label: String
    fun run(input: FloatArray): FloatArray
    override fun close() {}
}

/**
 * Executa um [TileModel] em blocos. Cada bloco leva uma margem de [overlap] pixels que é
 * descartada na saída, o que evita emendas visíveis.
 */
class TiledUpscaler(private val model: TileModel, private val overlap: Int = 8) {
    val scale get() = model.scale
    val label get() = model.label

    fun upscale(src: PixelImage, checkCancelled: () -> Unit = {}, onProgress: (Float) -> Unit = {}): PixelImage {
        val n = model.inputSize
        val s = model.scale
        val core = n - 2 * overlap
        require(core > 0) { "Margem maior que o bloco do modelo" }
        val out = PixelImage(src.width * s, src.height * s)
        val cols = (src.width + core - 1) / core
        val rows = (src.height + core - 1) / core
        val input = FloatArray(n * n * 3)

        for (ty in 0 until rows) for (tx in 0 until cols) {
            checkCancelled()
            val x0 = tx * core
            val y0 = ty * core
            var i = 0
            for (y in 0 until n) for (x in 0 until n) {
                val p = src[x0 - overlap + x, y0 - overlap + y]
                input[i++] = channel(p, 16); input[i++] = channel(p, 8); input[i++] = channel(p, 0)
            }
            val result = model.run(input)
            require(result.size == n * s * n * s * 3) { "Saída do modelo com formato inesperado" }
            val copyW = minOf(core, src.width - x0) * s
            val copyH = minOf(core, src.height - y0) * s
            for (y in 0 until copyH) for (x in 0 until copyW) {
                val j = ((y + overlap * s) * n * s + x + overlap * s) * 3
                val alpha = src[x0 + x / s, y0 + y / s] ushr 24
                out.pixels[(y0 * s + y) * out.width + x0 * s + x] =
                    argb(alpha, result[j], result[j + 1], result[j + 2])
            }
            onProgress((ty * cols + tx + 1f) / (rows * cols))
        }
        return out
    }
}

data class StageTiming(val stage: String, val millis: Double)

data class PipelineResult(
    val image: PixelImage,
    val timings: List<StageTiming>,
    val usedAi: Boolean,
    val note: String? = null,
) {
    val totalMillis get() = timings.sumOf { it.millis }
}

/** deblock -> downscale -> denoise -> upscale (bicúbica + IA) -> CAS -> cor. */
class ProcessingPipeline(
    private val upscaler: TiledUpscaler?,
    private val maxOutputPixels: Long = 16_000_000,
) {
    fun process(
        source: PixelImage,
        rawConfig: ScalingConfig,
        checkCancelled: () -> Unit = {},
        onProgress: (Float) -> Unit = {},
    ): PipelineResult {
        val c = rawConfig.sanitized()
        val outW = scaled(source.width, c.outputScale)
        val outH = scaled(source.height, c.outputScale)
        require(outW.toLong() * outH <= maxOutputPixels) {
            "Saída de ${outW}x$outH passa do limite de memória deste aparelho"
        }
        val timings = mutableListOf<StageTiming>()
        fun <T> stage(name: String, progress: Float, block: () -> T): T {
            checkCancelled()
            val start = System.nanoTime()
            val value = block()
            timings += StageTiming(name, (System.nanoTime() - start) / 1e6)
            onProgress(progress)
            return value
        }

        var img = stage("deblock", 0.05f) { Filters.deblock(source, c.deblock) }
        img = stage("downscale", 0.10f) {
            Resampler.resize(img, scaled(source.width, c.internalScale), scaled(source.height, c.internalScale))
        }
        img = stage("denoise", 0.20f) { Filters.denoise(img, c.denoise) }
        val internal = img
        img = stage("bicubic", 0.30f) { Resampler.resize(internal, outW, outH) }

        var usedAi = false
        var note: String? = null
        val ai = upscaler
        if (c.aiIntensity > 0f) {
            when {
                ai == null -> note = "Sem modelo de IA: usando bicúbica"
                internal.width.toLong() * ai.scale * internal.height * ai.scale > maxOutputPixels ->
                    note = "IA ignorada: saída intermediária grande demais"
                else -> {
                    val base = img
                    img = stage("ai", 0.85f) {
                        val raw = ai.upscale(internal, checkCancelled) { onProgress(0.30f + 0.55f * it) }
                        Filters.blend(base, Resampler.resize(raw, outW, outH), c.aiIntensity)
                    }
                    usedAi = true
                }
            }
        }
        val upscaled = img
        img = stage("cas", 0.93f) { Filters.cas(upscaled, c.sharpness) }
        val sharpened = img
        img = stage("color", 1f) { Filters.color(sharpened, c) }
        return PipelineResult(img, timings, usedAi, note)
    }

    private fun scaled(size: Int, factor: Float) = (size * factor).roundToInt().coerceAtLeast(1)
}
