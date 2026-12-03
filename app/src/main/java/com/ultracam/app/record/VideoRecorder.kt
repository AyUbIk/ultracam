package com.ultracam.app.record

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

/**
 * Запись H.264 + AAC в MP4. Видеокадры приходят с GPU через [inputSurface] (EGL-поверхность кодека),
 * звук читается из микрофона отдельным потоком. Всё пишется одним MediaMuxer.
 */
class VideoRecorder(
    val width: Int,
    val height: Int,
    private val fps: Int,
    private val bitrate: Int,
    withAudio: Boolean,
    private val outFile: File
) {
    val inputSurface: Surface
    private val vCodec: MediaCodec
    private var aCodec: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private val muxer: MediaMuxer
    private val expectedTracks: Int
    val hasAudio: Boolean

    private val muxLock = Any()
    private var tracksAdded = 0
    private val muxerStarted = AtomicBoolean(false)
    private val trackLatch: CountDownLatch
    private val stopping = AtomicBoolean(false)
    private val stopped = AtomicBoolean(false)
    @Volatile private var videoFrames = 0
    private var startNs = 0L
    private var videoThread: Thread? = null
    private var audioThread: Thread? = null

    init {
        vCodec = buildVideoCodec()
        inputSurface = vCodec.createInputSurface()
        vCodec.start()

        var audioOk = false
        if (withAudio) {
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
                )
                val rec = AudioRecord(
                    MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, max(minBuf * 2, 16384)
                )
                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    val af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1)
                    af.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    af.setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                    af.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
                    val ac = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                    ac.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    ac.start()
                    aCodec = ac
                    audioRecord = rec
                    audioOk = true
                } else {
                    rec.release()
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Аудио недоступно, пишем без звука", t)
            }
        }
        hasAudio = audioOk
        expectedTracks = if (audioOk) 2 else 1
        trackLatch = CountDownLatch(expectedTracks)
        muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    private fun buildVideoCodec(): MediaCodec {
        var lastErr: Exception? = null
        for (attempt in 0..1) {
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            try {
                val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
                fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                fmt.setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                fmt.setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                if (attempt == 0) {
                    fmt.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh)
                    fmt.setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel41)
                    fmt.setInteger(
                        MediaFormat.KEY_BITRATE_MODE,
                        MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
                    )
                }
                codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                return codec
            } catch (e: Exception) {
                lastErr = e
                try { codec.release() } catch (ignored: Exception) { }
            }
        }
        throw RuntimeException("Не удалось настроить H.264-кодек ${width}x$height", lastErr)
    }

    /** startNs — момент старта на шкале SystemClock.elapsedRealtimeNanos (общая для видео и звука). */
    fun start(startNs: Long) {
        this.startNs = startNs
        val vt = Thread({ drainVideo() }, "UltraCam-venc")
        videoThread = vt
        vt.start()
        if (hasAudio) {
            val at = Thread({ audioLoop() }, "UltraCam-aenc")
            audioThread = at
            at.start()
        }
    }

    private fun addTrackAndWait(fmt: MediaFormat): Int {
        val idx = synchronized(muxLock) {
            val i = muxer.addTrack(fmt)
            tracksAdded++
            if (tracksAdded == expectedTracks) {
                muxer.start()
                muxerStarted.set(true)
            }
            i
        }
        trackLatch.countDown()
        try { trackLatch.await(4, TimeUnit.SECONDS) } catch (ignored: InterruptedException) { }
        return idx
    }

    private fun writeSample(track: Int, buf: java.nio.ByteBuffer, info: MediaCodec.BufferInfo) {
        if (!muxerStarted.get()) return
        synchronized(muxLock) {
            try {
                muxer.writeSampleData(track, buf, info)
            } catch (e: Exception) {
                Log.w(TAG, "writeSampleData", e)
            }
        }
    }

    private fun drainVideo() {
        val info = MediaCodec.BufferInfo()
        var track = -1
        try {
            while (true) {
                val idx = vCodec.dequeueOutputBuffer(info, 10_000)
                if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    continue
                } else if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = addTrackAndWait(vCodec.outputFormat)
                } else if (idx >= 0) {
                    val buf = vCodec.getOutputBuffer(idx)
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (buf != null && info.size > 0 && track >= 0) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        writeSample(track, buf, info)
                        videoFrames++
                    }
                    vCodec.releaseOutputBuffer(idx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "drainVideo", e)
        }
    }

    private fun audioLoop() {
        val ac = aCodec ?: return
        val rec = audioRecord ?: return
        val info = MediaCodec.BufferInfo()
        var track = -1
        var totalSamples = 0L
        var basePtsUs = -1L
        var lastPtsUs = 0L
        var eosOut = false
        val pcm = ByteArray(4096)

        fun drain(): Boolean {
            while (true) {
                val oi = ac.dequeueOutputBuffer(info, 0)
                if (oi == MediaCodec.INFO_TRY_AGAIN_LATER) return false
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = addTrackAndWait(ac.outputFormat)
                } else if (oi >= 0) {
                    val ob = ac.getOutputBuffer(oi)
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (ob != null && info.size > 0 && track >= 0) {
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        writeSample(track, ob, info)
                    }
                    ac.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
                }
            }
        }

        try {
            rec.startRecording()
            while (!stopping.get()) {
                val n = rec.read(pcm, 0, pcm.size)
                if (n <= 0) {
                    drain()
                    continue
                }
                if (basePtsUs < 0L) {
                    val nowUs = (SystemClock.elapsedRealtimeNanos() - startNs) / 1000L
                    basePtsUs = max(0L, nowUs - (n / 2L) * 1_000_000L / SAMPLE_RATE)
                }
                var off = 0
                while (off < n) {
                    val ii = ac.dequeueInputBuffer(10_000)
                    if (ii < 0) {
                        drain()
                        if (stopping.get()) break
                        continue
                    }
                    val ib = ac.getInputBuffer(ii)
                    if (ib == null) {
                        ac.queueInputBuffer(ii, 0, 0, lastPtsUs, 0)
                        continue
                    }
                    ib.clear()
                    val chunk = min(ib.remaining(), n - off)
                    ib.put(pcm, off, chunk)
                    val pts = basePtsUs + totalSamples * 1_000_000L / SAMPLE_RATE
                    lastPtsUs = pts
                    ac.queueInputBuffer(ii, 0, chunk, pts, 0)
                    off += chunk
                    totalSamples += chunk / 2
                }
                drain()
            }
            // конец потока
            var queued = false
            var guard = 0
            while (!queued && guard < 200) {
                val ii = ac.dequeueInputBuffer(10_000)
                if (ii >= 0) {
                    val pts = basePtsUs.coerceAtLeast(0L) + totalSamples * 1_000_000L / SAMPLE_RATE
                    ac.queueInputBuffer(ii, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    queued = true
                } else {
                    drain()
                }
                guard++
            }
            var spins = 0
            while (!eosOut && spins < 400) {
                eosOut = drain()
                if (!eosOut) {
                    try { Thread.sleep(5) } catch (ignored: InterruptedException) { }
                }
                spins++
            }
        } catch (e: Exception) {
            Log.e(TAG, "audioLoop", e)
        } finally {
            try { rec.stop() } catch (ignored: Exception) { }
        }
    }

    /** Корректно завершает запись в фоне и отдаёт готовый файл (или null, если кадров не было). */
    fun stopAsync(onDone: (File?) -> Unit) {
        if (!stopped.compareAndSet(false, true)) return
        Thread({
            try { vCodec.signalEndOfInputStream() } catch (e: Exception) { Log.w(TAG, "signalEOS", e) }
            stopping.set(true)
            try { audioThread?.join(5000) } catch (ignored: InterruptedException) { }
            try { videoThread?.join(8000) } catch (ignored: InterruptedException) { }
            var ok = false
            try {
                synchronized(muxLock) {
                    if (muxerStarted.get()) {
                        muxer.stop()
                        ok = true
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "muxer.stop", e)
            }
            releaseAll()
            if (ok && videoFrames > 0) {
                onDone(outFile)
            } else {
                outFile.delete()
                onDone(null)
            }
        }, "UltraCam-stop").start()
    }

    private fun releaseAll() {
        try { muxer.release() } catch (ignored: Exception) { }
        try { vCodec.stop() } catch (ignored: Exception) { }
        try { vCodec.release() } catch (ignored: Exception) { }
        try { aCodec?.stop() } catch (ignored: Exception) { }
        try { aCodec?.release() } catch (ignored: Exception) { }
        try { audioRecord?.release() } catch (ignored: Exception) { }
        try { inputSurface.release() } catch (ignored: Exception) { }
    }

    companion object {
        private const val TAG = "UltraCamRec"
        private const val SAMPLE_RATE = 44100

        /** Подбирает размер, который принимает кодек (выравнивание), сохраняя пропорции. */
        fun pickEncoderSize(w: Int, h: Int): IntArray {
            try {
                val list = android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS)
                var best: MediaCodecInfo.VideoCapabilities? = null
                for (info in list.codecInfos) {
                    if (!info.isEncoder) continue
                    if (!info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) }) continue
                    best = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
                    break
                }
                if (best != null) {
                    val wa = max(2, best.widthAlignment)
                    val ha = max(2, best.heightAlignment)
                    var cw = w
                    var ch = h
                    for (i in 0 until 8) {
                        val aw = max(wa, cw / wa * wa)
                        val ah = max(ha, ch / ha * ha)
                        if (best.isSizeSupported(aw, ah)) return intArrayOf(aw, ah)
                        cw = (cw * 0.85f).toInt()
                        ch = (ch * 0.85f).toInt()
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "pickEncoderSize", t)
            }
            return intArrayOf(max(2, w / 2 * 2), max(2, h / 2 * 2))
        }
    }
}
