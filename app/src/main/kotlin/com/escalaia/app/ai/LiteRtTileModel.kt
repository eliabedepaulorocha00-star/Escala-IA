package com.escalaia.app.ai

import android.content.Context
import com.escalaia.core.Backend
import com.escalaia.core.TileModel
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import java.io.File

/**
 * Super-resolução com a API CompiledModel do LiteRT.
 *
 * O PROJETO NÃO INCLUI MODELO. Coloque em app/src/main/assets/models/sr_x2.tflite um modelo com:
 *   entrada  float32 [1, 128, 128, 3] RGB em 0..1
 *   saída    float32 [1, 256, 256, 3] RGB em 0..1
 * Confira a licença do modelo antes de distribuir.
 */
class LiteRtTileModel private constructor(
    private val model: CompiledModel,
    val backend: Backend,
) : TileModel {
    override val inputSize = INPUT_SIZE
    override val scale = SCALE
    override val label = "LiteRT ${backend.name}"

    private val inputs = model.createInputBuffers()
    private val outputs = model.createOutputBuffers()
    private var closed = false

    @Synchronized
    override fun run(input: FloatArray): FloatArray {
        check(!closed) { "Modelo já fechado" }
        inputs[0].writeFloat(input)
        model.run(inputs, outputs)
        return outputs[0].readFloat()
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        inputs.forEach { it.close() }
        outputs.forEach { it.close() }
        model.close()
    }

    companion object {
        private const val ASSET = "models/sr_x2.tflite"
        private const val INPUT_SIZE = 128
        private const val SCALE = 2

        fun isBundled(context: Context) =
            context.assets.list("models")?.contains(ASSET.substringAfter('/')) == true

        /** AUTO tenta NPU, GPU e CPU, nessa ordem. Uma escolha explícita não faz fallback. */
        fun create(context: Context, requested: Backend, log: (String) -> Unit): LiteRtTileModel? {
            if (!isBundled(context)) return null
            val file = File(context.filesDir, "sr_x2.tflite")
            context.assets.open(ASSET).use { input -> file.outputStream().use { input.copyTo(it) } }
            val order = if (requested == Backend.AUTO) listOf(Backend.NPU, Backend.GPU, Backend.CPU) else listOf(requested)
            for (backend in order) {
                try {
                    val accelerator = when (backend) {
                        Backend.NPU -> Accelerator.NPU
                        Backend.GPU -> Accelerator.GPU
                        else -> Accelerator.CPU
                    }
                    val compiled = CompiledModel.create(file.absolutePath, CompiledModel.Options(accelerator))
                    val candidate = LiteRtTileModel(compiled, backend)
                    // Uma inferência de teste revela falhas que só aparecem na execução.
                    candidate.run(FloatArray(INPUT_SIZE * INPUT_SIZE * 3))
                    return candidate
                } catch (e: Exception) {
                    log("Backend ${backend.name} indisponível: ${e.message}")
                }
            }
            return null
        }
    }
}
