package com.ultracam.app.gl

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import com.ultracam.app.look.OverlayStyle
import com.ultracam.app.look.RenderParams
import com.ultracam.app.record.VideoRecorder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/**
 * Владеет GL-потоком и EGL-контекстом. Кадр камеры -> [Pipeline] -> экран (SurfaceView),
 * кодек (запись видео) и Bitmap (фото). Все GL-вызовы выполняются только на потоке "UltraCam-GL".
 */
class GlRenderer(private val cb: Callback) {

    interface Callback {
        /** Поверхность для камеры готова (вызывается на GL-потоке). */
        fun onInputReady(surface: Surface, camW: Int, camH: Int)
        fun onGeometry(g: Geometry)
        fun onStats(fps: Float, renderMs: Float, perfLevel: Int)
        fun onError(msg: String)
        fun onPhoto(bmp: Bitmap)
        fun onRecordingFinished(file: File?)
    }

    private var thread: HandlerThread? = null
    @Volatile private var handler: Handler? = null
    private var egl: EglCore? = null
    private var pbuf: EGLSurface? = null
    private var window: EGLSurface? = null
    private var winW = 0
    private var winH = 0
    private var pipeline: Pipeline? = null
    private var overlay: OverlayRenderer? = null
    private var oesTex = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var inputSurface: Surface? = null
    private val texMat = FloatArray(16)

    @Volatile private var params: RenderParams = RenderParams.DEFAULT
    @Volatile private var deviceRot = 0
    /** Поворот, который камера-сервис уже применил к кадру (SCALER_ROTATE_AND_CROP), по часовой: 0/90/180/270. */
    @Volatile private var rcDeg = 0
    /** Ручная поправка «кадр боком» из настроек: 0/90/180/270 по часовой. */
    @Volatile private var rotFix = 0
    @Volatile var viewArea: IntArray? = null

    @Volatile
    var geometry: Geometry? = null
        private set

    @Volatile
    var displayRotation = 0
        private set

    @Volatile
    var recording = false
        private set

    private var camW = 0
    private var camH = 0
    private var sensorOri = 90
    private var front = false
    private var tsRealtime = true
    private var maxOutLong = 4096

    private var rec: VideoRecorder? = null
    private var recSurface: EGLSurface? = null
    private var recStartNs = 0L
    private var recStartMs = 0L
    private var lockedRot = 0
    private var recAspect = 0f

    private var photoRequested = false
    private var frameIdx = 0L
    private val t0 = SystemClock.elapsedRealtime()
    private var released = false
    private var lastGeo: Geometry? = null

    private var fpsFrames = 0
    private var fpsT0 = 0L
    private var renderMsAvg = 0f
    private var slowSec = 0
    private var fastSec = 0
    private var perfLevel = 0
    private var firstFrameMs = 0L

    // ───────────────────────── управление ─────────────────────────

    private fun post(fn: () -> Unit) {
        val h = handler ?: return
        h.post {
            try {
                fn()
            } catch (t: Throwable) {
                Log.e(TAG, "GL task failed", t)
                cb.onError("GL: ${t.message}")
            }
        }
    }

    fun start() {
        if (thread != null) return
        released = false
        firstFrameMs = 0L
        renderMsAvg = 0f
        slowSec = 0
        fastSec = 0
        fpsFrames = 0
        frameIdx = 0L
        lastGeo = null
        val t = HandlerThread("UltraCam-GL", Process.THREAD_PRIORITY_DISPLAY)
        t.start()
        thread = t
        handler = Handler(t.looper)
        post { initGl() }
    }

    private fun initGl() {
        val e = EglCore()
        egl = e
        val pb = e.createPbuffer(16, 16)
        pbuf = pb
        val ok = if (pb != null) e.makeCurrent(pb) else e.makeCurrentSurfaceless()
        if (!ok) throw RuntimeException("eglMakeCurrent failed")
        GlCaps.detect()
        val pl = Pipeline()
        pl.onShaderError = { msg -> cb.onError(msg) }
        pl.init()
        applyPerf(pl)
        pipeline = pl
        overlay = OverlayRenderer()
    }

    fun setParams(p: RenderParams) {
        params = p
    }

