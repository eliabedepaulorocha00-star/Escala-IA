package com.escalaia.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** Presets em JSON versionado. Todo valor importado é validado e limitado. */
object SettingsCodec {
    const val SCHEMA = 1
    private const val MAX_CHARS = 64 * 1024
    private val pretty = Json { prettyPrint = true }

    fun encode(s: AppSettings): String = pretty.encodeToString(JsonObject.serializer(), buildJsonObject {
        put("schema", SCHEMA)
        s.presetId?.let { put("presetId", it) }
        put("config", encodeConfig(s.config))
        put("appRules", buildJsonArray {
            s.appRules.forEach { r ->
                add(buildJsonObject {
                    put("package", r.packageName)
                    put("presetId", r.presetId)
                    put("thermalLimitC", r.thermalLimitC)
                    put("gameDownscale", r.gameDownscale)
                    put("gameFps", r.gameFps)
                })
            }
        })
        put("thermalProtection", s.thermalProtection)
        put("batterySaverMode", s.batterySaverMode)
        put("batteryThreshold", s.batteryThreshold)
        put("themeMode", s.themeMode.name)
        put("dynamicColor", s.dynamicColor)
        put("keepMetadata", s.keepMetadata)
        put("stripLocation", s.stripLocation)
    })

    fun decode(text: String): Result<AppSettings> = runCatching {
        require(text.length <= MAX_CHARS) { "Arquivo grande demais para um preset" }
        val o = Json.parseToJsonElement(text) as? JsonObject ?: error("O JSON precisa ser um objeto")
        val schema = o.int("schema") ?: error("Campo 'schema' ausente")
        require(schema in 1..SCHEMA) { "Versão de preset não suportada: $schema" }
        val d = AppSettings()
        AppSettings(
            config = decodeConfig(o["config"] as? JsonObject ?: error("Campo 'config' ausente")),
            presetId = Preset.byId(o.string("presetId"))?.id,
            appRules = (o["appRules"] as? JsonArray).orEmpty().take(200).mapNotNull { decodeRule(it as? JsonObject) },
            thermalProtection = o.bool("thermalProtection") ?: d.thermalProtection,
            batterySaverMode = o.bool("batterySaverMode") ?: d.batterySaverMode,
            batteryThreshold = (o.int("batteryThreshold") ?: d.batteryThreshold).coerceIn(5, 80),
            themeMode = ThemeMode.entries.firstOrNull { it.name == o.string("themeMode") } ?: d.themeMode,
            dynamicColor = o.bool("dynamicColor") ?: d.dynamicColor,
            keepMetadata = o.bool("keepMetadata") ?: d.keepMetadata,
            stripLocation = o.bool("stripLocation") ?: d.stripLocation,
        )
    }

    private fun encodeConfig(c: ScalingConfig) = buildJsonObject {
        put("internalScale", c.internalScale)
        put("outputScale", c.outputScale)
        put("aiIntensity", c.aiIntensity)
        put("sharpness", c.sharpness)
        put("denoise", c.denoise)
        put("deblock", c.deblock)
        put("brightness", c.brightness)
        put("contrast", c.contrast)
        put("saturation", c.saturation)
        put("temperature", c.temperature)
        put("vignette", c.vignette)
        put("fpsCap", c.fpsCap)
        put("thermalLimitC", c.thermalLimitC)
        put("backend", c.backend.name)
    }

    private fun decodeConfig(o: JsonObject): ScalingConfig {
        val d = ScalingConfig()
        fun f(key: String, fallback: Float) = o.float(key) ?: fallback
        return ScalingConfig(
            internalScale = f("internalScale", d.internalScale),
            outputScale = f("outputScale", d.outputScale),
            aiIntensity = f("aiIntensity", d.aiIntensity),
            sharpness = f("sharpness", d.sharpness),
            denoise = f("denoise", d.denoise),
            deblock = f("deblock", d.deblock),
            brightness = f("brightness", d.brightness),
            contrast = f("contrast", d.contrast),
            saturation = f("saturation", d.saturation),
            temperature = f("temperature", d.temperature),
            vignette = f("vignette", d.vignette),
            fpsCap = o.int("fpsCap") ?: d.fpsCap,
            thermalLimitC = f("thermalLimitC", d.thermalLimitC),
            backend = Backend.entries.firstOrNull { it.name == o.string("backend") } ?: d.backend,
        ).sanitized()
    }

    private fun decodeRule(o: JsonObject?): AppRule? {
        val pkg = o?.string("package")?.takeIf(GameModeCommands::isValidPackage) ?: return null
        val preset = Preset.byId(o.string("presetId")) ?: return null
        return AppRule(
            packageName = pkg,
            presetId = preset.id,
            thermalLimitC = (o.float("thermalLimitC") ?: 41f).coerceIn(35f, 46f),
            gameDownscale = (o.float("gameDownscale") ?: 1f).coerceIn(0.3f, 1f),
            gameFps = (o.int("gameFps") ?: 0).takeIf { it in ScalingConfig.FPS_OPTIONS } ?: 0,
        )
    }

    private fun JsonObject.primitive(key: String) = this[key] as? JsonPrimitive
    private fun JsonObject.float(key: String) = primitive(key)?.floatOrNull
    private fun JsonObject.int(key: String) = primitive(key)?.intOrNull
    private fun JsonObject.bool(key: String) = primitive(key)?.booleanOrNull
    private fun JsonObject.string(key: String) = primitive(key)?.contentOrNull
}
