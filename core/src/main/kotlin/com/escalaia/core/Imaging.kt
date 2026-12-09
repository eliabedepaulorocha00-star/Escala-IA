package com.escalaia.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Imagem ARGB de 8 bits (4 bytes por pixel), sem dependência do Android. */
class PixelImage(val width: Int, val height: Int, val pixels: IntArray = IntArray(width * height)) {
    init {
        require(width > 0 && height > 0 && pixels.size == width * height) { "Dimensões inválidas" }
    }

    operator fun get(x: Int, y: Int) = pixels[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)]
}

internal fun channel(p: Int, shift: Int) = ((p ushr shift) and 0xFF) / 255f
internal fun to8(v: Float) = (v * 255f).roundToInt().coerceIn(0, 255)
internal fun argb(a: Int, r: Float, g: Float, b: Float) = (a shl 24) or (to8(r) shl 16) or (to8(g) shl 8) or to8(b)

/** Reamostragem separável. Box (área) para reduzir, Catmull-Rom (bicúbica) para ampliar. */
object Resampler {
    fun resize(src: PixelImage, width: Int, height: Int): PixelImage {
        if (width == src.width && height == src.height) return src
        val ax = Axis(src.width, width)
        val ay = Axis(src.height, height)
        val out = PixelImage(width, height)
        // Cache circular das linhas já filtradas na horizontal: memória O(taps * largura).
        val rows = Array(ay.taps) { FloatArray(width * 4) }
        val rowId = IntArray(ay.taps) { -1 }

        for (y in 0 until height) {
            val acc = FloatArray(width * 4)
            for (t in 0 until ay.taps) {
                val w = ay.weights[y * ay.taps + t]
                if (w == 0f) continue
                val sy = (ay.first[y] + t).coerceIn(0, src.height - 1)
                val slot = sy % ay.taps
                if (rowId[slot] != sy) {
                    horizontal(src, sy, ax, rows[slot])
                    rowId[slot] = sy
                }
                val row = rows[slot]
                for (i in acc.indices) acc[i] += row[i] * w
            }
            for (x in 0 until width) {
                val i = x * 4
                out.pixels[y * width + x] = argb(to8(acc[i]), acc[i + 1], acc[i + 2], acc[i + 3])
            }
        }
        return out
    }

    private fun horizontal(src: PixelImage, y: Int, ax: Axis, dst: FloatArray) {
        val width = dst.size / 4
        for (x in 0 until width) {
            var a = 0f; var r = 0f; var g = 0f; var b = 0f
            for (t in 0 until ax.taps) {
                val w = ax.weights[x * ax.taps + t]
                if (w == 0f) continue
                val p = src[ax.first[x] + t, y]
                a += channel(p, 24) * w; r += channel(p, 16) * w
                g += channel(p, 8) * w; b += channel(p, 0) * w
            }
            dst[x * 4] = a; dst[x * 4 + 1] = r; dst[x * 4 + 2] = g; dst[x * 4 + 3] = b
        }
    }

    private class Axis(srcSize: Int, dstSize: Int) {
        private val scale = srcSize.toFloat() / dstSize
        private val shrinking = scale > 1f
        val taps = if (shrinking) ceil(scale).toInt() + 2 else 4
        val first = IntArray(dstSize)
        val weights = FloatArray(dstSize * taps)

        init {
            for (i in 0 until dstSize) {
                if (shrinking) {
                    // Peso = fração de cada pixel de origem coberta pelo pixel de destino.
                    val lo = i * scale
                    val hi = (i + 1) * scale
                    first[i] = floor(lo).toInt()
                    for (t in 0 until taps) {
                        val s = (first[i] + t).toFloat()
                        weights[i * taps + t] = max(0f, min(hi, s + 1f) - max(lo, s))
                    }
                } else {
                    val center = (i + 0.5f) * scale - 0.5f
                    first[i] = floor(center).toInt() - 1
                    for (t in 0 until taps) weights[i * taps + t] = catmullRom(abs(first[i] + t - center))
                }
                var sum = 0f
                for (t in 0 until taps) sum += weights[i * taps + t]
                for (t in 0 until taps) weights[i * taps + t] /= sum
            }
        }

        private fun catmullRom(x: Float) = when {
            x < 1f -> 1.5f * x * x * x - 2.5f * x * x + 1f
            x < 2f -> -0.5f * x * x * x + 2.5f * x * x - 4f * x + 2f
            else -> 0f
        }
    }
}

object Filters {
    /** Suaviza degraus pequenos nas bordas de blocos 8x8 (JPEG/MPEG). Bordas reais são preservadas. */
    fun deblock(src: PixelImage, strength: Float): PixelImage {
        if (strength <= 0f) return src
        val out = PixelImage(src.width, src.height, src.pixels.copyOf())
        val threshold = 0.02f + 0.08f * strength
        fun smooth(i: Int, j: Int) {
            val p = out.pixels[i]
            val q = out.pixels[j]
            val diff = maxOf(
                abs(channel(p, 16) - channel(q, 16)),
                abs(channel(p, 8) - channel(q, 8)),
                abs(channel(p, 0) - channel(q, 0)),
            )
            if (diff > threshold) return
            fun mix(a: Int, b: Int, s: Int) = channel(a, s) + (channel(b, s) - channel(a, s)) * 0.5f * strength
            out.pixels[i] = argb(p ushr 24, mix(p, q, 16), mix(p, q, 8), mix(p, q, 0))
            out.pixels[j] = argb(q ushr 24, mix(q, p, 16), mix(q, p, 8), mix(q, p, 0))
        }
        for (y in 0 until src.height) for (x in 8 until src.width step 8) smooth(y * src.width + x - 1, y * src.width + x)
        for (y in 8 until src.height step 8) for (x in 0 until src.width) smooth((y - 1) * src.width + x, y * src.width + x)
        return out
    }

