package com.ultracam.app.gl

import android.graphics.Bitmap
import android.graphics.Matrix
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLES30
import android.util.Log
import com.ultracam.app.look.LutBuilder
import com.ultracam.app.look.LutSpec
import com.ultracam.app.look.RenderParams
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Многопроходный GPU-конвейер:
 * приём кадра -> смаз движения -> виртуальное разрешение -> свечения (bloom / halation / анаморфные полосы /
 * CCD smear / звёзды) -> композит с 3D-LUT -> аналог/плёнка/зерно -> оверлей даты.
 */
class Pipeline {
    var onShaderError: ((String) -> Unit)? = null

    /** Во сколько раз буферы свечений меньше кадра (2 = полуразмер, 4 = экономный режим). */
    var glowDiv = 2
    var maxStarLines = 4

    private val progs = HashMap<String, Program?>()
    private var quad: Quad? = null
    private var ingestQuad: Quad? = null
    private var flipQuad: Quad? = null
    private var screenQuad: Quad? = null
    private var dummyTex = 0
    private var lutTex = 0
    private var lutSpec: LutSpec? = null
    private val identMat = FloatArray(16)

    private var outW = 0
    private var outH = 0
    private var curFbo: Fbo? = null
    private var baseA: Fbo? = null
    private var baseB: Fbo? = null
    private var histParity = 0
    private var histValid = false
    private var lowFbo: Fbo? = null
    private var compFbo: Fbo? = null
    private var outFbo: Fbo? = null

    private var hlSoft: Fbo? = null
    private var hlHot: Fbo? = null
    private var bloomPyr: DualPyr? = null
    private var halaPyr: DualPyr? = null
    private var streakPyr: DirPyr? = null
    private var smearPyr: DirPyr? = null
    private var starSrc: Fbo? = null
    private var starPing: Fbo? = null
    private var starPong: Fbo? = null
    private var starAcc: Fbo? = null

    // ───────────────────────── инициализация ─────────────────────────

