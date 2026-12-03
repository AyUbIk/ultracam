package com.ultracam.app.gl

import android.opengl.GLES20
import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

object GlUtil {
    const val TAG = "UltraCamGL"

    fun checkError(where: String) {
        val e = GLES20.glGetError()
        if (e != GLES20.GL_NO_ERROR) Log.w(TAG, "$where: glError 0x" + Integer.toHexString(e))
    }

    fun newTexture(): Int {
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        return t[0]
    }

    fun deleteTexture(id: Int) {
        if (id != 0) GLES20.glDeleteTextures(1, intArrayOf(id), 0)
    }
}

/** Что умеет GPU: поддержка half-float рендера и максимальный размер текстуры. */
object GlCaps {
    var hdr = false
    var maxTex = 4096
    var rendererName = ""

    fun detect() {
        val m = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, m, 0)
        if (m[0] > 0) maxTex = m[0]
        rendererName = (GLES20.glGetString(GLES20.GL_RENDERER) ?: "") + " / " + (GLES20.glGetString(GLES20.GL_VERSION) ?: "")
        // проверяем реально: можно ли рендерить в RGBA16F
        while (GLES20.glGetError() != GLES20.GL_NO_ERROR) { /* очистка */ }
        hdr = try {
            val f = Fbo(8, 8, true, false)
            val ok = GLES20.glGetError() == GLES20.GL_NO_ERROR
            f.release()
            ok
        } catch (t: Throwable) {
            false
        }
        while (GLES20.glGetError() != GLES20.GL_NO_ERROR) { /* очистка */ }
        Log.i(GlUtil.TAG, "GPU: $rendererName, hdr=$hdr, maxTex=$maxTex")
    }
}

class Program(val name: String, vsSrc: String, fsSrc: String) {
    val id: Int
    private val locs = HashMap<String, Int>()

    init {
        val v = compile(GLES20.GL_VERTEX_SHADER, vsSrc, "$name.vert")
        val f = compile(GLES20.GL_FRAGMENT_SHADER, fsSrc, "$name.frag")
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, v)
        GLES20.glAttachShader(p, f)
        GLES20.glBindAttribLocation(p, 0, "aPos")
        GLES20.glBindAttribLocation(p, 1, "aUv")
        GLES20.glLinkProgram(p)
        val st = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, st, 0)
        if (st[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(p)
            GLES20.glDeleteProgram(p)
            throw RuntimeException("Link $name: $log")
        }
        GLES20.glDeleteShader(v)
        GLES20.glDeleteShader(f)
        id = p
    }

    private fun compile(type: Int, src: String, label: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val st = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, st, 0)
        if (st[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(s)
            GLES20.glDeleteShader(s)
            throw RuntimeException("Compile $label: $log")
        }
        return s
    }

    fun use() { GLES20.glUseProgram(id) }

    private fun loc(n: String): Int {
        var l = locs[n]
        if (l == null) {
            l = GLES20.glGetUniformLocation(id, n)
            locs[n] = l
        }
        return l
    }

    fun i1(n: String, v: Int) { GLES20.glUniform1i(loc(n), v) }
    fun f1(n: String, v: Float) { GLES20.glUniform1f(loc(n), v) }
    fun f2(n: String, a: Float, b: Float) { GLES20.glUniform2f(loc(n), a, b) }
    fun f3(n: String, a: Float, b: Float, c: Float) { GLES20.glUniform3f(loc(n), a, b, c) }
    fun mat4(n: String, m: FloatArray) { GLES20.glUniformMatrix4fv(loc(n), 1, false, m, 0) }

    fun release() { GLES20.glDeleteProgram(id) }
}

/** Цветовой буфер: текстура + FBO. hdr = RGBA16F, иначе RGBA8. */
class Fbo(val w: Int, val h: Int, val hdr: Boolean, val mip: Boolean) {
    var tex = 0
        private set
    private var fbo = 0

    init {
        tex = GlUtil.newTexture()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        if (hdr) {
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, w, h, 0,
                GLES20.GL_RGBA, GLES30.GL_HALF_FLOAT, null
            )
        } else {
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null
            )
        }
        val minF = if (mip) GLES20.GL_LINEAR_MIPMAP_LINEAR else GLES20.GL_LINEAR
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, minF)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        val f = IntArray(1)
        GLES20.glGenFramebuffers(1, f, 0)
        fbo = f[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex, 0
        )
        val st = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        if (st != GLES20.GL_FRAMEBUFFER_COMPLETE) {
            release()
            throw RuntimeException("FBO ${w}x$h hdr=$hdr incomplete: 0x" + Integer.toHexString(st))
        }
    }

    fun bind() {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glViewport(0, 0, w, h)
    }

    fun genMips() {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
    }

    fun clear(r: Float, g: Float, b: Float, a: Float) {
        bind()
        GLES20.glClearColor(r, g, b, a)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }

    fun release() {
        if (fbo != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        GlUtil.deleteTexture(tex)
        fbo = 0
        tex = 0
    }
}

/** Прямоугольник из 4 вершин (triangle strip): позиции фиксированы, UV меняются. */
class Quad {
    private val vbo: Int
    private val data = FloatArray(16)
    private val buf: FloatBuffer =
        ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        val b = IntArray(1)
        GLES20.glGenBuffers(1, b, 0)
        vbo = b[0]
        setUv(IDENT)
    }

    fun setUv(uv: FloatArray) {
        for (i in 0 until 4) {
            data[i * 4] = POS[i * 2]
            data[i * 4 + 1] = POS[i * 2 + 1]
            data[i * 4 + 2] = uv[i * 2]
            data[i * 4 + 3] = uv[i * 2 + 1]
        }
        buf.clear()
        buf.put(data)
        buf.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, 64, buf, GLES20.GL_DYNAMIC_DRAW)
    }

    fun draw() {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 16, 0)
        GLES20.glEnableVertexAttribArray(1)
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 16, 8)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    fun release() {
        GLES20.glDeleteBuffers(1, intArrayOf(vbo), 0)
    }

    companion object {
        private val POS = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val IDENT = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
        /** Для битмапа: строка 0 сверху, поэтому переворачиваем по вертикали. */
        val FLIP_Y = floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f)

        /**
         * Раскладка UV при показе «вертикального» кадра на экран, повёрнутом на k*90° против часовой.
         * Порядок вершин: левый-нижний, правый-нижний, левый-верхний, правый-верхний.
         */
        fun rotated(deg: Int): FloatArray = when (((deg % 360) + 360) % 360) {
            90 -> floatArrayOf(0f, 1f, 0f, 0f, 1f, 1f, 1f, 0f)
            180 -> floatArrayOf(1f, 1f, 0f, 1f, 1f, 0f, 0f, 0f)
            270 -> floatArrayOf(1f, 0f, 1f, 1f, 0f, 0f, 0f, 1f)
            else -> IDENT
        }
    }
}