    /** Bilateral 3x3: média apenas entre vizinhos de cor parecida. */
    fun denoise(src: PixelImage, strength: Float): PixelImage {
        if (strength <= 0f) return src
        val sigma = 0.03f + 0.17f * strength
        val out = PixelImage(src.width, src.height)
        for (y in 0 until src.height) for (x in 0 until src.width) {
            val c = src[x, y]
            val cr = channel(c, 16); val cg = channel(c, 8); val cb = channel(c, 0)
            var r = 0f; var g = 0f; var b = 0f; var total = 0f
            for (dy in -1..1) for (dx in -1..1) {
                val p = src[x + dx, y + dy]
                val pr = channel(p, 16); val pg = channel(p, 8); val pb = channel(p, 0)
                val d = (pr - cr) * (pr - cr) + (pg - cg) * (pg - cg) + (pb - cb) * (pb - cb)
                val w = exp(-d / (2f * sigma * sigma))
                r += pr * w; g += pg * w; b += pb * w; total += w
            }
            out.pixels[y * src.width + x] = argb(c ushr 24, r / total, g / total, b / total)
        }
        return out
    }

    /** Nitidez adaptativa ao contraste, versão simplificada do AMD FidelityFX CAS (sem upscaling). */
    fun cas(src: PixelImage, sharpness: Float): PixelImage {
        if (sharpness <= 0f) return src
        val peak = -1f / (8f - 3f * sharpness.coerceIn(0f, 1f))
        val out = PixelImage(src.width, src.height)
        for (y in 0 until src.height) for (x in 0 until src.width) {
            val e = src[x, y]
            val b = src[x, y - 1]; val d = src[x - 1, y]; val f = src[x + 1, y]; val h = src[x, y + 1]
            fun sharpen(s: Int): Float {
                val vb = channel(b, s); val vd = channel(d, s); val ve = channel(e, s)
                val vf = channel(f, s); val vh = channel(h, s)
                val mn = minOf(minOf(vb, vd, ve), vf, vh)
                val mx = maxOf(maxOf(vb, vd, ve), vf, vh)
                if (mx <= 0f) return ve
                // Menos reforço onde já há muito contraste: é o que limita os halos.
                val w = sqrt((min(mn, 1f - mx) / mx).coerceIn(0f, 1f)) * peak
                return ((vb + vd + vf + vh) * w + ve) / (1f + 4f * w)
            }
            out.pixels[y * src.width + x] = argb(e ushr 24, sharpen(16), sharpen(8), sharpen(0))
        }
        return out
    }

    /** Brilho, contraste, saturação, temperatura e vinheta em uma única passada. */
    fun color(src: PixelImage, c: ScalingConfig): PixelImage {
        if (c.brightness == 0f && c.contrast == 1f && c.saturation == 1f && c.temperature == 0f && c.vignette == 0f) return src
        val out = PixelImage(src.width, src.height)
        for (y in 0 until src.height) for (x in 0 until src.width) {
            val p = src[x, y]
            var r = channel(p, 16) * (1f + 0.12f * c.temperature)
            var g = channel(p, 8)
            var b = channel(p, 0) * (1f - 0.12f * c.temperature)
            val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
            fun adjust(v: Float) = (luma + (v - luma) * c.saturation - 0.5f) * c.contrast + 0.5f + c.brightness
            r = adjust(r); g = adjust(g); b = adjust(b)
            if (c.vignette > 0f) {
                val nx = (x + 0.5f) / src.width * 2f - 1f
                val ny = (y + 0.5f) / src.height * 2f - 1f
                val t = ((sqrt((nx * nx + ny * ny) / 2f) - 0.4f) / 0.6f).coerceIn(0f, 1f)
                val k = 1f - 0.6f * c.vignette * t * t * (3f - 2f * t)
                r *= k; g *= k; b *= k
            }
            out.pixels[y * src.width + x] = argb(p ushr 24, r, g, b)
        }
        return out
    }

    /** Mistura linear: t=0 devolve [a], t=1 devolve [b]. Mantém o alfa de [a]. */
    fun blend(a: PixelImage, b: PixelImage, t: Float): PixelImage {
        require(a.width == b.width && a.height == b.height)
        val out = PixelImage(a.width, a.height)
        for (i in out.pixels.indices) {
            val p = a.pixels[i]
            val q = b.pixels[i]
            fun mix(s: Int) = channel(p, s) + (channel(q, s) - channel(p, s)) * t
            out.pixels[i] = argb(p ushr 24, mix(16), mix(8), mix(0))
        }
        return out
    }
}
