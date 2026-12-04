package com.ultracam.app.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Возможности выбранной камеры. */
class CameraInfo(
    val id: String,
    val front: Boolean,
    val sensorOrientation: Int,
    val activeArray: Rect,
    val maxZoom: Float,
    val evMin: Int,
    val evMax: Int,
    val evStep: Float,
    val minFocusDiopter: Float,
    val isoMin: Int,
    val isoMax: Int,
    val expMinNs: Long,
    val expMaxNs: Long,
    val manualSensor: Boolean,
    val hasFlash: Boolean,
    val timestampRealtime: Boolean,
    val afModes: IntArray,
    val sizes: Array<Size>,
    val fpsFixed: Range<Int>?,
    val fpsFlexible: Range<Int>?,
    val rawSize: Size?
)

/** Параметры, которые контроллер применяет к запросу камеры. */
class CamSettings {
    var video = false
    var evIndex = 0
    var torch = false
    var zoom = 1f
    var manualExposure = false
    var iso = 400
    var exposureNs = 16_666_666L
    var manualFocus = false
    var focusDiopter = 0f

    fun copyFrom(o: CamSettings) {
        video = o.video
        evIndex = o.evIndex
        torch = o.torch
        zoom = o.zoom
        manualExposure = o.manualExposure
        iso = o.iso
        exposureNs = o.exposureNs
        manualFocus = o.manualFocus
        focusDiopter = o.focusDiopter
    }
}

/** Обёртка над Camera2: открытие, сессия на одну поверхность (GL), ручные параметры, tap-to-focus. */
class CameraController(context: Context, private val cb: Callback) {

    private class RawJob(val rotation: Int, val onDone: (File?) -> Unit) {
        var image: Image? = null
        var result: TotalCaptureResult? = null
    }

    interface Callback {
        fun onCameraReady(info: CameraInfo)
        fun onSessionStarted()
        fun onCameraError(msg: String)
        fun onCaptureInfo(iso: Int, exposureNs: Long, afState: Int)
        /** Поворот (по часовой, 0/90/180/270), который Android сам применил к кадру через ROTATE_AND_CROP. */
        fun onRotateAndCrop(deg: Int) {}
    }

    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val cacheDir: File = context.cacheDir
    private val thread = HandlerThread("UltraCam-Camera").also { it.start() }
    private val handler = Handler(thread.looper)

    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    @Volatile
    var info: CameraInfo? = null
        private set
    private var streamW = 0
    private var streamH = 0
    private val settings = CamSettings()
    private var focusRect: MeteringRectangle? = null
    private var closing = false
    private var afterClosed: (() -> Unit)? = null
    private var lastReport = 0L
    @Volatile private var lastRcDeg = -1
    private var chars: CameraCharacteristics? = null
    private var rawReader: ImageReader? = null
    private var rawJob: RawJob? = null

    /** true, если в текущей сессии есть RAW-поток (камера поддерживает RAW и сессия создалась). */
    @Volatile
    var rawActive = false
        private set

    private val revertFocus = Runnable { revertFocusInternal() }

    // ───────────────────────── открытие / закрытие ─────────────────────────

    fun open(front: Boolean) {
        handler.post { runAfterClose { openInternal(front) } }
    }

    /** Закрывает камеру и после полного закрытия вызывает onDone (на потоке камеры). */
    fun close(onDone: (() -> Unit)?) {
        handler.post { runAfterClose { onDone?.invoke() } }
    }

    /** Закрывает камеру и ждёт полного закрытия (вызывать с UI-потока, например в onPause). */
    fun closeBlocking(timeoutMs: Long) {
        val latch = CountDownLatch(1)
        close { latch.countDown() }
        try { latch.await(timeoutMs, TimeUnit.MILLISECONDS) } catch (ignored: InterruptedException) { }
    }