    fun setDeviceRotation(deg: Int) {
        deviceRot = ((deg % 360) + 360) % 360
    }

    fun setRotateAndCrop(deg: Int) {
        rcDeg = ((deg % 360) + 360) % 360
    }

    fun setRotationFix(deg: Int) {
        rotFix = ((deg % 360) + 360) % 360
    }

    fun takePhoto() {
        post { photoRequested = true }
    }

    /** Поверхность экрана (SurfaceView). */
    fun setWindowSurface(surface: Surface?, w: Int, h: Int) {
        post {
            val e = egl
            if (e != null) {
                destroyWindow(e)
                if (surface != null && surface.isValid) {
                    val ws = e.createWindowSurface(surface)
                    window = ws
                    e.makeCurrent(ws)
                    e.setSwapInterval(0)
                }
                winW = w
                winH = h
            }
        }
    }

    fun setWindowSize(w: Int, h: Int) {
        post {
            winW = w
            winH = h
        }
    }

    /** Синхронно отцепляет окно (нужно в surfaceDestroyed, иначе поверхность могут использовать после уничтожения). */
    fun detachWindowBlocking() {
        val h = handler
        if (h == null) return
        val latch = CountDownLatch(1)
        h.post {
            try {
                val e = egl
                if (e != null) destroyWindow(e)
            } catch (t: Throwable) {
                Log.w(TAG, "detachWindow", t)
            } finally {
                latch.countDown()
            }
        }
        try { latch.await(1500, TimeUnit.MILLISECONDS) } catch (ignored: InterruptedException) { }
    }

    private fun destroyWindow(e: EglCore) {
        val old = window
        if (old != null) {
            val pb = pbuf
            if (pb != null) e.makeCurrent(pb) else e.makeCurrentSurfaceless()
            e.destroySurface(old)
            window = null
        }
    }

    /** Создаёт приёмник кадров камеры нужного размера. После готовности вызывает Callback.onInputReady. */
    fun configureInput(
        camW: Int, camH: Int, sensorOrientation: Int, front: Boolean,
        timestampRealtime: Boolean, maxOutLongSide: Int
    ) {
        post {
            this.camW = camW
            this.camH = camH
            this.sensorOri = sensorOrientation
            this.front = front
            this.tsRealtime = timestampRealtime
            this.maxOutLong = maxOutLongSide
            lastGeo = null
            val e = egl
            if (e != null) {
                val cur = window ?: pbuf
                if (cur != null) e.makeCurrent(cur) else e.makeCurrentSurfaceless()
                if (oesTex == 0) oesTex = createOesTexture()
                surfaceTexture?.setOnFrameAvailableListener(null)
                surfaceTexture?.release()
                inputSurface?.release()
                val st = SurfaceTexture(oesTex)
                st.setDefaultBufferSize(camW, camH)
                st.setOnFrameAvailableListener(
                    SurfaceTexture.OnFrameAvailableListener { onFrame() },
                    handler
                )
                surfaceTexture = st
                val s = Surface(st)
                inputSurface = s
                cb.onInputReady(s, camW, camH)
            }
        }
    }

