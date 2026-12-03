package com.ultracam.app.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

object Ui {
    var density = 1f
    val ACCENT: Int = Color.rgb(255, 90, 54)
    val PANEL: Int = Color.argb(205, 10, 10, 12)
    val CHIP: Int = Color.argb(255, 38, 38, 42)
    val TEXT: Int = Color.rgb(238, 238, 240)
    val DIM: Int = Color.rgb(150, 150, 158)

    fun init(ctx: Context) {
        density = ctx.resources.displayMetrics.density
    }

    fun dp(v: Float): Int = (v * density + 0.5f).toInt()
    fun dp(v: Int): Int = dp(v.toFloat())

    fun rounded(color: Int, radiusDp: Float, strokeColor: Int = 0, strokeDp: Float = 0f): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.RECTANGLE
        g.setColor(color)
        g.cornerRadius = radiusDp * density
        if (strokeDp > 0f) g.setStroke(dp(strokeDp), strokeColor)
        return g
    }

    fun roundedTop(color: Int, radiusDp: Float): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.RECTANGLE
        g.setColor(color)
        val r = radiusDp * density
        g.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        return g
    }

    fun text(ctx: Context, s: String, sizeSp: Float, color: Int = TEXT, bold: Boolean = false): TextView {
        val t = TextView(ctx)
        t.text = s
        t.textSize = sizeSp
        t.setTextColor(color)
        if (bold) t.setTypeface(t.typeface, android.graphics.Typeface.BOLD)
        return t
    }

    fun rotateTo(v: View, target: Float) {
        val cur = v.rotation
        val delta = (((target - cur) % 360f) + 540f) % 360f - 180f
        v.animate().rotation(cur + delta).setDuration(220).start()
    }
}

/** Иконки, нарисованные Canvas-ом (без внешних ресурсов). */
class IconView(ctx: Context, private val type: Int) : View(ctx) {
    var active = false
        set(v) {
            field = v
            invalidate()
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val s = min(w, h)
        c.save()
        c.translate((w - s) / 2f, (h - s) / 2f)
        p.reset()
        p.isAntiAlias = true
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.075f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = if (active) Ui.ACCENT else Color.WHITE
        when (type) {
            TORCH -> {
                path.reset()
                path.moveTo(0.58f * s, 0.08f * s)
                path.lineTo(0.28f * s, 0.54f * s)
                path.lineTo(0.50f * s, 0.54f * s)
                path.lineTo(0.42f * s, 0.92f * s)
                path.lineTo(0.74f * s, 0.42f * s)
                path.lineTo(0.52f * s, 0.42f * s)
                path.close()
                if (active) p.style = Paint.Style.FILL_AND_STROKE
                c.drawPath(path, p)
            }
            SETTINGS -> {
                c.drawCircle(0.5f * s, 0.5f * s, 0.17f * s, p)
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    val ca = cos(a).toFloat()
                    val sa = sin(a).toFloat()
                    c.drawLine(
                        (0.5f + ca * 0.27f) * s, (0.5f + sa * 0.27f) * s,
                        (0.5f + ca * 0.40f) * s, (0.5f + sa * 0.40f) * s, p
                    )
                }
            }
            FLIP -> {
                val r = RectF(0.2f * s, 0.2f * s, 0.8f * s, 0.8f * s)
                c.drawArc(r, 205f, 115f, false, p)
                c.drawArc(r, 25f, 115f, false, p)
                head(c, s, 205f + 115f)
                head(c, s, 25f + 115f)
            }
            PHOTO -> {
                c.drawRoundRect(RectF(0.12f * s, 0.28f * s, 0.88f * s, 0.80f * s), 0.08f * s, 0.08f * s, p)
                c.drawCircle(0.5f * s, 0.54f * s, 0.14f * s, p)
                c.drawLine(0.36f * s, 0.20f * s, 0.64f * s, 0.20f * s, p)
            }
            VIDEO -> {
                c.drawRoundRect(RectF(0.10f * s, 0.30f * s, 0.62f * s, 0.74f * s), 0.07f * s, 0.07f * s, p)
                path.reset()
                path.moveTo(0.68f * s, 0.50f * s)
                path.lineTo(0.90f * s, 0.34f * s)
                path.lineTo(0.90f * s, 0.70f * s)
                path.close()
                c.drawPath(path, p)
            }
            DOWN -> {
                path.reset()
                path.moveTo(0.25f * s, 0.38f * s)
                path.lineTo(0.50f * s, 0.63f * s)
                path.lineTo(0.75f * s, 0.38f * s)
                c.drawPath(path, p)
            }
            SLIDERS -> {
                val ys = floatArrayOf(0.28f, 0.50f, 0.72f)
                val ks = floatArrayOf(0.34f, 0.66f, 0.46f)
                for (i in 0 until 3) {
                    c.drawLine(0.14f * s, ys[i] * s, 0.86f * s, ys[i] * s, p)
                }
                p.style = Paint.Style.FILL
                for (i in 0 until 3) {
                    c.drawCircle(ks[i] * s, ys[i] * s, 0.075f * s, p)
                }
            }
            RESET -> {
                val r = RectF(0.2f * s, 0.2f * s, 0.8f * s, 0.8f * s)
                c.drawArc(r, -50f, 270f, false, p)
                head(c, s, -50f + 270f)
            }
            GRID -> {
                c.drawRect(RectF(0.14f * s, 0.14f * s, 0.86f * s, 0.86f * s), p)
                c.drawLine(0.38f * s, 0.14f * s, 0.38f * s, 0.86f * s, p)
                c.drawLine(0.62f * s, 0.14f * s, 0.62f * s, 0.86f * s, p)
                c.drawLine(0.14f * s, 0.38f * s, 0.86f * s, 0.38f * s, p)
                c.drawLine(0.14f * s, 0.62f * s, 0.86f * s, 0.62f * s, p)
            }
        }
        c.restore()
    }

    /** Стрелка на конце дуги, нарисованной по часовой стрелке. */
    private fun head(c: Canvas, s: Float, endDeg: Float) {
        val a = Math.toRadians(endDeg.toDouble())
        val ca = cos(a).toFloat()
        val sa = sin(a).toFloat()
        val rad = 0.30f * s
        val px = 0.5f * s + ca * rad
        val py = 0.5f * s + sa * rad
        val tx = -sa
        val ty = ca
        val len = 0.13f * s
        val wid = 0.08f * s
        val saved = p.style
        p.style = Paint.Style.FILL
        path.reset()
        path.moveTo(px + tx * len, py + ty * len)
        path.lineTo(px + ca * wid, py + sa * wid)
        path.lineTo(px - ca * wid, py - sa * wid)
        path.close()
        c.drawPath(path, p)
        p.style = saved
    }

    companion object {
        const val TORCH = 0
        const val SETTINGS = 1
        const val FLIP = 2
        const val PHOTO = 3
        const val VIDEO = 4
        const val DOWN = 5
        const val SLIDERS = 6
        const val RESET = 7
        const val GRID = 8
    }
}

