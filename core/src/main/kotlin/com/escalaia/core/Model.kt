package com.escalaia.core

/** Acelerador pedido pelo usuário. NNAPI está obsoleta desde o Android 15; NPU passa pelo LiteRT. */
enum class Backend { AUTO, CPU, GPU, NPU }

/** Parâmetros de um processamento. Todas as escalas são relativas ao tamanho da imagem de origem. */
data class ScalingConfig(
    val internalScale: Float = 0.75f,
    val outputScale: Float = 2f,
    val aiIntensity: Float = 0.7f,
    val sharpness: Float = 0.4f,
    val denoise: Float = 0.2f,
    val deblock: Float = 0.2f,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val temperature: Float = 0f,
    val vignette: Float = 0f,
    val fpsCap: Int = 60,
    val thermalLimitC: Float = 41f,
    val backend: Backend = Backend.AUTO,
) {
    /** Garante limites válidos mesmo para JSON importado de terceiros. */
    fun sanitized() = copy(
        internalScale = internalScale.safe(0.25f, 1f, 0.75f),
        outputScale = outputScale.safe(1f, 4f, 2f),
        aiIntensity = aiIntensity.safe(0f, 1f, 0.7f),
        sharpness = sharpness.safe(0f, 1f, 0.4f),
        denoise = denoise.safe(0f, 1f, 0f),
        deblock = deblock.safe(0f, 1f, 0f),
        brightness = brightness.safe(-0.5f, 0.5f, 0f),
        contrast = contrast.safe(0.5f, 1.5f, 1f),
        saturation = saturation.safe(0f, 2f, 1f),
        temperature = temperature.safe(-1f, 1f, 0f),
        vignette = vignette.safe(0f, 1f, 0f),
        fpsCap = if (fpsCap in FPS_OPTIONS) fpsCap else 60,
        thermalLimitC = thermalLimitC.safe(35f, 46f, 41f),
    )

    companion object {
        /** 0 = sem limite. */
        val FPS_OPTIONS = listOf(0, 30, 45, 60, 90, 120)
    }
}

private fun Float.safe(min: Float, max: Float, fallback: Float) =
    if (isNaN() || isInfinite()) fallback else coerceIn(min, max)

enum class Preset(val id: String, val label: String, val config: ScalingConfig) {
    ULTRA_PERFORMANCE("ultra_performance", "Ultra Performance",
        ScalingConfig(internalScale = 0.5f, aiIntensity = 0.3f, sharpness = 0.5f, denoise = 0f, deblock = 0f, fpsCap = 120)),
    BALANCED("balanced", "Balanced", ScalingConfig()),
    PURE_QUALITY("pure_quality", "Pure Quality",
        ScalingConfig(internalScale = 1f, aiIntensity = 1f, sharpness = 0.3f, denoise = 0.25f, deblock = 0.3f, fpsCap = 60)),
    LOW_POWER("low_power", "Low Power",
        ScalingConfig(internalScale = 0.6f, aiIntensity = 0.25f, sharpness = 0.4f, denoise = 0f, fpsCap = 30)),
    NIGHT_LOW_HEAT("night_low_heat", "Night/Low-Heat",
        ScalingConfig(internalScale = 0.6f, aiIntensity = 0.35f, sharpness = 0.25f, temperature = 0.25f,
            brightness = -0.05f, fpsCap = 30, thermalLimitC = 38f));

    companion object {
        fun byId(id: String?) = entries.firstOrNull { it.id == id }
    }
}

/** Regra por aplicativo. */
data class AppRule(
    val packageName: String,
    val presetId: String,
    val thermalLimitC: Float = 41f,
    /** Fator para o Game Mode do Android (1.0 = não reduzir). */
    val gameDownscale: Float = 1f,
    val gameFps: Int = 0,
)

enum class ThemeMode { DARK, LIGHT, SYSTEM }

data class AppSettings(
    val config: ScalingConfig = Preset.BALANCED.config,
    /** null = o usuário ajustou algo manualmente. */
    val presetId: String? = Preset.BALANCED.id,
    val appRules: List<AppRule> = emptyList(),
    val thermalProtection: Boolean = true,
    val batterySaverMode: Boolean = true,
    val batteryThreshold: Int = 30,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val dynamicColor: Boolean = false,
    val keepMetadata: Boolean = true,
    val stripLocation: Boolean = true,
)
