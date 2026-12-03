package com.ultracam.app.look

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Всё, что влияет на содержимое 3D-LUT. При смене любого поля LUT пересобирается. */
data class LutSpec(
    val mono: Float = 0f,
    val monoMix: V3 = V3(0.30f, 0.59f, 0.11f),
    val gamma: Float = 1f,
    val contrast: Float = 0f,
    val blackLift: Float = 0f,
    val whiteLevel: Float = 1f,
    val gain: V3 = V3.ONE,
    val shadowTint: V3 = V3.ZERO,
    val highTint: V3 = V3.ZERO,
    val saturation: Float = 1f,
    val hue: Float = 0f,
    val wbK: Float = 6500f,
    val amount: Float = 1f
)

object LutBuilder {
    const val N = 32

    private fun clamp01(x: Float): Float = if (x < 0f) 0f else if (x > 1f) 1f else x

    private fun blackbody(kelvin: Float): V3 {
        val t = kelvin.coerceIn(1500f, 15000f) / 100f
        val r = if (t <= 66f) 255f
        else 329.698727446f * (t - 60f).toDouble().pow(-0.1332047592).toFloat()
        val g = if (t <= 66f) 99.4708025861f * ln(t.toDouble()).toFloat() - 161.1195681661f
        else 288.1221695283f * (t - 60f).toDouble().pow(-0.0755148492).toFloat()
        val b = if (t >= 66f) 255f
        else if (t <= 19f) 0f
        else 138.5177312231f * ln((t - 10f).toDouble()).toFloat() - 305.0447927307f
        return V3(clamp01(r / 255f), clamp01(g / 255f), clamp01(b / 255f))
    }

    /** Множители каналов для «настройки WB» в Кельвинах: низкие K -> холоднее, высокие -> теплее. */
    fun wbGain(k: Float): V3 {
        if (abs(k - 6500f) < 1f) return V3.ONE
        val ref = blackbody(6500f)
        val c = blackbody(k)
        var gr = (ref.r / max(c.r, 0.05f)).toDouble().pow(0.8).toFloat()
        var gg = (ref.g / max(c.g, 0.05f)).toDouble().pow(0.8).toFloat()
        var gb = (ref.b / max(c.b, 0.05f)).toDouble().pow(0.8).toFloat()
        val l = 0.2126f * gr + 0.7152f * gg + 0.0722f * gb
        gr /= l; gg /= l; gb /= l
        return V3(gr, gg, gb)
    }

    private fun scurve(x: Float): Float = x * x * (3f - 2f * x)

    fun map(s: LutSpec, r0: Float, g0: Float, b0: Float, out: FloatArray) {
        mapWith(s, wbGain(s.wbK), r0, g0, b0, out)
    }