/** Большая круглая кнопка затвора / записи. */
class ShutterView(ctx: Context) : View(ctx) {
    var video = false
        set(v) {
            field = v
            invalidate()
        }
    var recording = false
        set(v) {
            field = v
            invalidate()
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f - Ui.dp(3)
        p.reset()
        p.isAntiAlias = true
        p.style = Paint.Style.STROKE
        p.strokeWidth = Ui.dp(4).toFloat()
        p.color = Color.WHITE
        c.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.FILL
        val k = if (isPressed) 0.82f else 1f
        if (video) {
            p.color = Color.rgb(235, 40, 40)
            if (recording) {
                val h = r * 0.46f * k
                c.drawRoundRect(RectF(cx - h, cy - h, cx + h, cy + h), h * 0.3f, h * 0.3f, p)
            } else {
                c.drawCircle(cx, cy, r * 0.74f * k, p)
            }
        } else {
            p.color = Color.WHITE
            c.drawCircle(cx, cy, r * 0.76f * k, p)
        }
    }
}

/** Кольцо фокуса, появляется по тапу. */
class FocusRingView(ctx: Context) : View(ctx) {
    private var cx = 0f
    private var cy = 0f
    private var t = 1f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var anim: ValueAnimator? = null

    init {
        isClickable = false
        isFocusable = false
    }

    fun show(x: Float, y: Float) {
        cx = x
        cy = y
        anim?.cancel()
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 1100
        a.addUpdateListener {
            t = it.animatedValue as Float
            invalidate()
        }
        anim = a
        a.start()
    }

