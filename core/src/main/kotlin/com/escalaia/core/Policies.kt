package com.escalaia.core

data class DeviceState(
    /** Temperatura da BATERIA. O Android não expõe a temperatura do SoC a apps comuns. */
    val batteryTempC: Float? = null,
    /** PowerManager.THERMAL_STATUS_*: 0 (nenhum) a 6 (desligamento). */
    val thermalStatus: Int = 0,
    val batteryPercent: Int = 100,
    val charging: Boolean = true,
    val systemPowerSave: Boolean = false,
)

enum class ThermalLevel { NORMAL, WARM, HOT, CRITICAL }

/**
 * Sobe de nível na hora; desce um nível por vez, só depois de [cooldownMs] mais frio.
 * Isso evita que a qualidade fique oscilando em torno do limite.
 */
class ThermalGovernor(private val cooldownMs: Long = 30_000) {
    var level = ThermalLevel.NORMAL
        private set
    private var coolerSince: Long? = null

    fun update(state: DeviceState, limitC: Float, nowMs: Long): ThermalLevel {
        val temp = state.batteryTempC
        // Para descer, a temperatura precisa estar 1 °C abaixo do limiar de subida.
        val rising = maxOf(fromTemp(temp, limitC), fromStatus(state.thermalStatus))
        val falling = maxOf(fromTemp(temp?.plus(1f), limitC), fromStatus(state.thermalStatus))
        when {
            rising > level -> { level = rising; coolerSince = null }
            falling < level -> {
                val since = coolerSince ?: nowMs.also { coolerSince = it }
                if (nowMs - since >= cooldownMs) {
                    level = ThermalLevel.entries[level.ordinal - 1]
                    coolerSince = nowMs
                }
            }
            else -> coolerSince = null
        }
        return level
    }

    private fun fromTemp(t: Float?, limit: Float) = when {
        t == null -> ThermalLevel.NORMAL
        t >= limit + 3f -> ThermalLevel.CRITICAL
        t >= limit -> ThermalLevel.HOT
        t >= limit - 2f -> ThermalLevel.WARM
        else -> ThermalLevel.NORMAL
    }

    private fun fromStatus(s: Int) = when {
        s >= 4 -> ThermalLevel.CRITICAL
        s == 3 -> ThermalLevel.HOT
        s == 2 -> ThermalLevel.WARM
        else -> ThermalLevel.NORMAL
    }
}

data class EffectiveConfig(val config: ScalingConfig, val reasons: List<String> = emptyList())

/**
 * Único ponto que decide o que realmente será executado:
 * escolha do usuário -> regra do app -> bateria -> temperatura.
 * Políticas automáticas só REDUZEM carga, nunca aumentam.
 */
object ConfigResolver {
    fun resolve(
        settings: AppSettings,
        state: DeviceState,
        thermal: ThermalLevel,
        foregroundPackage: String? = null,
    ): EffectiveConfig {
        val reasons = mutableListOf<String>()
        var c = settings.config

        settings.appRules.firstOrNull { it.packageName == foregroundPackage }?.let { rule ->
            Preset.byId(rule.presetId)?.let { preset ->
                c = preset.config.copy(thermalLimitC = rule.thermalLimitC, backend = c.backend)
                reasons += "Regra do app: ${preset.label}"
            }
        }

        val lowBattery = state.batteryPercent <= settings.batteryThreshold || state.systemPowerSave
        if (settings.batterySaverMode && !state.charging && lowBattery) {
            c = c.limit(ai = 0.35f, internal = 0.67f, fps = if (state.batteryPercent <= 15) 30 else 45)
            reasons += "Economia de bateria"
        }

        if (settings.thermalProtection) {
            when (thermal) {
                ThermalLevel.NORMAL -> Unit
                ThermalLevel.WARM -> {
                    c = c.limit(ai = c.aiIntensity * 0.75f, fps = 60)
                    reasons += "Aquecendo: IA reduzida"
                }
                ThermalLevel.HOT -> {
                    c = c.limit(ai = c.aiIntensity * 0.4f, internal = c.internalScale * 0.85f, output = 2f, fps = 45)
                    reasons += "Quente: IA e resolução reduzidas"
                }
                ThermalLevel.CRITICAL -> {
                    c = c.limit(ai = 0f, internal = c.internalScale * 0.7f, output = 1.5f, fps = 30)
                    reasons += "Crítico: IA desligada"
                }
            }
        }
        return EffectiveConfig(c.sanitized(), reasons)
    }

    private fun ScalingConfig.limit(
        ai: Float = aiIntensity,
        internal: Float = internalScale,
        output: Float = outputScale,
        fps: Int = fpsCap,
    ) = copy(
        aiIntensity = minOf(aiIntensity, ai),
        internalScale = minOf(internalScale, internal),
        outputScale = minOf(outputScale, output),
        fpsCap = if (fpsCap == 0) fps else minOf(fpsCap, fps),
    )
}