    private fun createOesTexture(): Int {
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, t[0])
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return t[0]
    }

    // ───────────────────────── запись ─────────────────────────

    fun startRecording(r: VideoRecorder) {
        post {
            val e = egl
            if (e == null || released) {
                r.stopAsync { }
            } else {
                try {
                    val s = e.createWindowSurface(r.inputSurface)
                    recSurface = s
                    rec = r
                    lockedRot = deviceRot
                    recAspect = params.aspect
                    recStartNs = SystemClock.elapsedRealtimeNanos()
                    recStartMs = SystemClock.elapsedRealtime()
                    r.start(recStartNs)
                    recording = true
                } catch (t: Throwable) {
                    Log.e(TAG, "startRecording", t)
                    cb.onError("Не удалось начать запись: ${t.message}")
                    r.stopAsync { }
                }
            }
        }
    }

    fun stopRecording() {
        post { finishRecording() }
    }

    private fun finishRecording() {
        val r = rec
        val s = recSurface
        recording = false
        rec = null
        recSurface = null
        if (r != null) {
            r.stopAsync { f -> cb.onRecordingFinished(f) }
        }
        if (s != null) {
            try { egl?.destroySurface(s) } catch (t: Throwable) { Log.w(TAG, "destroy rec surface", t) }
        }
    }

    private fun activeRotation(): Int = if (recording) lockedRot else deviceRot

    // ───────────────────────── кадр ─────────────────────────

    private fun computeGeometry(p: RenderParams): Geometry? {
        if (camW <= 0 || camH <= 0) return null
        val d = activeRotation()
        // Форма итогового кадра (вертикальный / горизонтальный) зависит только от положения телефона.
        val shapeRot = (((sensorOri + (if (front) -d else d)) % 360) + 360) % 360
        // Поворот содержимого учитывает ещё и то, что Android мог уже повернуть кадр сам (ROTATE_AND_CROP),
        // и ручную поправку из настроек.
        val rot = (((shapeRot - rcDeg + rotFix) % 360) + 360) % 360
        val swap = rot % 180 != 0
        val uw = if (swap) camH.toFloat() else camW.toFloat()
        val uh = if (swap) camW.toFloat() else camH.toFloat()
        val landscape = shapeRot % 180 == 0
        val ar = if (recording) recAspect else p.aspect
        val nat = max(camW, camH).toFloat() / min(camW, camH)
        val a = if (ar > 0f) (if (landscape) ar else 1f / ar) else (if (landscape) nat else 1f / nat)
        val camA = uw / uh
        val cw: Float
        val ch: Float
        if (a > camA) {
            cw = uw
            ch = uw / a
        } else {
            ch = uh
            cw = uh * a
        }
        val limit = min(GlCaps.maxTex, maxOutLong).toFloat()
        val longSide = max(cw, ch)
        val s = if (longSide > limit) limit / longSide else 1f
        val ow = max(16, ((cw * s).toInt() / 8) * 8)
        val oh = max(16, ((ch * s).toInt() / 8) * 8)
        return Geometry(ow, oh, camW, camH, rot, front, cw, ch, shapeRot)
    }

    private fun sameGeometry(a: Geometry?, b: Geometry): Boolean {
        if (a == null) return false
        return a.outW == b.outW && a.outH == b.outH && a.rotation == b.rotation &&
            a.mirror == b.mirror && a.camW == b.camW && a.camH == b.camH
    }

    private fun onFrame() {
        if (released) return
        val e = egl ?: return
        val pl = pipeline ?: return
        val st = surfaceTexture ?: return
        val win = window
        val main: EGLSurface? = win ?: pbuf
        val ok = if (main != null) e.makeCurrent(main) else e.makeCurrentSurfaceless()
        if (!ok) return
        try {
            st.updateTexImage()
        } catch (ex: Exception) {
            return
        }
        st.getTransformMatrix(texMat)
        val tsNs = if (tsRealtime) st.timestamp else SystemClock.elapsedRealtimeNanos()

        val tStart = SystemClock.elapsedRealtime()
        if (firstFrameMs == 0L) {
            firstFrameMs = tStart
            fpsT0 = tStart
        }
        val p = params
        val g = computeGeometry(p) ?: return
        if (!sameGeometry(lastGeo, g)) {
            lastGeo = g
            geometry = g
            cb.onGeometry(g)
        }

        frameIdx++
        val timeSec = (tStart - t0) / 1000f

        var ovTex = 0
        if (p.overlayOn && p.overlay != OverlayStyle.NONE) {
            val ov = overlay
            if (ov != null) {
                ovTex = ov.update(
                    p.overlay, g.outW, g.outH, recording,
                    tStart - recStartMs, System.currentTimeMillis()
                )
            }
        }

        val out = pl.render(FrameInput(oesTex, texMat, g), p, timeSec, frameIdx, ovTex) ?: return

        // кодек: пишем кадр с PTS из таймштампа сенсора
        val r = rec
        val rs = recSurface
        if (recording && r != null && rs != null) {
            val ptsNs = tsNs - recStartNs
            if (ptsNs >= 0L) {
                if (e.makeCurrent(rs)) {
                    pl.blitToSurface(out.tex, 0, 0, 0, r.width, r.height, false)
                    e.setPresentationTime(rs, ptsNs)
                    e.swap(rs)
                }
                if (main != null) e.makeCurrent(main) else e.makeCurrentSurfaceless()
            }
        }

        // экран: поворачиваем содержимое так, чтобы оно было «вертикальным» для держащего телефон
        if (win != null && winW > 0 && winH > 0) {
            val d = activeRotation()
            displayRotation = d
            val sideways = d % 180 != 0
            val cw = if (sideways) g.outH else g.outW
            val ch = if (sideways) g.outW else g.outH
            val area = viewArea ?: intArrayOf(0, 0, winW, winH)
            val rc = ViewportMath.contentRect(area, cw, ch)
            pl.blitToSurface(out.tex, d, rc[0], winH - (rc[1] + rc[3]), rc[2], rc[3], true)
            e.swap(win)
        }

        // фото: кадр уже обработан, считываем итог
        if (photoRequested) {
            photoRequested = false
            val bmp = pl.readOutBitmap()
            if (bmp != null) cb.onPhoto(bmp)
        }

        // статистика и адаптация нагрузки
        // glFinish блокирует CPU до конца работы GPU — делаем его только на каждом 15-м кадре,
        // чтобы честно замерять время рендера для адаптации качества; на остальных кадрах хватает glFlush.
        val measure = frameIdx % 15L == 0L
        if (measure) GLES20.glFinish() else GLES20.glFlush()
        val tEnd = SystemClock.elapsedRealtime()
        if (measure) {
            val dur = (tEnd - tStart).toFloat()
            renderMsAvg = if (renderMsAvg == 0f) dur else renderMsAvg * 0.7f + dur * 0.3f
        }
        fpsFrames++
        if (tEnd - fpsT0 >= 1000L) {
            val fps = fpsFrames * 1000f / (tEnd - fpsT0).toFloat()
            fpsFrames = 0
            fpsT0 = tEnd
            if (tEnd - firstFrameMs > 4000L) adaptPerf(pl)
            cb.onStats(fps, renderMsAvg, perfLevel)
        }
    }

    private fun adaptPerf(pl: Pipeline) {
        if (renderMsAvg > 30f) {
            slowSec++
            fastSec = 0
        } else if (renderMsAvg < 13f) {
            fastSec++
            slowSec = 0
        } else {
            slowSec = 0
            fastSec = 0
        }
        if (slowSec >= 2 && perfLevel < 2) {
            perfLevel++
            slowSec = 0
            applyPerf(pl)
        } else if (fastSec >= 12 && perfLevel > 0) {
            perfLevel--
            fastSec = 0
            applyPerf(pl)
        }
    }

    private fun applyPerf(pl: Pipeline) {
        pl.glowDiv = if (perfLevel >= 1) 4 else 2
        pl.maxStarLines = when (perfLevel) {
            0 -> 4
            1 -> 2
            else -> 1
        }
    }

    // ───────────────────────── остановка ─────────────────────────

    fun stop() {
        val t = thread ?: return
        val h = handler
        released = true
        if (h != null) {
            val latch = CountDownLatch(1)
            h.post {
                try {
                    teardown()
                } catch (th: Throwable) {
                    Log.w(TAG, "teardown", th)
                } finally {
                    latch.countDown()
                }
            }
            try { latch.await(3, TimeUnit.SECONDS) } catch (ignored: InterruptedException) { }
        }
        t.quitSafely()
        try { t.join(1500) } catch (ignored: InterruptedException) { }
        thread = null
        handler = null
    }

    private fun teardown() {
        if (recording || rec != null) finishRecording()
        surfaceTexture?.setOnFrameAvailableListener(null)
        surfaceTexture?.release()
        surfaceTexture = null
        inputSurface?.release()
        inputSurface = null
        overlay?.release()
        overlay = null
        pipeline?.release()
        pipeline = null
        if (oesTex != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(oesTex), 0)
            oesTex = 0
        }
        val e = egl
        if (e != null) {
            val w = window
            if (w != null) {
                try { e.destroySurface(w) } catch (ignored: Throwable) { }
                window = null
            }
            val pb = pbuf
            if (pb != null) {
                try { e.destroySurface(pb) } catch (ignored: Throwable) { }
                pbuf = null
            }
            e.release()
        }
        egl = null
    }

    companion object {
        private const val TAG = "UltraCamRenderer"
    }
}