    private fun mapWith(s: LutSpec, wb: V3, r0: Float, g0: Float, b0: Float, out: FloatArray) {
        var r = clamp01(r0 * s.gain.r * wb.r)
        var g = clamp01(g0 * s.gain.g * wb.g)
        var b = clamp01(b0 * s.gain.b * wb.b)

        // насыщенность
        var l = 0.2126f * r + 0.7152f * g + 0.0722f * b
        r = l + (r - l) * s.saturation
        g = l + (g - l) * s.saturation
        b = l + (b - l) * s.saturation

        // поворот оттенка (YIQ)
        if (s.hue != 0f) {
            val th = Math.toRadians(s.hue.toDouble())
            val cs = cos(th).toFloat()
            val sn = sin(th).toFloat()
            val y = 0.299f * r + 0.587f * g + 0.114f * b
            val i = 0.596f * r - 0.274f * g - 0.322f * b
            val q = 0.211f * r - 0.523f * g + 0.312f * b
            val i2 = i * cs - q * sn
            val q2 = i * sn + q * cs
            r = y + 0.956f * i2 + 0.621f * q2
            g = y - 0.272f * i2 - 0.647f * q2
            b = y - 1.106f * i2 + 1.703f * q2
        }
        r = clamp01(r); g = clamp01(g); b = clamp01(b)

        // гамма
        if (s.gamma != 1f) {
            val ig = 1.0 / s.gamma.toDouble()
            r = r.toDouble().pow(ig).toFloat()
            g = g.toDouble().pow(ig).toFloat()
            b = b.toDouble().pow(ig).toFloat()
        }

        // контраст (S-кривая / сплющивание)
        val k = s.contrast.coerceIn(-1f, 1.6f)
        if (k > 0f) {
            val k1 = min(k, 1f)
            r += (scurve(r) - r) * k1; g += (scurve(g) - g) * k1; b += (scurve(b) - b) * k1
            if (k > 1f) {
                val k2 = k - 1f
                r += (scurve(r) - r) * k2; g += (scurve(g) - g) * k2; b += (scurve(b) - b) * k2
            }
        } else if (k < 0f) {
            val f = 1f + k * 0.8f
            r = 0.5f + (r - 0.5f) * f; g = 0.5f + (g - 0.5f) * f; b = 0.5f + (b - 0.5f) * f
        }

        // подъём / провал чёрного и уровень белого
        val lift = s.blackLift
        val white = s.whiteLevel
        if (lift >= 0f) {
            r = lift + r * (white - lift); g = lift + g * (white - lift); b = lift + b * (white - lift)
        } else {
            val a = -lift
            val inv = 1f / (1f - a)
            r = max(0f, (r - a) * inv) * white
            g = max(0f, (g - a) * inv) * white
            b = max(0f, (b - a) * inv) * white
        }

        // сплит-тонирование
        l = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val sh = (1f - l) * (1f - l)
        val hi = l * l
        r += s.shadowTint.r * sh + s.highTint.r * hi
        g += s.shadowTint.g * sh + s.highTint.g * hi
        b += s.shadowTint.b * sh + s.highTint.b * hi

        // чёрно-белое
        if (s.mono > 0f) {
            val m = r * s.monoMix.r + g * s.monoMix.g + b * s.monoMix.b
            r += (m - r) * s.mono; g += (m - g) * s.mono; b += (m - b) * s.mono
        }

        // сила профиля (смешивание с исходным цветом)
        val am = s.amount
        if (abs(am - 1f) > 0.001f) {
            r = r0 + (r - r0) * am; g = g0 + (g - g0) * am; b = b0 + (b - b0) * am
        }
        out[0] = clamp01(r); out[1] = clamp01(g); out[2] = clamp01(b)
    }

    fun build(s: LutSpec): ByteBuffer {
        val buf = ByteBuffer.allocateDirect(N * N * N * 4).order(ByteOrder.nativeOrder())
        val tmp = FloatArray(3)
        val inv = 1f / (N - 1)
        val wb = wbGain(s.wbK)
        for (z in 0 until N) {
            for (y in 0 until N) {
                for (x in 0 until N) {
                    mapWith(s, wb, x * inv, y * inv, z * inv, tmp)
                    buf.put((clamp01(tmp[0]) * 255f + 0.5f).toInt().toByte())
                    buf.put((clamp01(tmp[1]) * 255f + 0.5f).toInt().toByte())
                    buf.put((clamp01(tmp[2]) * 255f + 0.5f).toInt().toByte())
                    buf.put(255.toByte())
                }
            }
        }
        buf.position(0)
        return buf
    }

