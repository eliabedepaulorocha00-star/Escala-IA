package com.escalaia.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CoreTest {
    private fun solid(w: Int, h: Int, color: Int) = PixelImage(w, h, IntArray(w * h) { color })
    private val gray = 0xFF808080.toInt()

    /** Modelo falso (vizinho mais próximo): torna a saída em blocos verificável pixel a pixel. */
    private class Nearest(override val inputSize: Int, override val scale: Int) : TileModel {
        override val label = "nearest"
        var calls = 0
        override fun run(input: FloatArray): FloatArray {
            calls++
            val m = inputSize * scale
            return FloatArray(m * m * 3) { i ->
                val c = i % 3
                val x = (i / 3) % m
                val y = (i / 3) / m
                input[((y / scale) * inputSize + x / scale) * 3 + c]
            }
        }
    }

    @Test fun resizeKeepsFlatColor() {
        for ((w, h) in listOf(7 to 5, 40 to 33, 16 to 16)) {
            val out = Resampler.resize(solid(16, 16, gray), w, h)
            assertEquals(w, out.width)
            assertTrue(out.pixels.all { it == gray })
        }
    }

    @Test fun areaDownscaleAverages() {
        val img = PixelImage(2, 2, intArrayOf(0xFF000000.toInt(), -1, -1, 0xFF000000.toInt()))
        val v = Resampler.resize(img, 1, 1).pixels[0] and 0xFF
        assertTrue("valor $v", v in 127..128)
    }

    @Test fun tilingHasNoSeams() {
        val src = Benchmark.scene(100)
        val model = Nearest(inputSize = 48, scale = 2)
        val out = TiledUpscaler(model, overlap = 8).upscale(src)
        assertEquals(200, out.width)
        for (y in 0 until 200) for (x in 0 until 200) assertEquals(src[x / 2, y / 2], out[x, y])
        assertEquals(16, model.calls)
    }

    @Test fun neutralFiltersAreIdentity() {
        val src = Benchmark.scene(64)
        assertArrayEquals(src.pixels, Filters.cas(src, 0f).pixels)
        assertArrayEquals(src.pixels, Filters.color(src, ScalingConfig()).pixels)
        assertArrayEquals(solid(9, 9, gray).pixels, Filters.cas(solid(9, 9, gray), 1f).pixels)
        assertArrayEquals(solid(9, 9, gray).pixels, Filters.denoise(solid(9, 9, gray), 1f).pixels)
    }

    @Test fun casIncreasesEdgeContrast() {
        val img = PixelImage(8, 8, IntArray(64) { if (it % 8 < 4) 0xFF606060.toInt() else 0xFFA0A0A0.toInt() })
        val out = Filters.cas(img, 1f)
        assertTrue((out[4, 4] and 0xFF) - (out[3, 4] and 0xFF) > 0x40)
    }

    @Test fun deblockSmoothsSmallStepButKeepsRealEdge() {
        fun step(a: Int, b: Int) = PixelImage(16, 1, IntArray(16) { val v = if (it < 8) a else b; -0x1000000 or v * 0x010101 })
        val soft = Filters.deblock(step(100, 110), 1f)
        assertTrue(abs((soft[8, 0] and 0xFF) - (soft[7, 0] and 0xFF)) < 10)
        val hard = step(20, 220)
        assertArrayEquals(hard.pixels, Filters.deblock(hard, 1f).pixels)
    }

    @Test fun pipelineProducesTargetSizeWithAndWithoutModel() {
        val src = Benchmark.scene(64)
        val noModel = ProcessingPipeline(null).process(src, ScalingConfig(outputScale = 3f))
        assertEquals(192, noModel.image.width)
        assertFalse(noModel.usedAi)
        assertTrue(noModel.note!!.contains("bicúbica"))
        val withModel = ProcessingPipeline(TiledUpscaler(Nearest(48, 2))).process(src, ScalingConfig())
        assertEquals(128, withModel.image.height)
        assertTrue(withModel.usedAi)
    }

    @Test(expected = IllegalArgumentException::class)
    fun pipelineRefusesHugeOutput() {
        ProcessingPipeline(null, maxOutputPixels = 1000).process(solid(64, 64, gray), ScalingConfig())
    }

    @Test fun thermalGovernorRisesFastAndFallsSlowly() {
        val g = ThermalGovernor(cooldownMs = 1000)
        fun at(temp: Float, t: Long) = g.update(DeviceState(batteryTempC = temp), 41f, t)
        assertEquals(ThermalLevel.HOT, at(42f, 0))
        assertEquals(ThermalLevel.HOT, at(35f, 100))
        assertEquals(ThermalLevel.WARM, at(35f, 1200))
        assertEquals(ThermalLevel.NORMAL, at(35f, 2300))
        assertEquals(ThermalLevel.CRITICAL, g.update(DeviceState(thermalStatus = 4), 41f, 2400))
    }

    @Test fun thermalGovernorHasHysteresis() {
        val g = ThermalGovernor(cooldownMs = 0)
        assertEquals(ThermalLevel.HOT, g.update(DeviceState(batteryTempC = 41f), 41f, 0))
        assertEquals(ThermalLevel.HOT, g.update(DeviceState(batteryTempC = 40.5f), 41f, 10))
        assertEquals(ThermalLevel.WARM, g.update(DeviceState(batteryTempC = 39.9f), 41f, 20))
    }

    @Test fun automaticPoliciesOnlyReduceLoad() {
        val s = AppSettings(config = Preset.PURE_QUALITY.config)
        val state = DeviceState(batteryPercent = 10, charging = false)
        for (level in ThermalLevel.entries) {
            val e = ConfigResolver.resolve(s, state, level).config
            assertTrue(e.aiIntensity <= s.config.aiIntensity)
            assertTrue(e.internalScale <= s.config.internalScale)
            assertTrue(e.outputScale <= s.config.outputScale)
            assertTrue(e.fpsCap <= 30)
        }
        assertEquals(0f, ConfigResolver.resolve(s, state, ThermalLevel.CRITICAL).config.aiIntensity)
        assertEquals(s.config, ConfigResolver.resolve(s, DeviceState(), ThermalLevel.NORMAL).config)
    }

    @Test fun appRuleOverridesUserChoice() {
        val s = AppSettings(appRules = listOf(AppRule("com.example.game", Preset.LOW_POWER.id)))
        val e = ConfigResolver.resolve(s, DeviceState(), ThermalLevel.NORMAL, "com.example.game")
        assertEquals(Preset.LOW_POWER.config.fpsCap, e.config.fpsCap)
        assertEquals(1, e.reasons.size)
    }

    @Test fun settingsRoundTrip() {
        val s = AppSettings(
            config = Preset.NIGHT_LOW_HEAT.config, presetId = Preset.NIGHT_LOW_HEAT.id,
            appRules = listOf(AppRule("com.example.game", "balanced", 39f, 0.7f, 60)),
            themeMode = ThemeMode.LIGHT, dynamicColor = true,
        )
        assertEquals(s, SettingsCodec.decode(SettingsCodec.encode(s)).getOrThrow())
    }

    @Test fun importIsDefensive() {
        assertTrue(SettingsCodec.decode("lixo").isFailure)
        assertTrue(SettingsCodec.decode("[]").isFailure)
        assertTrue(SettingsCodec.decode("""{"schema":99,"config":{}}""").isFailure)
        val s = SettingsCodec.decode(
            """{"schema":1,"config":{"outputScale":999,"fpsCap":7,"aiIntensity":"NaN"},
               "appRules":[{"package":"a.b; rm -rf /","presetId":"balanced"}]}"""
        ).getOrThrow()
        assertEquals(4f, s.config.outputScale)
        assertEquals(60, s.config.fpsCap)
        assertFalse(s.config.aiIntensity.isNaN())
        assertTrue(s.appRules.isEmpty())
    }

    @Test fun gameCommandsRejectInjection() {
        assertEquals(
            "device_config put game_overlay com.example.game mode=2,downscaleFactor=0.70,fps=60",
            GameModeCommands.apply("com.example.game", 0.7f, 60).first(),
        )
        for (bad in listOf("a.b;reboot", "a.b && x", "\$(id).a", "semponto", "")) {
            assertTrue(runCatching { GameModeCommands.apply(bad, 0.7f, 60) }.isFailure)
        }
    }

    @Test fun statsAndPacer() {
        val s = Stats.of(listOf(10.0, 30.0, 20.0))
        assertEquals(20.0, s.median, 0.0)
        assertEquals(30.0, s.p95, 0.0)
        assertEquals(50.0, s.equivalentFps, 0.001)
        val pacer = FramePacer(50)
        assertEquals(0L, pacer.delayNanos(1_000_000_000))
        assertEquals(15_000_000L, pacer.delayNanos(1_005_000_000))
        assertEquals(0L, pacer.delayNanos(2_000_000_000))
    }

    @Test fun batchQueueIsolatesFailures() = runBlocking {
        val q = BatchQueue<Int> { n, progress -> progress(0.5f); if (n == 2) error("falhou") }
        q.add(listOf(1, 2, 3, 4))
        q.cancel(q.items.value.last().id)
        q.run()
        assertEquals(
            listOf(JobStatus.DONE, JobStatus.FAILED, JobStatus.DONE, JobStatus.CANCELLED),
            q.items.value.map { it.status },
        )
    }
}
