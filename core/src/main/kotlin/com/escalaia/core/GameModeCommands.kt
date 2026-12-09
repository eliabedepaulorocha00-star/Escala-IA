package com.escalaia.core

import java.util.Locale

/**
 * Comandos de "Game Mode interventions" (Android 13+). Exigem ADB, Shizuku ou equivalente.
 * Só valem para apps classificados como jogo, que não tenham optado por sair, e o jogo precisa
 * ser reiniciado. O sistema amplia a imagem sozinho: NÃO há reconstrução por IA nesse caminho.
 */
object GameModeCommands {
    private val packageRegex = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

    /** A validação impede injeção de shell através do nome do pacote. */
    fun isValidPackage(name: String) = name.length <= 223 && packageRegex.matches(name)

    fun apply(packageName: String, downscale: Float, fps: Int): List<String> {
        require(isValidPackage(packageName)) { "Nome de pacote inválido" }
        require(downscale in 0.3f..1f) { "Fator fora de 0.3..1.0" }
        require(fps in ScalingConfig.FPS_OPTIONS) { "FPS não suportado" }
        val params = buildList {
            add("mode=2")
            if (downscale < 1f) add("downscaleFactor=" + String.format(Locale.US, "%.2f", downscale))
            if (fps > 0) add("fps=$fps")
        }
        if (params.size == 1) return reset(packageName)
        return listOf(
            "device_config put game_overlay $packageName ${params.joinToString(",")}",
            "cmd game mode performance $packageName",
        )
    }

    fun reset(packageName: String): List<String> {
        require(isValidPackage(packageName)) { "Nome de pacote inválido" }
        return listOf(
            "device_config delete game_overlay $packageName",
            "cmd game mode standard $packageName",
        )
    }
}
