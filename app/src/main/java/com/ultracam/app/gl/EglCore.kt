package com.ultracam.app.gl

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface

/** Один EGL-контекст ES 3.0 и несколько поверхностей (экран, кодек, pbuffer). */
class EglCore {
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null

    init {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) throw RuntimeException("eglGetDisplay failed")
        val ver = IntArray(2)
        if (!EGL14.eglInitialize(display, ver, 0, ver, 1)) throw RuntimeException("eglInitialize failed")
        config = pickConfig()
        val cfg = config ?: throw RuntimeException("Нет подходящего EGL-конфига (нужен OpenGL ES 3.0)")
        val attrs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        context = EGL14.eglCreateContext(display, cfg, EGL14.EGL_NO_CONTEXT, attrs, 0)
        if (context == EGL14.EGL_NO_CONTEXT) {
            throw RuntimeException("eglCreateContext failed: 0x" + Integer.toHexString(EGL14.eglGetError()))
        }
    }

    private fun pickConfig(): EGLConfig? {
        val surfaceTypes = intArrayOf(
            EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_WINDOW_BIT
        )
        val recordable = booleanArrayOf(true, true, false, false)
        for (i in surfaceTypes.indices) {
            val a = ArrayList<Int>()
            a.add(EGL14.EGL_RED_SIZE); a.add(8)
            a.add(EGL14.EGL_GREEN_SIZE); a.add(8)
            a.add(EGL14.EGL_BLUE_SIZE); a.add(8)
            a.add(EGL14.EGL_ALPHA_SIZE); a.add(8)
            a.add(EGL14.EGL_RENDERABLE_TYPE); a.add(EGLExt.EGL_OPENGL_ES3_BIT_KHR)
            a.add(EGL14.EGL_SURFACE_TYPE); a.add(surfaceTypes[i])
            if (recordable[i]) { a.add(EGL_RECORDABLE_ANDROID); a.add(1) }
            a.add(EGL14.EGL_NONE)
            val configs = arrayOfNulls<EGLConfig>(1)
            val n = IntArray(1)
            val ok = EGL14.eglChooseConfig(display, a.toIntArray(), 0, configs, 0, 1, n, 0)
            if (ok && n[0] > 0 && configs[0] != null) return configs[0]
        }
        return null
    }

    fun createWindowSurface(nativeWindow: Any): EGLSurface {
        val s = EGL14.eglCreateWindowSurface(display, config, nativeWindow, intArrayOf(EGL14.EGL_NONE), 0)
        if (s == null || s == EGL14.EGL_NO_SURFACE) {
            throw RuntimeException("eglCreateWindowSurface failed: 0x" + Integer.toHexString(EGL14.eglGetError()))
        }
        return s
    }

    fun createPbuffer(w: Int, h: Int): EGLSurface? {
        val attrs = intArrayOf(EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, h, EGL14.EGL_NONE)
        val s = EGL14.eglCreatePbufferSurface(display, config, attrs, 0)
        return if (s == null || s == EGL14.EGL_NO_SURFACE) null else s
    }

    fun makeCurrent(s: EGLSurface): Boolean = EGL14.eglMakeCurrent(display, s, s, context)

    fun makeCurrentSurfaceless(): Boolean =
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, context)

    fun makeNothingCurrent() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
    }

    fun swap(s: EGLSurface): Boolean = EGL14.eglSwapBuffers(display, s)

    fun setSwapInterval(n: Int) {
        EGL14.eglSwapInterval(display, n)
    }

    fun setPresentationTime(s: EGLSurface, nsecs: Long) {
        EGLExt.eglPresentationTimeANDROID(display, s, nsecs)
    }

    fun destroySurface(s: EGLSurface) {
        EGL14.eglDestroySurface(display, s)
    }

    fun release() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
            EGL14.eglTerminate(display)
        }
        display = EGL14.EGL_NO_DISPLAY
        context = EGL14.EGL_NO_CONTEXT
        config = null
    }

    companion object {
        private const val EGL_RECORDABLE_ANDROID = 0x3142
    }
}
