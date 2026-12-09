package com.escalaia.app.ai

import android.content.Context
import com.escalaia.core.Backend
import com.escalaia.core.ProcessingPipeline
import com.escalaia.core.TiledUpscaler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Dono do modelo. Um processamento por vez: preview, lote e benchmark não competem por memória. */
class Engine(private val context: Context, private val log: (String) -> Unit) {
    private val mutex = Mutex()
    private var requested: Backend? = null
    private var model: LiteRtTileModel? = null

    val modelBundled = LiteRtTileModel.isBundled(context)
    val maxOutputPixels = minOf(16_000_000L, Runtime.getRuntime().maxMemory() / 32)

    @Volatile var activeBackend: Backend? = null
        private set

    suspend fun <T> use(backend: Backend, block: (ProcessingPipeline) -> T): T = mutex.withLock {
        withContext(Dispatchers.Default) {
            if (requested != backend) {
                model?.close()
                model = LiteRtTileModel.create(context, backend, log)
                requested = backend
                activeBackend = model?.backend
            }
            block(ProcessingPipeline(model?.let { TiledUpscaler(it) }, maxOutputPixels))
        }
    }

    fun close() {
        // LiteRtTileModel.close é sincronizado com run().
        model?.close()
        model = null
        requested = null
    }
}