    override fun onDraw(c: Canvas) {
        if (t >= 1f) return
        val scale = 1.35f - 0.35f * min(1f, t * 4f)
        val alpha = if (t < 0.7f) 1f else 1f - (t - 0.7f) / 0.3f
        val r = Ui.dp(34) * scale
        p.reset()
        p.isAntiAlias = true
        p.style = Paint.Style.STROKE
        p.strokeWidth = Ui.dp(2).toFloat()
        p.color = Color.argb((255 * alpha).toInt(), 255, 214, 74)
        c.drawCircle(cx, cy, r, p)
        val tick = Ui.dp(7).toFloat()
        c.drawLine(cx, cy - r, cx, cy - r + tick, p)
        c.drawLine(cx, cy + r, cx, cy + r - tick, p)
        c.drawLine(cx - r, cy, cx - r + tick, cy, p)
        c.drawLine(cx + r, cy, cx + r - tick, cy, p)
    }
}

/** Сетка 3×3 по границам кадра. */
class GridView(ctx: Context) : View(ctx) {
    private var l = 0f
    private var t = 0f
    private var r = 0f
    private var b = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        isClickable = false
        isFocusable = false
        p.color = Color.argb(110, 255, 255, 255)
        p.strokeWidth = 1f * Ui.density
    }

    fun setRect(left: Int, top: Int, w: Int, h: Int) {
        l = left.toFloat()
        t = top.toFloat()
        r = (left + w).toFloat()
        b = (top + h).toFloat()
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        if (r <= l || b <= t) return
        val w = r - l
        val h = b - t
        for (i in 1..2) {
            c.drawLine(l + w * i / 3f, t, l + w * i / 3f, b, p)
            c.drawLine(l, t + h * i / 3f, r, t + h * i / 3f, p)
        }
    }
}

/** Мини-превью цветового характера профиля (тень / середина / свет). */
class SwatchView(ctx: Context) : View(ctx) {
    var colors: IntArray = intArrayOf(Color.BLACK, Color.GRAY, Color.WHITE)
        set(v) {
            field = v
            rebuild()
            invalidate()
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()

    private fun rebuild() {
        if (width > 0 && height > 0) {
            p.shader = LinearGradient(
                0f, height.toFloat(), width.toFloat(), 0f, colors, floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
            )
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        rebuild()
        clip.reset()
        val rad = Ui.dp(8).toFloat()
        clip.addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), rad, rad, Path.Direction.CW)
    }

    override fun onDraw(c: Canvas) {
        c.save()
        c.clipPath(clip)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        c.restore()
    }
}

/** Карточка профиля / сцены в ленте. */
class LookCard(ctx: Context, title: String, sub: String, swatch: IntArray?) : LinearLayout(ctx) {
    private val nameView: TextView