    private fun runAfterClose(next: () -> Unit) {
        val d = device
        if (d == null && !closing) {
            next()
            return
        }
        afterClosed = next
        if (!closing) {
            closing = true
            handler.removeCallbacks(revertFocus)
            try { session?.close() } catch (ignored: Exception) { }
            session = null
            try { rawReader?.close() } catch (ignored: Exception) { }
            rawReader = null
            rawActive = false
            try { d?.close() } catch (ignored: Exception) { }
        }
    }

    private fun findCamera(front: Boolean): String? {
        var best: String? = null
        var bestArea = -1L
        for (id in manager.cameraIdList) {
            val c = manager.getCameraCharacteristics(id)
            val facing = c.get(CameraCharacteristics.LENS_FACING)
            val want = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
            if (facing != want) continue
            val a = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            val area = if (a != null) a.width().toLong() * a.height() else 0L
            if (area > bestArea) {
                bestArea = area
                best = id
            }
        }
        return best
    }

    private fun pickFps(ranges: Array<Range<Int>>?, fixed: Boolean): Range<Int>? {
        if (ranges == null || ranges.isEmpty()) return null
        var best: Range<Int>? = null
        for (x in ranges) {
            if (x.upper > 30) continue
            if (best == null) {
                best = x
            } else if (x.upper > best.upper) {
                best = x
            } else if (x.upper == best.upper) {
                if (fixed && x.lower > best.lower) best = x
                if (!fixed && x.lower < best.lower) best = x
            }
        }
        return best ?: ranges[0]
    }

