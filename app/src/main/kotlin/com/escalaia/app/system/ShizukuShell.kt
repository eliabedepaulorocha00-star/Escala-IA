package com.escalaia.app.system

import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

data class ShellResult(val code: Int, val out: String, val err: String)

/** Executa comandos com a permissão de "shell" do Shizuku (a mesma do ADB). */
class ShizukuShell {
    enum class Status { NOT_RUNNING, NO_PERMISSION, READY }

    fun status(): Status = try {
        when {
            !Shizuku.pingBinder() -> Status.NOT_RUNNING
            Shizuku.isPreV11() -> Status.NOT_RUNNING
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> Status.READY
            else -> Status.NO_PERMISSION
        }
    } catch (e: Throwable) {
        Status.NOT_RUNNING
    }

    fun requestPermission() {
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
    }

    /** Avisa quando o Shizuku liga, desliga ou a permissão muda. Devolve a função que cancela. */
    fun listen(onChange: () -> Unit): () -> Unit {
        val received = Shizuku.OnBinderReceivedListener { onChange() }
        val dead = Shizuku.OnBinderDeadListener { onChange() }
        val result = Shizuku.OnRequestPermissionResultListener { _, _ -> onChange() }
        Shizuku.addBinderReceivedListenerSticky(received)
        Shizuku.addBinderDeadListener(dead)
        Shizuku.addRequestPermissionResultListener(result)
        return {
            Shizuku.removeBinderReceivedListener(received)
            Shizuku.removeBinderDeadListener(dead)
            Shizuku.removeRequestPermissionResultListener(result)
        }
    }

    /** O chamador deve passar só comandos que ele mesmo montou e validou. */
    suspend fun run(command: String): ShellResult = withContext(Dispatchers.IO) {
        check(status() == Status.READY) { "Shizuku não está pronto" }
        // newProcess é privado nas versões recentes da API; a reflexão é o caminho usado pela comunidade.
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java,
        ).apply { isAccessible = true }
        val process = method.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
        try {
            val out = process.inputStream.bufferedReader().readText()
            val err = process.errorStream.bufferedReader().readText()
            ShellResult(process.waitFor(), out, err)
        } finally {
            process.destroy()
        }
    }

    private companion object {
        const val REQUEST_CODE = 4242
    }
}
