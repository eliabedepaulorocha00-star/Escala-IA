package com.escalaia.app.system

import android.content.Context
import com.escalaia.core.AppRule
import com.escalaia.core.GameModeCommands

/**
 * Aplica e desfaz o Game Mode de um jogo via Shizuku. Guarda a configuração original na primeira
 * aplicação, para "Restaurar" devolver o que o aparelho tinha antes, não só apagar.
 */
class GameModeController(context: Context, private val shell: ShizukuShell) {
    private val backups = context.getSharedPreferences("game_backup", Context.MODE_PRIVATE)

    suspend fun apply(rule: AppRule): Result<String> = runCatching {
        val pkg = rule.packageName
        require(GameModeCommands.isValidPackage(pkg)) { "Nome de pacote inválido" }
        val commands = GameModeCommands.apply(pkg, rule.gameDownscale, rule.gameFps)
        if (!backups.contains(pkg)) {
            val current = shell.run("device_config get game_overlay $pkg").out.trim()
            backups.edit().putString(pkg, current).apply()
        }
        commands.forEach { run(it) }
        "Aplicado. Feche e abra o jogo para valer."
    }

    suspend fun restore(pkg: String): Result<String> = runCatching {
        require(GameModeCommands.isValidPackage(pkg)) { "Nome de pacote inválido" }
        val original = backups.getString(pkg, null)
        if (original.isNullOrBlank() || original == "null") {
            GameModeCommands.reset(pkg).forEach { run(it) }
        } else {
            run("device_config put game_overlay $pkg $original")
            run("cmd game mode standard $pkg")
        }
        backups.edit().remove(pkg).apply()
        "Restaurado. Feche e abra o jogo para valer."
    }

    private suspend fun run(command: String) {
        val result = shell.run(command)
        check(result.code == 0) { result.err.ifBlank { result.out }.trim().ifBlank { "Comando falhou (${result.code})" } }
    }
}