    fun init() {
        android.opengl.Matrix.setIdentityM(identMat, 0)
        quad = Quad()
        ingestQuad = Quad()
        val fq = Quad()
        fq.setUv(Quad.FLIP_Y)
        flipQuad = fq
        screenQuad = Quad()

        dummyTex = GlUtil.newTexture()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, dummyTex)
        val z = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
        z.put(byteArrayOf(0, 0, 0, 0))
        z.position(0)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 1, 1, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, z
        )
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)

        lutTex = GlUtil.newTexture()
        GLES20.glBindTexture(GLES30.GL_TEXTURE_3D, lutTex)
        GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES20.GL_CLAMP_TO_EDGE)
    }

    /** Время (мс) последней неудачной компиляции шейдера; повторяем попытку не чаще раза в 3 секунды. */
    private val progFailAt = HashMap<String, Long>()

    private fun prog(key: String, fs: String): Program? {
        val cached = progs[key]
        if (cached != null) return cached
        val failed = progFailAt[key]
        val now = android.os.SystemClock.elapsedRealtime()
        if (failed != null && now - failed < 3000L) return null
        val p = try {
            Program(key, Shaders.VS, fs)
        } catch (t: Throwable) {
            Log.e(GlUtil.TAG, "Shader $key failed", t)
            if (failed == null) onShaderError?.invoke("Шейдер «$key»: ${t.message}")
            null
        }
        if (p != null) {
            progs[key] = p
            progFailAt.remove(key)
        } else {
            progFailAt[key] = now
        }
        return p
    }

    private fun ingestProgram(): Program? {
        if (progs.containsKey("ingest")) return progs["ingest"]
        var p: Program? = null
        try {
            p = Program("ingest", Shaders.VS, Shaders.FS_OES)
        } catch (t: Throwable) {
            Log.w(GlUtil.TAG, "ES3 external shader failed, using ES2 fallback", t)
            try {
                p = Program("ingest100", Shaders.VS_100, Shaders.FS_OES_100)
            } catch (t2: Throwable) {
                Log.e(GlUtil.TAG, "Ingest shader failed", t2)
                onShaderError?.invoke("Шейдер приёма кадра: ${t2.message}")
            }
        }
        progs["ingest"] = p
        return p
    }

    private fun bindTex(unit: Int, tex: Int) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
    }

    private fun hdrFbo(old: Fbo?, w: Int, h: Int): Fbo {
        if (old != null && old.w == w && old.h == h) return old
        old?.release()
        return Fbo(w, h, GlCaps.hdr, false)
    }

    private fun getDual(old: DualPyr?, w: Int, h: Int, levels: Int): DualPyr {
        if (old != null && old.w0 == w && old.h0 == h && old.levels == levels) return old
        old?.release()
        return DualPyr(w, h, levels)
    }

    private fun getDir(old: DirPyr?, w: Int, h: Int, levels: Int, horiz: Boolean): DirPyr {
        if (old != null && old.w0 == w && old.h0 == h && old.levels == levels) return old
        old?.release()
        return DirPyr(w, h, levels, horiz)
    }

    private fun ensureSize(w: Int, h: Int) {
        if (w == outW && h == outH && curFbo != null) return
        releaseBuffers()
        outW = w
        outH = h
        curFbo = Fbo(w, h, false, true)
        compFbo = Fbo(w, h, false, false)
        outFbo = Fbo(w, h, false, false)
        histValid = false
    }

    // ───────────────────────── пирамиды свечения ─────────────────────────

    /** Изотропная пирамида (dual filter) для bloom / halation. */
    private inner class DualPyr(val w0: Int, val h0: Int, val levels: Int) {
        val down = ArrayList<Fbo>()
        val up = ArrayList<Fbo>()

        init {
            var w = w0
            var h = h0
            for (k in 1..levels) {
                w = max(1, w / 2)
                h = max(1, h / 2)
                down.add(Fbo(w, h, GlCaps.hdr, false))
            }
            up.add(Fbo(w0, h0, GlCaps.hdr, false))
            for (k in 1 until levels) up.add(Fbo(down[k - 1].w, down[k - 1].h, GlCaps.hdr, false))
        }

        fun run(src: Int, scatter: Float, aspectX: Float, resultLevel: Int): Fbo? {
            val pd = prog("down", Shaders.FS_DOWN) ?: return null
            val pu = prog("up", Shaders.FS_UP) ?: return null
            val q = quad ?: return null
            val resLevel = resultLevel.coerceIn(0, levels - 1)

            var srcTex = src
            var sw = w0
            var sh = h0
            pd.use()
            pd.mat4("uTexMat", identMat)
            for (k in 0 until levels) {
                val d = down[k]
                bindTex(0, srcTex)
                pd.i1("uTex", 0)
                pd.f2("uTexel", 1f / sw, 1f / sh)
                d.bind()
                q.draw()
                srcTex = d.tex
                sw = d.w
                sh = d.h
            }

            pu.use()
            pu.mat4("uTexMat", identMat)
            for (k in levels - 1 downTo resLevel) {
                val dst = up[k]
                val lowF = if (k == levels - 1) down[levels - 1] else up[k + 1]
                val highTex = if (k == 0) src else down[k - 1].tex
                bindTex(0, lowF.tex)
                pu.i1("uLow", 0)
                bindTex(1, highTex)
                pu.i1("uHigh", 1)
                pu.f2("uHalf", 0.5f / lowF.w * aspectX, 0.5f / lowF.h)
                pu.f1("uScatter", scatter)
                dst.bind()
                q.draw()
            }
            return up[resLevel]
        }

        fun release() {
            for (f in down) f.release()
            for (f in up) f.release()
        }
    }

    /** Направленная пирамида: горизонтальная (анаморфная полоса) или вертикальная (CCD smear). */
    private inner class DirPyr(val w0: Int, val h0: Int, val levels: Int, val horiz: Boolean) {
        val down = ArrayList<Fbo>()
        val up = ArrayList<Fbo>()

        init {
            var w = w0
            var h = h0
            for (k in 1..levels) {
                if (horiz) w = max(1, w / 2) else h = max(1, h / 2)
                down.add(Fbo(w, h, GlCaps.hdr, false))
            }
            up.add(Fbo(w0, h0, GlCaps.hdr, false))
            for (k in 1 until levels) up.add(Fbo(down[k - 1].w, down[k - 1].h, GlCaps.hdr, false))
        }

        fun run(src: Int, scatter: Float): Fbo? {
            val pd = prog("dirdown", Shaders.FS_DIR_DOWN) ?: return null
            val pu = prog("dirup", Shaders.FS_DIR_UP) ?: return null
            val q = quad ?: return null

            var srcTex = src
            var sw = w0
            var sh = h0
            pd.use()
            pd.mat4("uTexMat", identMat)
            for (k in 0 until levels) {
                val d = down[k]
                bindTex(0, srcTex)
                pd.i1("uTex", 0)
                if (horiz) pd.f2("uStep", 1f / sw, 0f) else pd.f2("uStep", 0f, 1f / sh)
                d.bind()
                q.draw()
                srcTex = d.tex
                sw = d.w
                sh = d.h
            }

            pu.use()
            pu.mat4("uTexMat", identMat)
            for (k in levels - 1 downTo 0) {
                val dst = up[k]
                val lowF = if (k == levels - 1) down[levels - 1] else up[k + 1]
                val highTex = if (k == 0) src else down[k - 1].tex
                bindTex(0, lowF.tex)
                pu.i1("uLow", 0)
                bindTex(1, highTex)
                pu.i1("uHigh", 1)
                if (horiz) pu.f2("uStep", 1f / lowF.w, 0f) else pu.f2("uStep", 0f, 1f / lowF.h)
                pu.f1("uScatter", scatter)
                dst.bind()
                q.draw()
            }
            return up[0]
        }

        fun release() {
            for (f in down) f.release()
            for (f in up) f.release()
        }
    }

    // ───────────────────────── отдельные проходы ─────────────────────────

    private fun extract(dst: Fbo, base: Fbo, baseW: Int, thr: Float, knee: Float, gain: Float, clip: Float): Boolean {
        val ph = prog("highlight", Shaders.FS_HIGHLIGHT) ?: return false
        val q = quad ?: return false
        ph.use()
        ph.mat4("uTexMat", identMat)
        bindTex(0, base.tex)
        ph.i1("uTex", 0)
        val lod = max(0f, log2(baseW.toFloat() / dst.w) - 1f)
        ph.f1("uLod", lod)
        ph.f1("uThr", thr)
        ph.f1("uKnee", knee)
        ph.f1("uGain", gain)
        ph.f1("uClip", clip)
        ph.f2("uOff", 0.5f / dst.w, 0.5f / dst.h)
        dst.bind()
        q.draw()
        return true
    }

    /** Лучи астигматизма / звёздный фильтр: N/2 линий, каждая — 4 прохода по 5 отсчётов. */
    private fun runStars(hot: Fbo, rays: Int, starLen: Float, angleDeg: Float): Fbo? {
        val ps = prog("star", Shaders.FS_STAR) ?: return null
        val pc = prog("copy", Shaders.FS_COPY) ?: return null
        val q = quad ?: return null
        val sw = max(16, hot.w / 2)
        val sh = max(16, hot.h / 2)
        val src0 = hdrFbo(starSrc, sw, sh); starSrc = src0
        val ping = hdrFbo(starPing, sw, sh); starPing = ping
        val pong = hdrFbo(starPong, sw, sh); starPong = pong
        val acc = hdrFbo(starAcc, sw, sh); starAcc = acc

        pc.use()
        pc.mat4("uTexMat", identMat)
        bindTex(0, hot.tex)
        pc.i1("uTex", 0)
        src0.bind()
        q.draw()
        acc.clear(0f, 0f, 0f, 1f)

        val lines = max(1, min(rays / 2, maxStarLines))
        val lenScale = 0.5f + 0.8f * starLen
        for (j in 0 until lines) {
            val ang = Math.toRadians((angleDeg + j * 180f / lines).toDouble())
            val dx = cos(ang).toFloat()
            val dy = sin(ang).toFloat()
            var srcTex = src0.tex
            var toggle = 0
            ps.use()
            ps.mat4("uTexMat", identMat)
            for (pass in 0 until 4) {
                val mult = 3f.pow(pass) * lenScale
                val dst = if (toggle == 0) ping else pong
                bindTex(0, srcTex)
                ps.i1("uTex", 0)
                ps.f2("uStep", dx * mult / sw, dy * mult / sh)
                dst.bind()
                q.draw()
                srcTex = dst.tex
                toggle = 1 - toggle
            }
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
            pc.use()
            pc.mat4("uTexMat", identMat)
            bindTex(0, srcTex)
            pc.i1("uTex", 0)
            acc.bind()
            q.draw()
            GLES20.glDisable(GLES20.GL_BLEND)
        }
        return acc
    }

    private fun updateLut(spec: LutSpec) {
        if (spec == lutSpec) return
        val buf = LutBuilder.build(spec)
        val n = LutBuilder.N
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + 6)
        GLES20.glBindTexture(GLES30.GL_TEXTURE_3D, lutTex)
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA8, n, n, n, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf
        )
        lutSpec = spec
    }

    // ───────────────────────── основной проход ─────────────────────────

    /**
     * Рендерит кадр целиком и возвращает буфер с результатом (или null при ошибке).
     * overlayTex = 0 — без оверлея даты/таймкода.
     */
    fun render(inp: FrameInput, p: RenderParams, timeSec: Float, frameIdx: Long, overlayTex: Int): Fbo? {
        val g = inp.geometry
        ensureSize(g.outW, g.outH)
        val cur = curFbo ?: return null
        val comp = compFbo ?: return null
        val outF = outFbo ?: return null
        val q = quad ?: return null
        val iq = ingestQuad ?: return null
        val pIn = ingestProgram() ?: return null

        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)

        // 1. приём кадра камеры: поворот, зеркало, кадрирование под нужную пропорцию
        pIn.use()
        pIn.mat4("uTexMat", inp.texMat)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, inp.oesTex)
        pIn.i1("uTex", 0)
        iq.setUv(g.ingestUv())
        cur.bind()
        iq.draw()
        cur.genMips()
        var base: Fbo = cur

        // 2. смаз движения / световые следы («длинная выдержка»)
        val smear = p.shutterSmear
        if (smear > 0.03f) {
            val pt = prog("temporal", Shaders.FS_TEMPORAL)
            if (pt != null) {
                val a = baseA ?: Fbo(outW, outH, false, true).also { baseA = it }
                val b = baseB ?: Fbo(outW, outH, false, true).also { baseB = it }
                val dst = if (histParity == 0) a else b
                val prev = if (histParity == 0) b else a
                pt.use()
                pt.mat4("uTexMat", identMat)
                bindTex(0, cur.tex)
                pt.i1("uCur", 0)
                bindTex(1, if (histValid) prev.tex else cur.tex)
                pt.i1("uPrev", 1)
                pt.f1("uAmt", min(smear, 1f))
                dst.bind()
                q.draw()
                dst.genMips()
                histParity = 1 - histParity
                histValid = true
                base = dst
            }
        } else {
            histValid = false
        }

        // 3. виртуальное разрешение матрицы (старые CCD, мыльницы, камкордеры)
        var baseW = outW
        var baseH = outH
        val longSide = max(outW, outH)
        var lowActive = false
        if (p.lowRes > 0 && p.lowRes < longSide) {
            val pl = prog("lowres", Shaders.FS_LOWRES)
            if (pl != null) {
                val sc = p.lowRes.toFloat() / longSide
                val lw = max(16, (outW * sc).toInt())
                val lh = max(16, (outH * sc).toInt())
                var lf = lowFbo
                if (lf == null || lf.w != lw || lf.h != lh) {
                    lf?.release()
                    lf = Fbo(lw, lh, false, true)
                    lowFbo = lf
                }
                pl.use()
                pl.mat4("uTexMat", identMat)
                bindTex(0, base.tex)
                pl.i1("uTex", 0)
                pl.f1("uLod", max(0f, log2(longSide.toFloat() / p.lowRes)))
                lf.bind()
                q.draw()
                lf.genMips()
                base = lf
                baseW = lw
                baseH = lh
                lowActive = true
            }
        }

        // 4. свечения
        val hlW = max(16, outW / glowDiv)
        val hlH = max(16, outH / glowDiv)
        val bloomAmt = p.bloom * GAIN_BLOOM
        val halaAmt = p.halation * GAIN_HALA
        val streakAmt = p.streakH * GAIN_STREAK
        val smearAmt = p.smearV * GAIN_SMEAR
        val starAmt = p.stars * GAIN_STAR
        var bloomTex = dummyTex
        var halaTex = dummyTex
        var streakTex = dummyTex
        var smearTex = dummyTex
        var starTex = dummyTex

        if (bloomAmt > 0.002f) {
            val hs = hdrFbo(hlSoft, hlW, hlH)
            hlSoft = hs
            if (extract(hs, base, baseW, p.thr, p.knee, p.glowBoost, 60f)) {
                val pyr = getDual(bloomPyr, hlW, hlH, 5)
                bloomPyr = pyr
                val r = pyr.run(hs.tex, 0.35f + 0.55f * p.bloomSize.coerceIn(0f, 1f), p.bloomAspect, 0)
                if (r != null) bloomTex = r.tex
            }
        }

        val needHot = halaAmt > 0.002f || streakAmt > 0.002f || smearAmt > 0.002f || starAmt > 0.002f
        if (needHot) {
            val hh = hdrFbo(hlHot, hlW, hlH)
            hlHot = hh
            val thrHot = (p.thr + 0.10f).coerceIn(0.82f, 0.97f)
            if (extract(hh, base, baseW, thrHot, 0.05f, p.glowBoost, 120f)) {
                if (halaAmt > 0.002f) {
                    val pyr = getDual(halaPyr, hlW, hlH, 5)
                    halaPyr = pyr
                    val r = pyr.run(hh.tex, 0.85f, 1f, 1)
                    if (r != null) halaTex = r.tex
                }
                if (streakAmt > 0.002f) {
                    val lv = min(7, floor(log2(hlW.toFloat())).toInt())
                    val pyr = getDir(streakPyr, hlW, hlH, lv, true)
                    streakPyr = pyr
                    val r = pyr.run(hh.tex, (0.45f + 0.5f * p.streakHLen).coerceIn(0.5f, 1f))
                    if (r != null) streakTex = r.tex
                }
                if (smearAmt > 0.002f) {
                    val lv = min(10, floor(log2(hlH.toFloat())).toInt())
                    val pyr = getDir(smearPyr, hlW, hlH, lv, false)
                    smearPyr = pyr
                    val r = pyr.run(hh.tex, (0.45f + 0.5f * p.smearLen).coerceIn(0.5f, 1f))
                    if (r != null) smearTex = r.tex
                }
                if (starAmt > 0.002f) {
                    val r = runStars(hh, p.starRays, p.starLen, p.starAngle)
                    if (r != null) starTex = r.tex
                }
            }
        }

        // 5. композит: линза + мягкость + свечения + EV + 3D-LUT + дымка + вспышка + виньетка
        val pComp = prog("composite", Shaders.FS_COMPOSITE)
        if (pComp != null) {
            updateLut(p.lut)
            pComp.use()
            pComp.mat4("uTexMat", identMat)
            bindTex(0, base.tex); pComp.i1("uBase", 0)
            bindTex(1, bloomTex); pComp.i1("uBloom", 1)
            bindTex(2, halaTex); pComp.i1("uHala", 2)
            bindTex(3, streakTex); pComp.i1("uStreak", 3)
            bindTex(4, smearTex); pComp.i1("uSmear", 4)
            bindTex(5, starTex); pComp.i1("uStar", 5)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + 6)
            GLES20.glBindTexture(GLES30.GL_TEXTURE_3D, lutTex)
            pComp.i1("uLut", 6)
            val n = LutBuilder.N.toFloat()
            pComp.f1("uLutScale", (n - 1f) / n)
            pComp.f1("uLutOff", 0.5f / n)
            pComp.f2("uSize", baseW.toFloat(), baseH.toFloat())
            pComp.f1("uAspect", outW.toFloat() / outH)
            pComp.f1("uEv", p.ev)
            pComp.f1("uLightKeep", p.lightKeep)
            pComp.f1("uDistort", p.distortion)
            pComp.f1("uChroma", p.chroma)
            pComp.f1("uVignette", p.vignette)
            pComp.f1("uEdgeBlur", p.edgeBlur)
            pComp.f1("uSoft", p.soft)
            pComp.f1("uSoftRadial", p.softRadial)
            pComp.f2("uSoftC", p.softCx, p.softCy)
            pComp.f1("uSharpen", p.sharpen)
            pComp.f1("uJpeg", p.jpegBlocks)
            pComp.f1("uPoster", p.posterize)
            pComp.f1("uBloomAmt", if (bloomTex != dummyTex) bloomAmt else 0f)
            pComp.f3("uBloomTint", p.bloomTint.r, p.bloomTint.g, p.bloomTint.b)
            pComp.f1("uHalaAmt", if (halaTex != dummyTex) halaAmt else 0f)
            pComp.f3("uHalaTint", p.halationTint.r, p.halationTint.g, p.halationTint.b)
            pComp.f1("uStreakAmt", if (streakTex != dummyTex) streakAmt else 0f)
            pComp.f3("uStreakTint", p.streakHTint.r, p.streakHTint.g, p.streakHTint.b)
            pComp.f1("uSmearAmt", if (smearTex != dummyTex) smearAmt else 0f)
            pComp.f3("uSmearTint", p.smearTint.r, p.smearTint.g, p.smearTint.b)
            pComp.f1("uStarAmt", if (starTex != dummyTex) starAmt else 0f)
            pComp.f3("uStarTint", p.starTint.r, p.starTint.g, p.starTint.b)
            pComp.f1("uHaze", p.haze)
            pComp.f3("uHazeColor", p.hazeColor.r, p.hazeColor.g, p.hazeColor.b)
            pComp.f1("uFlash", p.flash)
            comp.bind()
            q.draw()
        } else {
            copyTo(comp, base.tex)
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)

        // 6. финал: аналоговый тракт, плёночные дефекты, зерно, шум сенсора
        val pf = prog("final", Shaders.FS_FINAL)
        if (pf != null) {
            pf.use()
            pf.mat4("uTexMat", identMat)
            bindTex(0, comp.tex)
            pf.i1("uTex", 0)
            val vW = if (lowActive) baseW else min(outW, 720)
            val vLines = if (lowActive) baseH else min(outH, 480)
            val grainPx0 = p.grainSize * longSide / 1080f
            val grainPx = if (lowActive) max(grainPx0, longSide.toFloat() / baseW.coerceAtLeast(1) * 0.7f) else grainPx0
            val frameQ = if (p.grainFps > 0f) floor(timeSec * p.grainFps) else frameIdx.toFloat()
            pf.f2("uSize", outW.toFloat(), outH.toFloat())
            pf.f1("uAspect", outW.toFloat() / outH)
            pf.f1("uTime", timeSec % 1000f)
            pf.f1("uFrame", frameQ % 997f)
            pf.f1("uWeave", p.weave)
            pf.f1("uFlicker", p.flicker)
            pf.f1("uDust", p.dust)
            pf.f1("uAnalog", if (p.analog) 1f else 0f)
            pf.f1("uVTexel", 1f / vW.toFloat())
            pf.f1("uLines", vLines.toFloat())
            pf.f1("uLumaBlur", p.lumaBlur)
            pf.f1("uChromaBlur", p.chromaBlur)
            pf.f1("uChromaShift", p.chromaShift)
            pf.f1("uScan", p.scan)
            pf.f1("uJitter", p.jitter)
            pf.f1("uTracking", p.tracking)
            pf.f1("uHead", p.headSwitch)
            pf.f1("uDrop", p.dropouts)
            pf.f1("uStatic", p.staticNoise)
            pf.f1("uGrain", p.grain)
            pf.f1("uGrainPx", grainPx)
            pf.f1("uGrainChroma", p.grainChroma)
            pf.f1("uNoise", p.noise)
            outF.bind()
            q.draw()
        } else {
            copyTo(outF, comp.tex)
        }

        // 7. оверлей: дата, таймкод, REC (рисуется в итоговый кадр, попадает в фото и видео)
        if (overlayTex != 0) {
            val pcopy = prog("copy", Shaders.FS_COPY)
            val fq = flipQuad
            if (pcopy != null && fq != null) {
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                pcopy.use()
                pcopy.mat4("uTexMat", identMat)
                bindTex(0, overlayTex)
                pcopy.i1("uTex", 0)
                outF.bind()
                fq.draw()
                GLES20.glDisable(GLES20.GL_BLEND)
            }
        }
        return outF
    }

    private fun copyTo(dst: Fbo, srcTex: Int) {
        val pc = prog("copy", Shaders.FS_COPY) ?: return
        val q = quad ?: return
        pc.use()
        pc.mat4("uTexMat", identMat)
        bindTex(0, srcTex)
        pc.i1("uTex", 0)
        dst.bind()
        q.draw()
    }

    // ───────────────────────── вывод ─────────────────────────

    /** Рисует готовый кадр в текущую поверхность EGL (экран или кодек). rotationDeg — поворот против часовой. */
    fun blitToSurface(tex: Int, rotationDeg: Int, vx: Int, vy: Int, vw: Int, vh: Int, clear: Boolean) {
        val pc = prog("copy", Shaders.FS_COPY) ?: return
        val sq = screenQuad ?: return
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glDisable(GLES20.GL_BLEND)
        if (clear) {
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        }
        GLES20.glViewport(vx, vy, vw, vh)
        sq.setUv(Quad.rotated(rotationDeg))
        pc.use()
        pc.mat4("uTexMat", identMat)
        bindTex(0, tex)
        pc.i1("uTex", 0)
        sq.draw()
    }

    /** Считывает итоговый кадр в Bitmap (для фото). */
    fun readOutBitmap(): Bitmap? {
        val f = outFbo ?: return null
        val buf = ByteBuffer.allocateDirect(f.w * f.h * 4).order(ByteOrder.nativeOrder())
        f.bind()
        GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 1)
        GLES20.glReadPixels(0, 0, f.w, f.h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
        val bmp = Bitmap.createBitmap(f.w, f.h, Bitmap.Config.ARGB_8888)
        buf.position(0)
        bmp.copyPixelsFromBuffer(buf)
        val m = Matrix()
        m.postScale(1f, -1f)
        val flipped = Bitmap.createBitmap(bmp, 0, 0, f.w, f.h, m, false)
        if (flipped != bmp) bmp.recycle()
        return flipped
    }

    // ───────────────────────── освобождение ─────────────────────────

    private fun releaseBuffers() {
        curFbo?.release(); curFbo = null
        baseA?.release(); baseA = null
        baseB?.release(); baseB = null
        lowFbo?.release(); lowFbo = null
        compFbo?.release(); compFbo = null
        outFbo?.release(); outFbo = null
        hlSoft?.release(); hlSoft = null
        hlHot?.release(); hlHot = null
        bloomPyr?.release(); bloomPyr = null
        halaPyr?.release(); halaPyr = null
        streakPyr?.release(); streakPyr = null
        smearPyr?.release(); smearPyr = null
        starSrc?.release(); starSrc = null
        starPing?.release(); starPing = null
        starPong?.release(); starPong = null
        starAcc?.release(); starAcc = null
        histValid = false
        histParity = 0
        outW = 0
        outH = 0
    }

    companion object {
        // Подобрано на тестовой ночной сцене: усиление HDR-свечений при сложении с кадром.
        private const val GAIN_BLOOM = 0.55f
        private const val GAIN_HALA = 0.9f
        private const val GAIN_STREAK = 0.65f
        private const val GAIN_SMEAR = 0.28f
        private const val GAIN_STAR = 0.9f
    }

    fun release() {
        releaseBuffers()
        for (p in progs.values) p?.release()
        progs.clear()
        progFailAt.clear()
        quad?.release(); quad = null
        ingestQuad?.release(); ingestQuad = null
        flipQuad?.release(); flipQuad = null
        screenQuad?.release(); screenQuad = null
        GlUtil.deleteTexture(dummyTex); dummyTex = 0
        GlUtil.deleteTexture(lutTex); lutTex = 0
        lutSpec = null
    }
}