    private fun buildInfo(id: String, c: CameraCharacteristics): CameraInfo {
        val facing = c.get(CameraCharacteristics.LENS_FACING)
        val front = facing == CameraCharacteristics.LENS_FACING_FRONT
        val so = c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val aa = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: Rect(0, 0, 4000, 3000)
        val mz = min(8f, c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f)
        val evr = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val evs = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)
        val minFocus = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val isoR = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val expR = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val manualSensor = caps.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) &&
            isoR != null && expR != null
        val flash = c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) ?: false
        val tsSrc = c.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE)
        val afModes = c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0)
        val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes: Array<Size> = map?.getOutputSizes(SurfaceTexture::class.java) ?: emptyArray()
        val fpsRanges = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
        var rawSize: Size? = null
        if (caps.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW)) {
            val rs = map?.getOutputSizes(ImageFormat.RAW_SENSOR)
            if (rs != null && rs.isNotEmpty()) rawSize = rs.maxByOrNull { it.width.toLong() * it.height }
        }
        return CameraInfo(
            id = id,
            front = front,
            sensorOrientation = so,
            activeArray = aa,
            maxZoom = max(1f, mz),
            evMin = evr?.lower ?: 0,
            evMax = evr?.upper ?: 0,
            evStep = evs?.toFloat() ?: 0.1667f,
            minFocusDiopter = minFocus,
            isoMin = isoR?.lower ?: 100,
            isoMax = isoR?.upper ?: 800,
            expMinNs = expR?.lower ?: 1_000_000L,
            expMaxNs = expR?.upper ?: 100_000_000L,
            manualSensor = manualSensor,
            hasFlash = flash,
            timestampRealtime = tsSrc == CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME,
            afModes = afModes,
            sizes = sizes,
            fpsFixed = pickFps(fpsRanges, true),
            fpsFlexible = pickFps(fpsRanges, false),
            rawSize = rawSize
        )
    }

    @SuppressLint("MissingPermission")
    private fun openInternal(front: Boolean) {
        try {
            val id = findCamera(front)
            if (id == null) {
                cb.onCameraError("Камера не найдена")
                return
            }
            val ch = manager.getCameraCharacteristics(id)
            val inf = buildInfo(id, ch)
            chars = ch
            info = inf
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    device = camera
                    cb.onCameraReady(inf)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    closing = true
                    session = null
                    try { camera.close() } catch (ignored: Exception) { }
                    cb.onCameraError("Камера отключена")
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    closing = true
                    session = null
                    try { camera.close() } catch (ignored: Exception) { }
                    cb.onCameraError("Ошибка камеры (код $error)")
                }

                override fun onClosed(camera: CameraDevice) {
                    closing = false
                    if (device === camera) device = null
                    val n = afterClosed
                    afterClosed = null
                    n?.invoke()
                }
            }, handler)
        } catch (e: SecurityException) {
            cb.onCameraError("Нет доступа к камере")
        } catch (e: Exception) {
            Log.e(TAG, "open", e)
            cb.onCameraError("Не удалось открыть камеру: ${e.message}")
        }
    }

    // ───────────────────────── размеры ─────────────────────────

    /** Размер потока: 4:3 для фото (до 5 МП, либо до 13 МП в HQ), 16:9 для видео. */
    fun chooseStreamSize(video: Boolean, hq: Boolean, videoLong: Int): Size {
        val inf = info ?: return Size(1280, 720)
        val sizes = inf.sizes
        if (sizes.isEmpty()) return Size(1280, 720)
        val target = if (video) 16f / 9f else 4f / 3f
        val maxArea: Long = if (video) videoLong.toLong() * (videoLong * 9 / 16)
        else if (hq) 13_000_000L else 5_300_000L
        fun ratioOk(s: Size): Boolean = abs(s.width.toFloat() / s.height - target) < 0.03f
        fun area(s: Size): Long = s.width.toLong() * s.height
        var pick: Size? = sizes.filter { ratioOk(it) && area(it) <= maxArea }.maxByOrNull { area(it) }
        if (pick == null) pick = sizes.filter { ratioOk(it) }.minByOrNull { area(it) }
        if (pick == null) pick = sizes.filter { area(it) <= maxArea }.maxByOrNull { area(it) }
        if (pick == null) pick = sizes.minByOrNull { area(it) }
        return pick ?: Size(1280, 720)
    }

    // ───────────────────────── сессия ─────────────────────────

    fun startSession(surface: Surface, w: Int, h: Int, video: Boolean, wantRaw: Boolean) {
        handler.post {
            val d = device
            val inf = info
            if (d == null || inf == null) {
                cb.onCameraError("Камера не готова")
            } else {
                previewSurface = surface
                streamW = w
                streamH = h
                settings.video = video
                createSession(d, inf, surface, wantRaw && !video && inf.rawSize != null)
            }
        }
    }

    private fun createSession(d: CameraDevice, inf: CameraInfo, surface: Surface, withRaw: Boolean) {
        try {
            try { rawReader?.close() } catch (ignored: Exception) { }
            rawReader = null
            rawActive = false
            val outputs = ArrayList<Surface>()
            outputs.add(surface)
            var reader: ImageReader? = null
            val rs = inf.rawSize
            if (withRaw && rs != null) {
                val r = ImageReader.newInstance(rs.width, rs.height, ImageFormat.RAW_SENSOR, 2)
                r.setOnImageAvailableListener(rawImageListener, handler)
                outputs.add(r.surface)
                reader = r
            }
            val usedReader = reader
            d.createCaptureSession(
                outputs,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        if (device == null || closing) {
                            try { usedReader?.close() } catch (ignored: Exception) { }
                            return
                        }
                        session = s
                        rawReader = usedReader
                        rawActive = usedReader != null
                        applyRepeating()
                        cb.onSessionStarted()
                    }

                    override fun onConfigureFailed(s: CameraCaptureSession) {
                        try { usedReader?.close() } catch (ignored: Exception) { }
                        val dev = device
                        if (usedReader != null && dev != null && !closing) {
                            // RAW вместе с превью не вышел: пробуем ещё раз без RAW
                            createSession(dev, inf, surface, false)
                        } else {
                            cb.onCameraError("Не удалось настроить сессию камеры")
                        }
                    }
                },
                handler
            )
        } catch (e: Exception) {
            Log.e(TAG, "createCaptureSession", e)
            if (withRaw) {
                // драйвер отверг сочетание превью + RAW: повторяем без RAW
                createSession(d, inf, surface, false)
            } else {
                cb.onCameraError("Сессия камеры: ${e.message}")
            }
        }
    }

    // ───────────────────────── RAW (DNG) ─────────────────────────

    private val rawImageListener = ImageReader.OnImageAvailableListener { reader ->
        val img: Image? = try { reader.acquireNextImage() } catch (e: Exception) { null }
        val job = rawJob
        if (img != null) {
            if (job == null) {
                img.close()
            } else {
                job.image = img
                finishRaw()
            }
        }
    }

    private val rawCaptureCb = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult
        ) {
            rawJob?.result = result
            finishRaw()
        }

        override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) {
            val job = rawJob
            rawJob = null
            if (job != null) {
                try { job.image?.close() } catch (ignored: Exception) { }
                job.onDone(null)
            }
        }
    }

    /** Снимает один кадр RAW и пишет DNG во временный файл. rotation — поворот по часовой (как в Geometry.rotation). */
    fun captureRaw(rotation: Int, onDone: (File?) -> Unit) {
        handler.post {
            val d = device
            val s = session
            val rr = rawReader
            val inf = info
            if (d == null || s == null || rr == null || inf == null || !rawActive || closing || rawJob != null) {
                onDone(null)
            } else {
                try {
                    val b = d.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
                    b.addTarget(rr.surface)
                    fillRequest(b, inf)
                    val job = RawJob(rotation, onDone)
                    rawJob = job
                    s.capture(b.build(), rawCaptureCb, handler)
                    handler.postDelayed({
                        if (rawJob === job) {
                            rawJob = null
                            try { job.image?.close() } catch (ignored: Exception) { }
                            job.onDone(null)
                        }
                    }, 7000L)
                } catch (e: Exception) {
                    Log.w(TAG, "captureRaw", e)
                    rawJob = null
                    onDone(null)
                }
            }
        }
    }

    private fun exifOrientation(rotation: Int): Int = when (((rotation % 360) + 360) % 360) {
        90 -> android.media.ExifInterface.ORIENTATION_ROTATE_90
        180 -> android.media.ExifInterface.ORIENTATION_ROTATE_180
        270 -> android.media.ExifInterface.ORIENTATION_ROTATE_270
        else -> android.media.ExifInterface.ORIENTATION_NORMAL
    }

    private fun finishRaw() {
        val job = rawJob ?: return
        val img = job.image
        val res = job.result
        val ch = chars
        if (img == null || res == null) return
        rawJob = null
        var file: File? = null
        try {
            if (ch != null) {
                val f = File(cacheDir, "raw_" + System.currentTimeMillis() + ".dng")
                val dng = DngCreator(ch, res)
                dng.setOrientation(exifOrientation(job.rotation))
                FileOutputStream(f).use { out -> dng.writeImage(out, img) }
                dng.close()
                file = f
            }
        } catch (e: Exception) {
            Log.w(TAG, "DNG write failed", e)
        } finally {
            try { img.close() } catch (ignored: Exception) { }
        }
        job.onDone(file)
    }

    fun update(s: CamSettings) {
        handler.post {
            settings.copyFrom(s)
            applyRepeating()
        }
    }

    private fun cropFor(zoom: Float, inf: CameraInfo): Rect {
        val a = inf.activeArray
        val z = zoom.coerceIn(1f, inf.maxZoom)
        val w = (a.width() / z).toInt()
        val h = (a.height() / z).toInt()
        val cx = a.centerX()
        val cy = a.centerY()
        return Rect(cx - w / 2, cy - h / 2, cx - w / 2 + w, cy - h / 2 + h)
    }

    private fun pickAf(inf: CameraInfo, video: Boolean): Int {
        val want = if (video) CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO
        else CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
        if (inf.afModes.contains(want)) return want
        if (inf.afModes.contains(CameraMetadata.CONTROL_AF_MODE_AUTO)) return CameraMetadata.CONTROL_AF_MODE_AUTO
        return CameraMetadata.CONTROL_AF_MODE_OFF
    }

    private fun fillRequest(b: CaptureRequest.Builder, inf: CameraInfo) {
        b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
        val fps = if (settings.video) inf.fpsFixed else inf.fpsFlexible
        if (fps != null) b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps)

        if (settings.manualExposure && inf.manualSensor) {
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            b.set(CaptureRequest.SENSOR_SENSITIVITY, settings.iso.coerceIn(inf.isoMin, inf.isoMax))
            val exp = settings.exposureNs.coerceIn(inf.expMinNs, min(inf.expMaxNs, 500_000_000L))
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, exp)
            b.set(CaptureRequest.SENSOR_FRAME_DURATION, max(exp, 33_333_333L))
        } else {
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
            b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, settings.evIndex.coerceIn(inf.evMin, inf.evMax))
            val fr = focusRect
            if (fr != null) b.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(fr))
        }

        if (settings.manualFocus && inf.minFocusDiopter > 0f) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            b.set(CaptureRequest.LENS_FOCUS_DISTANCE, settings.focusDiopter.coerceIn(0f, inf.minFocusDiopter))
        } else {
            b.set(CaptureRequest.CONTROL_AF_MODE, pickAf(inf, settings.video))
            val fr = focusRect
            if (fr != null) b.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(fr))
        }

        b.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
        b.set(
            CaptureRequest.FLASH_MODE,
            if (settings.torch && inf.hasFlash) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF
        )
        b.set(CaptureRequest.SCALER_CROP_REGION, cropFor(settings.zoom, inf))

        // Камера-сервис Android в режиме AUTO может сам повернуть и обрезать кадр под ориентацию окна.
        // Тогда кадр в буфере уже повёрнут на 90°, а наша геометрия поворачивает его ещё раз — картинка боком.
        // Просим отдавать кадр «как есть», поворотом занимается только рендерер.
        if (Build.VERSION.SDK_INT >= 29) {
            val modes = chars?.get(CameraCharacteristics.SCALER_AVAILABLE_ROTATE_AND_CROP_MODES)
            if (modes != null && modes.contains(CameraMetadata.SCALER_ROTATE_AND_CROP_NONE)) {
                b.set(CaptureRequest.SCALER_ROTATE_AND_CROP, CameraMetadata.SCALER_ROTATE_AND_CROP_NONE)
            }
        }
    }

    private fun applyRepeating() {
        val d = device ?: return
        val s = session ?: return
        val surf = previewSurface ?: return
        val inf = info ?: return
        if (closing) return
        try {
            val template = if (settings.video) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW
            val b = d.createCaptureRequest(template)
            b.addTarget(surf)
            fillRequest(b, inf)
            s.setRepeatingRequest(b.build(), captureCb, handler)
        } catch (e: CameraAccessException) {
            Log.w(TAG, "applyRepeating", e)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "applyRepeating state", e)
        }
    }

    private val captureCb = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult
        ) {
            if (Build.VERSION.SDK_INT >= 29) {
                // Если сервис всё же применил поворот (не удалось отключить) — сообщаем рендереру, он скомпенсирует.
                val rc = result.get(CaptureResult.SCALER_ROTATE_AND_CROP)
                val deg = when (rc) {
                    CameraMetadata.SCALER_ROTATE_AND_CROP_90 -> 90
                    CameraMetadata.SCALER_ROTATE_AND_CROP_180 -> 180
                    CameraMetadata.SCALER_ROTATE_AND_CROP_270 -> 270
                    else -> 0
                }
                if (deg != lastRcDeg) {
                    lastRcDeg = deg
                    Log.i(TAG, "ROTATE_AND_CROP applied by camera service: $deg")
                    cb.onRotateAndCrop(deg)
                }
            }
            val now = SystemClock.elapsedRealtime()
            if (now - lastReport < 500L) return
            lastReport = now
            val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: 0
            val exp = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0L
            val af = result.get(CaptureResult.CONTROL_AF_STATE) ?: -1
            cb.onCaptureInfo(iso, exp, af)
        }
    }

    // ───────────────────────── фокус / экспозиция по тапу ─────────────────────────

    /** qx, qy — точка в потоке камеры, 0..1, ось Y вверх (как возвращает Geometry.outputToStream). */
    fun focusAtStream(qx: Float, qy: Float) {
        handler.post {
            val inf = info
            val d = device
            val s = session
            val surf = previewSurface
            if (inf != null && d != null && s != null && surf != null && !closing) {
                settings.manualFocus = false
                val crop = cropFor(settings.zoom, inf)
                val sa = streamW.toFloat() / max(1, streamH)
                val ca = crop.width().toFloat() / crop.height()
                var ew = crop.width().toFloat()
                var eh = crop.height().toFloat()
                if (ca > sa) ew = eh * sa else eh = ew / sa
                val ax = crop.exactCenterX() - ew / 2f + qx * ew
                val ay = crop.exactCenterY() - eh / 2f + (1f - qy) * eh
                val a = inf.activeArray
                val size = (min(a.width(), a.height()) * 0.14f).toInt()
                val x = (ax - size / 2f).roundToInt().coerceIn(a.left, max(a.left, a.right - size - 1))
                val y = (ay - size / 2f).roundToInt().coerceIn(a.top, max(a.top, a.bottom - size - 1))
                focusRect = MeteringRectangle(x, y, size, size, MeteringRectangle.METERING_WEIGHT_MAX - 1)
                try {
                    // 1) обычный повторяющийся запрос с областью
                    applyRepeating()
                    // 2) разовый запуск автофокуса
                    val template = if (settings.video) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW
                    val b = d.createCaptureRequest(template)
                    b.addTarget(surf)
                    fillRequest(b, inf)
                    b.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
                    s.capture(b.build(), captureCb, handler)
                } catch (e: Exception) {
                    Log.w(TAG, "focusAt", e)
                }
                handler.removeCallbacks(revertFocus)
                handler.postDelayed(revertFocus, 4000L)
            }
        }
    }

    private fun revertFocusInternal() {
        val inf = info
        val d = device
        val s = session
        val surf = previewSurface
        focusRect = null
        if (inf != null && d != null && s != null && surf != null && !closing) {
            try {
                val template = if (settings.video) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW
                val b = d.createCaptureRequest(template)
                b.addTarget(surf)
                fillRequest(b, inf)
                b.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL)
                s.capture(b.build(), captureCb, handler)
            } catch (e: Exception) {
                Log.w(TAG, "revertFocus", e)
            }
            applyRepeating()
        }
    }

    // ───────────────────────── вспомогательное ─────────────────────────

    /** Аппаратная экспокоррекция, которую реально применит камера (с учётом шага и диапазона), в EV. */
    fun hwEvFor(ev: Float): Float {
        val inf = info ?: return 0f
        if (inf.evStep <= 0f) return 0f
        val idx = (ev / inf.evStep).roundToInt().coerceIn(inf.evMin, inf.evMax)
        return idx * inf.evStep
    }

    fun evIndexFor(ev: Float): Int {
        val inf = info ?: return 0
        if (inf.evStep <= 0f) return 0
        return (ev / inf.evStep).roundToInt().coerceIn(inf.evMin, inf.evMax)
    }

    fun release() {
        close(null)
        handler.postDelayed({ thread.quitSafely() }, 1500L)
    }

    companion object {
        private const val TAG = "UltraCamCamera"
    }
}
