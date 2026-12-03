package com.ultracam.app.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Typeface
import android.opengl.GLES20
import android.opengl.GLUtils
import com.ultracam.app.look.OverlayStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** Рисует Canvas-ом экранные надписи камер (PLAY, REC, таймкод, дата) в текстуру для вшивания в кадр. */
class OverlayRenderer {
    private var bmp: Bitmap? = null
    private var canvas: Canvas? = null
    private var tex = 0
    private var w = 0
    private var h = 0
    private var lastKey = ""

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dateFmt = SimpleDateFormat("MMM. d yyyy", Locale.US)
    private val timeFmt = SimpleDateFormat("h:mm a", Locale.US)
    private val digiFmt = SimpleDateFormat("yy MM dd", Locale.US)

    /** Возвращает id текстуры оверлея (premultiplied alpha) или 0, если оверлей не нужен. */
    fun update(
        style: OverlayStyle,
        outW: Int,
        outH: Int,
        recording: Boolean,
        recElapsedMs: Long,
        nowMs: Long
    ): Int {
        if (style == OverlayStyle.NONE) return 0
        val longSide = max(outW, outH)
        val sc = min(1f, 1280f / longSide)
        val ow = max(64, (outW * sc).toInt())
        val oh = max(64, (outH * sc).toInt())
        var forceRedraw = false
        if (bmp == null || ow != w || oh != h) {
            bmp?.recycle()
            val b = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
            bmp = b
            canvas = Canvas(b)
            w = ow
            h = oh
            forceRedraw = true
        }
        val blink = (nowMs / 500L) % 2L == 0L
        val sec = if (recording) recElapsedMs / 1000L else nowMs / 1000L
        val key = "$style|$ow|$oh|$recording|$sec|$blink"
        if (key == lastKey && !forceRedraw && tex != 0) return tex
        lastKey = key

        val b = bmp ?: return 0
        val c = canvas ?: return 0
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        draw(c, style, recording, recElapsedMs, nowMs, blink)

        if (tex == 0) {
            tex = GlUtil.newTexture()
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
        return tex
    }

    private fun text(
        c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int,
        align: Paint.Align, bold: Boolean = true
    ) {
        paint.reset()
        paint.isAntiAlias = true
        paint.typeface = Typeface.create(Typeface.MONOSPACE, if (bold) Typeface.BOLD else Typeface.NORMAL)
        paint.textSize = size
        paint.textAlign = align
        paint.color = color
        paint.setShadowLayer(size * 0.10f, size * 0.07f, size * 0.07f, Color.BLACK)
        c.drawText(s, x, y, paint)
    }

    private fun timecode(ms: Long, frames: Boolean): String {
        val total = ms / 1000L
        val hh = total / 3600L
        val mm = (total / 60L) % 60L
        val ss = total % 60L
        return if (frames) {
            val ff = ((ms % 1000L) * 30L / 1000L)
            String.format(Locale.US, "%d:%02d:%02d:%02d", hh, mm, ss, ff)
        } else {
            String.format(Locale.US, "%d:%02d:%02d", hh, mm, ss)
        }
    }

    private fun recDot(c: Canvas, cx: Float, cy: Float, r: Float, on: Boolean) {
        if (!on) return
        fill.reset()
        fill.isAntiAlias = true
        fill.color = Color.rgb(235, 30, 30)
        fill.setShadowLayer(r * 0.5f, 0f, 0f, Color.BLACK)
        c.drawCircle(cx, cy, r, fill)
    }

    private fun battery(c: Canvas, x: Float, y: Float, bw: Float, bh: Float) {
        fill.reset()
        fill.isAntiAlias = true
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = bh * 0.12f
        fill.color = Color.WHITE
        fill.setShadowLayer(bh * 0.1f, bh * 0.05f, bh * 0.05f, Color.BLACK)
        c.drawRect(RectF(x, y, x + bw, y + bh), fill)
        fill.style = Paint.Style.FILL
        c.drawRect(RectF(x + bw, y + bh * 0.3f, x + bw + bh * 0.12f, y + bh * 0.7f), fill)
        c.drawRect(RectF(x + bh * 0.2f, y + bh * 0.2f, x + bw * 0.55f, y + bh * 0.8f), fill)
    }

    private fun triangle(c: Canvas, x: Float, y: Float, s: Float) {
        val p = Path()
        p.moveTo(x, y - s)
        p.lineTo(x + s * 0.9f, y - s * 0.5f)
        p.lineTo(x, y)
        p.close()
        fill.reset()
        fill.isAntiAlias = true
        fill.color = Color.WHITE
        fill.setShadowLayer(s * 0.15f, s * 0.08f, s * 0.08f, Color.BLACK)
        c.drawPath(p, fill)
    }

    private fun draw(c: Canvas, style: OverlayStyle, rec: Boolean, recMs: Long, nowMs: Long, blink: Boolean) {
        val u = min(w, h) / 100f
        val m = 4.5f * u
        val big = 5.2f * u
        val mid = 4.2f * u
        val date = Date(nowMs)
        val d1 = dateFmt.format(date).uppercase(Locale.US)
        val d2 = timeFmt.format(date).uppercase(Locale.US)

        when (style) {
            OverlayStyle.VHS -> {
                triangle(c, m, m + big, big * 0.9f)
                text(c, "PLAY", m + big * 1.3f, m + big, big, Color.WHITE, Paint.Align.LEFT)
                text(c, "SP", w - m, m + big, big, Color.WHITE, Paint.Align.RIGHT)
                text(c, d2, m, h - m - mid * 1.25f, mid, Color.rgb(255, 245, 200), Paint.Align.LEFT)
                text(c, d1, m, h - m, mid, Color.rgb(255, 245, 200), Paint.Align.LEFT)
            }
            OverlayStyle.CAMCORDER -> {
                if (rec) {
                    recDot(c, m + big * 0.45f, m + big * 0.55f, big * 0.42f, blink)
                    text(c, "REC", m + big * 1.2f, m + big, big, Color.WHITE, Paint.Align.LEFT)
                    text(c, timecode(recMs, false), m, m + big * 2.3f, mid, Color.WHITE, Paint.Align.LEFT)
                } else {
                    text(c, "STBY", m, m + big, big, Color.rgb(160, 255, 160), Paint.Align.LEFT)
                }
                battery(c, w - m - big * 2.4f, m + big * 0.1f, big * 2f, big * 0.95f)
                text(c, d1 + "  " + d2, m, h - m, mid, Color.WHITE, Paint.Align.LEFT)
            }
            OverlayStyle.DV -> {
                if (rec) {
                    recDot(c, m + big * 0.45f, m + big * 0.55f, big * 0.42f, blink)
                    text(c, "REC", m + big * 1.2f, m + big, big, Color.WHITE, Paint.Align.LEFT)
                } else {
                    text(c, "STBY", m, m + big, big, Color.WHITE, Paint.Align.LEFT)
                }
                text(c, "SP", w - m, m + big, big, Color.WHITE, Paint.Align.RIGHT)
                text(c, timecode(recMs, true), w / 2f, h - m - mid * 1.25f, mid, Color.WHITE, Paint.Align.CENTER)
                text(c, d1 + "  " + d2, w / 2f, h - m, mid, Color.WHITE, Paint.Align.CENTER)
            }
            OverlayStyle.HI8 -> {
                text(c, if (rec) "REC" else "STBY", m, m + big, big, Color.WHITE, Paint.Align.LEFT)
                if (rec) recDot(c, m + big * 3.1f + big * 0.45f, m + big * 0.55f, big * 0.38f, blink)
                text(c, "Hi8", w - m, m + big, big, Color.WHITE, Paint.Align.RIGHT)
                if (rec) text(c, timecode(recMs, false), m, m + big * 2.3f, mid, Color.WHITE, Paint.Align.LEFT)
                text(c, d1, m, h - m - mid * 1.25f, mid, Color.WHITE, Paint.Align.LEFT)
                text(c, d2, m, h - m, mid, Color.WHITE, Paint.Align.LEFT)
            }
            OverlayStyle.DIGICAM -> {
                val s = "'" + digiFmt.format(date)
                paint.reset()
                paint.isAntiAlias = true
                paint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                paint.textSize = mid * 1.25f
                paint.textAlign = Paint.Align.RIGHT
                paint.color = Color.rgb(255, 140, 20)
                paint.setShadowLayer(mid * 0.5f, 0f, 0f, Color.argb(200, 255, 90, 0))
                c.drawText(s, w - m, h - m, paint)
            }
            OverlayStyle.NONE -> {}
        }
    }

    fun release() {
        GlUtil.deleteTexture(tex)
        tex = 0
        bmp?.recycle()
        bmp = null
        canvas = null
        lastKey = ""
    }
}