    init {
        orientation = VERTICAL
        setPadding(Ui.dp(5), Ui.dp(5), Ui.dp(5), Ui.dp(5))
        val sw = SwatchView(ctx)
        if (swatch != null) sw.colors = swatch else sw.colors = intArrayOf(Color.rgb(40, 40, 44), Color.rgb(70, 70, 76), Color.rgb(110, 110, 118))
        addView(sw, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(34)))
        nameView = Ui.text(ctx, title, 11.5f, Ui.TEXT, true)
        nameView.maxLines = 2
        nameView.setPadding(0, Ui.dp(4), 0, 0)
        addView(nameView, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (sub.isNotEmpty()) {
            val s = Ui.text(ctx, sub, 9.5f, Ui.DIM)
            s.maxLines = 1
            addView(s, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        setSelectedCard(false)
    }

    fun setSelectedCard(sel: Boolean) {
        background = if (sel) Ui.rounded(Color.argb(255, 34, 30, 30), 12f, Ui.ACCENT, 2f)
        else Ui.rounded(Ui.CHIP, 12f)
    }
}

enum class PKind { SLIDER, TOGGLE, ACTION }

/** Параметр для «рельсы»: ползунок, переключатель или действие. */
class Param(
    val title: String,
    val kind: PKind,
    val min: Float = 0f,
    val max: Float = 1f,
    val get: () -> Float = { 0f },
    val set: (Float) -> Unit = { },
    val label: (Float) -> String = { "" },
    val active: () -> Boolean = { false }
)

/** Ряд «пилюль» параметров + один большой ползунок выбранного параметра. */
class ParamRail(ctx: Context, private val changed: () -> Unit) : LinearLayout(ctx) {
    private val scroll = HorizontalScrollView(ctx)
    private val pillRow = LinearLayout(ctx)
    private val sliderRow = LinearLayout(ctx)
    private val nameText: TextView
    private val seek = SeekBar(ctx)
    private val valueText: TextView
    private var params: List<Param> = emptyList()
    private val pills = ArrayList<TextView>()
    private var sel = 0
    private var syncing = false

    init {
        orientation = VERTICAL
        scroll.isHorizontalScrollBarEnabled = false
        pillRow.orientation = HORIZONTAL
        pillRow.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(8), Ui.dp(4))
        scroll.addView(pillRow, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        sliderRow.orientation = HORIZONTAL
        sliderRow.gravity = Gravity.CENTER_VERTICAL
        sliderRow.setPadding(Ui.dp(14), 0, Ui.dp(14), Ui.dp(4))
        nameText = Ui.text(ctx, "", 12.5f, Ui.TEXT, true)
        nameText.minWidth = Ui.dp(70)
        valueText = Ui.text(ctx, "", 12.5f, Ui.ACCENT, true)
        valueText.minWidth = Ui.dp(64)
        valueText.gravity = Gravity.END
        seek.max = 1000
        seek.progressTintList = ColorStateList.valueOf(Ui.ACCENT)
        seek.thumbTintList = ColorStateList.valueOf(Ui.ACCENT)
        seek.progressBackgroundTintList = ColorStateList.valueOf(Color.argb(120, 255, 255, 255))
        sliderRow.addView(nameText, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        sliderRow.addView(seek, LayoutParams(0, Ui.dp(40), 1f))
        sliderRow.addView(valueText, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(sliderRow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                if (syncing || !fromUser) return
                val p = params.getOrNull(sel) ?: return
                if (p.kind != PKind.SLIDER) return
                val v = p.min + (p.max - p.min) * progress / 1000f
                p.set(v)
                valueText.text = p.label(p.get())
                stylePill(sel)
                changed()
            }

            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
    }

    fun setParams(list: List<Param>, selectIndex: Int) {
        params = list
        sel = selectIndex.coerceIn(0, max(0, list.size - 1))
        pillRow.removeAllViews()
        pills.clear()
        for (i in list.indices) {
            val t = Ui.text(context, list[i].title, 12.5f, Ui.TEXT, true)
            t.setPadding(Ui.dp(13), Ui.dp(7), Ui.dp(13), Ui.dp(7))
            t.setOnClickListener { onPill(i) }
            val lp = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(Ui.dp(3), 0, Ui.dp(3), 0)
            pillRow.addView(t, lp)
            pills.add(t)
        }
        for (i in pills.indices) stylePill(i)
        syncSlider()
    }

    private fun onPill(i: Int) {
        val p = params[i]
        when (p.kind) {
            PKind.SLIDER -> {
                sel = i
                for (k in pills.indices) stylePill(k)
                syncSlider()
            }
            PKind.TOGGLE -> {
                p.set(if (p.get() > 0.5f) 0f else 1f)
                changed()
                for (k in pills.indices) stylePill(k)
                syncSlider()
            }
            PKind.ACTION -> {
                p.set(1f)
                changed()
                refresh()
            }
        }
    }

    private fun stylePill(i: Int) {
        val t = pills.getOrNull(i) ?: return
        val p = params.getOrNull(i) ?: return
        val selected = (i == sel && p.kind == PKind.SLIDER)
        val on = p.active() || (p.kind == PKind.TOGGLE && p.get() > 0.5f)
        if (selected) {
            t.background = Ui.rounded(Ui.ACCENT, 16f)
            t.setTextColor(Color.WHITE)
        } else {
            t.background = Ui.rounded(Ui.CHIP, 16f, if (on) Ui.ACCENT else 0, if (on) 1.5f else 0f)
            t.setTextColor(if (on) Ui.ACCENT else Ui.TEXT)
        }
    }

    private fun syncSlider() {
        val p = params.getOrNull(sel)
        if (p == null || p.kind != PKind.SLIDER) {
            sliderRow.visibility = GONE
            return
        }
        sliderRow.visibility = VISIBLE
        syncing = true
        nameText.text = p.title
        val v = p.get()
        seek.progress = (((v - p.min) / (p.max - p.min)) * 1000f).toInt().coerceIn(0, 1000)
        valueText.text = p.label(v)
        syncing = false
    }

    /** Перечитывает значения из состояния (после сброса, смены профиля и т.п.). */
    fun refresh() {
        for (i in pills.indices) stylePill(i)
        syncSlider()
    }
}