    private fun argb(c: FloatArray): Int {
        val r = (clamp01(c[0]) * 255f + 0.5f).toInt()
        val g = (clamp01(c[1]) * 255f + 0.5f).toInt()
        val b = (clamp01(c[2]) * 255f + 0.5f).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** Три цвета (тень / середина / свет) для превью-карточки профиля. */
    fun swatch(p: LookProfile): IntArray {
        val s = LutSpec(
            mono = p.mono, monoMix = p.monoMix, gamma = p.gamma, contrast = p.contrast,
            blackLift = p.blackLift, whiteLevel = p.whiteLevel, gain = p.gain,
            shadowTint = p.shadowTint, highTint = p.highTint, saturation = p.saturation, hue = p.hue
        )
        val t = FloatArray(3)
        map(s, 0.10f, 0.12f, 0.17f, t); val c0 = argb(t)
        map(s, 0.62f, 0.48f, 0.40f, t); val c1 = argb(t)
        map(s, 0.96f, 0.92f, 0.80f, t); val c2 = argb(t)
        return intArrayOf(c0, c1, c2)
    }
}

/** Неизменяемый снимок всех параметров кадра; UI-поток создаёт, GL-поток читает. */
class RenderParams(
    val aspect: Float = 0f,
    val lowRes: Int = 0,
    val sharpen: Float = 0f,
    val jpegBlocks: Float = 0f,
    val posterize: Float = 0f,
    val lut: LutSpec = LutSpec(),
    val ev: Float = 0f,
    val lightKeep: Float = 0f,
    val vignette: Float = 0f,
    val distortion: Float = 0f,
    val chroma: Float = 0f,
    val edgeBlur: Float = 0f,
    val soft: Float = 0f,
    val softRadial: Float = 0f,
    val softCx: Float = 0.5f,
    val softCy: Float = 0.5f,
    val thr: Float = 0.82f,
    val knee: Float = 0.12f,
    val glowBoost: Float = 1f,
    val bloom: Float = 0f,
    val bloomSize: Float = 0.5f,
    val bloomAspect: Float = 1f,
    val bloomTint: V3 = V3.ONE,
    val halation: Float = 0f,
    val halationTint: V3 = V3(1.0f, 0.32f, 0.10f),
    val streakH: Float = 0f,
    val streakHLen: Float = 0.5f,
    val streakHTint: V3 = V3(0.55f, 0.75f, 1.0f),
    val smearV: Float = 0f,
    val smearLen: Float = 1f,
    val smearTint: V3 = V3(1.0f, 0.96f, 0.92f),
    val stars: Float = 0f,
    val starRays: Int = 6,
    val starLen: Float = 0.4f,
    val starTint: V3 = V3.ONE,
    val starAngle: Float = 0f,
    val haze: Float = 0f,
    val hazeColor: V3 = V3(0.78f, 0.82f, 0.88f),
    val flash: Float = 0f,
    val grain: Float = 0f,
    val grainSize: Float = 1.5f,
    val grainChroma: Float = 0.3f,
    val grainFps: Float = 0f,
    val noise: Float = 0f,
    val lumaBlur: Float = 0f,
    val chromaBlur: Float = 0f,
    val chromaShift: Float = 0f,
    val scan: Float = 0f,
    val jitter: Float = 0f,
    val tracking: Float = 0f,
    val headSwitch: Float = 0f,
    val dropouts: Float = 0f,
    val staticNoise: Float = 0f,
    val flicker: Float = 0f,
    val weave: Float = 0f,
    val dust: Float = 0f,
    val shutterSmear: Float = 0f,
    val overlay: OverlayStyle = OverlayStyle.NONE,
    val overlayOn: Boolean = true
) {
    val analog: Boolean
        get() = lumaBlur > 0.01f || chromaBlur > 0.01f || abs(chromaShift) > 0.01f ||
                jitter > 0.01f || tracking > 0.01f || headSwitch > 0.01f ||
                dropouts > 0.01f || staticNoise > 0.001f || scan > 0.01f

    companion object {
        val DEFAULT = RenderParams()
    }
}

/** Склеивает профиль, модули и ручные настройки в одну структуру параметров кадра. */
object ParamBuilder {

