package com.escalaia.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class JobStatus { PENDING, RUNNING, DONE, FAILED, CANCELLED }

data class BatchItem<T>(
    val id: Long,
    val payload: T,
    val status: JobStatus = JobStatus.PENDING,
    val progress: Float = 0f,
    val error: String? = null,
)

/** Fila sequencial: um item por vez para não estourar memória nem aquecer o aparelho. */
class BatchQueue<T>(private val worker: suspend (T, (Float) -> Unit) -> Unit) {
    private val state = MutableStateFlow<List<BatchItem<T>>>(emptyList())
    val items: StateFlow<List<BatchItem<T>>> = state.asStateFlow()
    private val running = Mutex()
    private var nextId = 0L

    @Synchronized fun add(payloads: List<T>) {
        val added = payloads.map { BatchItem(++nextId, it) }
        state.update { it + added }
    }

    /** Cancela um item que ainda não começou. */
    fun cancel(id: Long) = state.update { list ->
        list.map { if (it.id == id && it.status == JobStatus.PENDING) it.copy(status = JobStatus.CANCELLED) else it }
    }

    fun clearFinished() = state.update { list ->
        list.filter { it.status == JobStatus.PENDING || it.status == JobStatus.RUNNING }
    }

    suspend fun run() = running.withLock {
        while (true) {
            currentCoroutineContext().ensureActive()
            val item = state.value.firstOrNull { it.status == JobStatus.PENDING } ?: break
            set(item.id) { it.copy(status = JobStatus.RUNNING) }
            try {
                worker(item.payload) { p -> set(item.id) { it.copy(progress = p) } }
                set(item.id) { it.copy(status = JobStatus.DONE, progress = 1f) }
            } catch (e: CancellationException) {
                set(item.id) { it.copy(status = JobStatus.CANCELLED) }
                throw e
            } catch (e: Exception) {
                set(item.id) { it.copy(status = JobStatus.FAILED, error = e.message ?: e.javaClass.simpleName) }
            } catch (e: OutOfMemoryError) {
                set(item.id) { it.copy(status = JobStatus.FAILED, error = "Memória insuficiente") }
            }
        }
    }

    private fun set(id: Long, change: (BatchItem<T>) -> BatchItem<T>) =
        state.update { list -> list.map { if (it.id == id) change(it) else it } }
}
