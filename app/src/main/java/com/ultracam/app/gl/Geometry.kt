package com.ultracam.app.gl

import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Откуда в кадре камеры берётся выходное изображение.
 * rotation — поворот ПО ЧАСОВОЙ, который нужен, чтобы кадр сенсора встал «вертикально» (как JPEG_ORIENTATION).
 */
class Geometry(
    val outW: Int,
    val outH: Int,
    val camW: Int,
    val camH: Int,
    val rotation: Int,
    val mirror: Boolean,
    val cropW: Float,
    val cropH: Float,
    /** Поворот «как у JPEG_ORIENTATION» (сенсор + положение телефона), без поправок на ROTATE_AND_CROP. Нужен для EXIF/DNG. */
    val shapeRotation: Int = rotation
) {
    /** Угол в выходном кадре (u,v в 0..1, v вверх) -> координаты в потоке камеры (0..1, y вверх). */
    fun outputToStream(u: Float, v: Float): FloatArray {
        val px = (u - 0.5f) * cropW * (if (mirror) -1f else 1f)
        val py = (v - 0.5f) * cropH
        val th = Math.toRadians(rotation.toDouble())
        val c = cos(th).toFloat()
        val s = sin(th).toFloat()
        val qx = px * c - py * s
        val qy = px * s + py * c
        return floatArrayOf(qx / camW + 0.5f, qy / camH + 0.5f)
    }

    fun ingestUv(): FloatArray {
        val xs = floatArrayOf(0f, 1f, 0f, 1f)
        val ys = floatArrayOf(0f, 0f, 1f, 1f)
        val out = FloatArray(8)
        for (i in 0 until 4) {
            val q = outputToStream(xs[i], ys[i])
            out[i * 2] = q[0]
            out[i * 2 + 1] = q[1]
        }
        return out
    }
}

class FrameInput(val oesTex: Int, val texMat: FloatArray, val geometry: Geometry)

object ViewportMath {
    /**
     * Вписывает контент cw×ch в область area = [left, top, right, bottom] (пиксели вида, ось Y сверху).
     * Возвращает [left, top, width, height] прямоугольника с кадром (Y сверху).
     */
    fun contentRect(area: IntArray, cw: Int, ch: Int, topAlign: Boolean = true): IntArray {
        val aw = area[2] - area[0]
        val ah = area[3] - area[1]
        if (cw <= 0 || ch <= 0 || aw <= 0 || ah <= 0) return intArrayOf(area[0], area[1], aw, ah)
        val s = min(aw.toFloat() / cw, ah.toFloat() / ch)
        val w = (cw * s).toInt()
        val h = (ch * s).toInt()
        val top = if (topAlign) area[1] else area[1] + (ah - h) / 2
        return intArrayOf(area[0] + (aw - w) / 2, top, w, h)
    }
}