    fun build(
        p: LookProfile,
        m: ModuleState,
        s: ManualState,
        hwEvApplied: Float,
        overlayOn: Boolean
    ): RenderParams {
        val a = s.amount.coerceIn(0f, 1.5f)
        val isoF = sqrt(max(s.iso, 25f) / max(p.baseIso, 25f)).coerceIn(0.3f, 4f)

        val ana = m[Mod.ANAMORPHIC]
        val vhs = m[Mod.VHS]
        val dustM = m[Mod.DUST]
        val lofi = m[Mod.LOFI]

        val lowRes: Int = if (lofi > 0f) {
            val target = (1400f + (380f - 1400f) * lofi).toInt()
            if (p.lowRes > 0) min(p.lowRes, target) else target
        } else p.lowRes

        val ev = p.baseEv + (s.ev - hwEvApplied)
        val keep = max(p.lightKeep, if (s.ev < -0.05f) 0.55f else 0f)

        val grainAmp = (p.grain * a + m[Mod.GRAIN] * 0.09f) * isoF
        val noiseAmp = (p.noise * a + m[Mod.NOISE] * 0.07f) * isoF.toDouble().pow(1.2).toFloat()

        val lut = LutSpec(
            mono = p.mono, monoMix = p.monoMix, gamma = p.gamma,
            contrast = p.contrast + s.contrast,
            blackLift = p.blackLift - s.blacks,
            whiteLevel = p.whiteLevel, gain = p.gain,
            shadowTint = p.shadowTint, highTint = p.highTint,
            saturation = p.saturation, hue = p.hue, wbK = s.wbK, amount = a
        )

        return RenderParams(
            aspect = p.aspect,
            lowRes = lowRes,
            sharpen = p.sharpen * a + 0.5f * lofi,
            jpegBlocks = p.jpegBlocks * a + 0.8f * lofi,
            posterize = p.posterize * a + 0.25f * lofi,
            lut = lut,
            ev = ev,
            lightKeep = keep,
            vignette = p.vignette * a + m[Mod.VIGNETTE] * 0.7f,
            distortion = p.distortion * a,
            chroma = p.chroma * a + m[Mod.CHROMA],
            edgeBlur = p.edgeBlur * a,
            soft = p.soft * a + s.soft,
            softRadial = s.softRadial,
            softCx = s.softCx,
            softCy = s.softCy,
            thr = p.thr,
            knee = p.knee,
            glowBoost = p.glowBoost,
            bloom = p.bloom * a + m[Mod.BLOOM],
            bloomSize = if (p.bloom > 0f) p.bloomSize else 0.55f,
            bloomAspect = max(p.bloomAspect, 1f + 1.4f * ana),
            bloomTint = p.bloomTint,
            halation = p.halation * a + m[Mod.HALATION],
            halationTint = p.halationTint,
            streakH = p.streakH * a + ana,
            streakHLen = if (p.streakH > 0f) p.streakHLen else 0.7f,
            streakHTint = if (p.streakH > 0f) p.streakHTint else V3(0.5f, 0.72f, 1.0f),
            smearV = p.smearV * a + m[Mod.SMEAR],
            smearLen = if (p.smearV > 0f) p.smearLen else 1f,
            smearTint = p.smearTint,
            stars = p.stars * a + m[Mod.STARS],
            starRays = if (p.starRays > 0) p.starRays else 6,
            starLen = if (p.starRays > 0) p.starLen else 0.45f,
            starTint = p.starTint,
            starAngle = p.starAngle,
            haze = p.haze * a + m[Mod.HAZE] * 0.8f,
            hazeColor = p.hazeColor,
            flash = p.flash * a + m[Mod.FLASH],
            grain = grainAmp,
            grainSize = if (p.grain > 0f) p.grainSize else 1.6f,
            grainChroma = if (p.mono > 0.5f) 0f else p.grainChroma,
            grainFps = p.grainFps,
            noise = noiseAmp,
            lumaBlur = p.lumaBlur * a + 1.1f * vhs,
            chromaBlur = p.chromaBlur * a + 2.8f * vhs,
            chromaShift = p.chromaShift * a + 3.0f * vhs,
            scan = p.scan * a + m[Mod.SCAN] * 0.6f,
            jitter = p.jitter * a + 0.5f * vhs,
            tracking = p.tracking * a + 0.5f * vhs,
            headSwitch = p.headSwitch * a + 0.6f * vhs,
            dropouts = p.dropouts * a + 0.4f * vhs,
            staticNoise = p.staticNoise * a + 0.035f * vhs,
            flicker = p.flicker * a + 0.4f * dustM,
            weave = p.weave * a + 0.5f * dustM,
            dust = p.dust * a + dustM,
            shutterSmear = s.shutterSmear.coerceIn(0f, 1f),
            overlay = p.overlay,
            overlayOn = overlayOn
        )
    }
}
