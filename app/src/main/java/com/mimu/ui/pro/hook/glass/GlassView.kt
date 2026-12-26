package com.mimu.ui.pro.hook.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.view.Surface
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.Message
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import com.mimu.ui.pro.hook.xp.Hook
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * GlassView —— 承载桌面同款 GLES2 液态玻璃 shader 的 TextureView。
 *
 * 不拦截任何触摸事件；独立 GL 线程（EGL14 + GLES20），只在有尺寸/透明参数/
 * 背景变化时重绘，不做 60fps 空转。SurfaceTexture 由 TextureView 自身提供，
 * 渲染结果通过 eglSwapBuffers 回到 TextureView 并合成到状态栏窗口最底层。
 */
internal class GlassView(context: Context) : TextureView(context) {

    data class Params(
        val viewW: Int,
        val viewH: Int,
        val bgOffsetX: Float,
        val bgOffsetY: Float,
        val bgScaleX: Float,
        val bgScaleY: Float,
        val cornerPx: Float,
        val edgePx: Float,
        val alpha: Float,
        val refract: Float,
        val liquid: Float,
        val highlight: Float,
        val topSpec: Float,
        val frosted: Boolean = false,
        val tintR: Float,
        val tintG: Float,
        val tintB: Float,
        val tintA: Float
    )

    private val lock = Any()
    private var glThread: HandlerThread? = null
    private var glHandler: Handler? = null
    @Volatile private var pendingParams: Params? = null
    @Volatile private var pendingBitmap: Bitmap? = null
    @Volatile private var released = false

    // 以下字段只在 GL 线程访问
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var windowSurface: Surface? = null
    private var program = 0
    private var bgTex = 0
    private var bgTexW = 1
    private var bgTexH = 1
    private var aPos = -1
    private var aUv = -1
    private var aBgOS = -1
    private var aVSCE = -1
    private var aAlpha = -1
    private var uBgTex = -1
    private var uBgTexel = -1
    private var uRefract = -1
    private var uLiquid = -1
    private var uHighlight = -1
    private var uTint = -1
    private var uTopSpec = -1
    private var uFrosted = -1
    private var vbo: FloatBuffer = ByteBuffer.allocateDirect(6 * 13 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var viewW = 0
    private var viewH = 0

    init {
        isOpaque = false
        isClickable = false
        isFocusable = false
        isLongClickable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        surfaceTextureListener = object : SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                startGl(st, w, h)
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                viewW = w
                viewH = h
                pendingParams?.let { p ->
                    pendingParams = p.copy(viewW = w, viewH = h)
                }
                scheduleRender()
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                stopGl()
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent?): Boolean = false
    override fun onTouchEvent(event: MotionEvent?): Boolean = false

    fun updateParams(p: Params) {
        pendingParams = p.copy(viewW = viewW.coerceAtLeast(p.viewW), viewH = viewH.coerceAtLeast(p.viewH))
        scheduleRender()
    }

    fun submitBackground(bitmap: Bitmap) {
        synchronized(lock) {
            pendingBitmap?.let { old -> if (old !== bitmap && !old.isRecycled) old.recycle() }
            pendingBitmap = bitmap
        }
        scheduleRender()
    }

    private fun startGl(st: SurfaceTexture, w: Int, h: Int) {
        released = false
        viewW = w
        viewH = h
        stopGl()
        val t = HandlerThread("MIMULiquidGlass", -4)
        t.start()
        glThread = t
        glHandler = object : Handler(t.looper) {
            override fun handleMessage(msg: Message) {
                try {
                    when (msg.what) {
                        MSG_INIT -> initGl(st, w, h)
                        MSG_RENDER -> renderFrame()
                        MSG_RELEASE -> releaseGl()
                    }
                } catch (t: Throwable) {
                    Hook.log("$TAG: gl msg ${msg.what} failed: ${t.javaClass.simpleName}: ${t.message}")
                }
            }
        }
        glHandler?.sendMessage(glHandler!!.obtainMessage(MSG_INIT, w, h, st))
    }

    private fun scheduleRender() {
        val h = glHandler ?: return
        h.removeMessages(MSG_RENDER)
        h.sendEmptyMessage(MSG_RENDER)
    }

    private fun stopGl() {
        val h = glHandler
        val t = glThread
        glHandler = null
        glThread = null
        if (h == null || t == null) return
        val latch = CountDownLatch(1)
        h.post {
            try { releaseGl() } catch (_: Throwable) {}
            latch.countDown()
            t.quitSafely()
        }
        try { latch.await(300, TimeUnit.MILLISECONDS) } catch (_: Throwable) {}
        if (t.isAlive) t.quit()
    }

    private fun initGl(st: SurfaceTexture, w: Int, h: Int) {
        viewW = w
        viewH = h
        val dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (dpy == EGL14.EGL_NO_DISPLAY) throw RuntimeException("eglGetDisplay failed")
        val ver = IntArray(2)
        if (!EGL14.eglInitialize(dpy, ver, 0, ver, 1)) throw RuntimeException("eglInitialize failed")
        eglDisplay = dpy
        val cfgAttr = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            // 5 = EGL_PBUFFER_BIT(1) | EGL_WINDOW_BIT(4)，与桌面 C2611u 的配置一致
            EGL14.EGL_SURFACE_TYPE, 5,
            EGL14.EGL_NONE
        )
        val cfgs = arrayOfNulls<EGLConfig>(1)
        val num = IntArray(1)
        if (!EGL14.eglChooseConfig(dpy, cfgAttr, 0, cfgs, 0, 1, num, 0) || num[0] <= 0 || cfgs[0] == null) {
            throw RuntimeException("eglChooseConfig failed")
        }
        val cfg = cfgs[0]!!
        val ctx = EGL14.eglCreateContext(
            dpy, cfg, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
        )
        if (ctx == EGL14.EGL_NO_CONTEXT) throw RuntimeException("eglCreateContext failed")
        eglContext = ctx
        // 与桌面 C2611u 相同：用 Surface 包装 SurfaceTexture 后交给 EGL
        val winSurface = Surface(st)
        windowSurface = winSurface
        val surf = EGL14.eglCreateWindowSurface(dpy, cfg, winSurface, intArrayOf(EGL14.EGL_NONE), 0)
        if (surf == EGL14.EGL_NO_SURFACE) throw RuntimeException("eglCreateWindowSurface failed")
        eglSurface = surf
        if (!EGL14.eglMakeCurrent(dpy, surf, surf, ctx)) throw RuntimeException("eglMakeCurrent failed")
        EGL14.eglSwapInterval(dpy, 0)
        buildProgram()
        Hook.log("$TAG: EGL ready ${w}x$h program=$program")
        scheduleRender()
    }

    private fun loadShader(type: Int, src: String): Int {
        val sh = GLES20.glCreateShader(type)
        GLES20.glShaderSource(sh, src)
        GLES20.glCompileShader(sh)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(sh, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(sh)
            GLES20.glDeleteShader(sh)
            throw RuntimeException("shader compile failed: $log")
        }
        return sh
    }

    private fun buildProgram() {
        val vs = loadShader(GLES20.GL_VERTEX_SHADER, GlassShaders.VERT)
        val fs = loadShader(GLES20.GL_FRAGMENT_SHADER, GlassShaders.FRAG)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(p)
            GLES20.glDeleteProgram(p)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            throw RuntimeException("program link failed: $log")
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        program = p
        aPos = GLES20.glGetAttribLocation(p, "aPos")
        aUv = GLES20.glGetAttribLocation(p, "aUv")
        aBgOS = GLES20.glGetAttribLocation(p, "aBgOS")
        aVSCE = GLES20.glGetAttribLocation(p, "aVSCE")
        aAlpha = GLES20.glGetAttribLocation(p, "aAlpha")
        uBgTex = GLES20.glGetUniformLocation(p, "uBgTex")
        uBgTexel = GLES20.glGetUniformLocation(p, "uBgTexel")
        uRefract = GLES20.glGetUniformLocation(p, "uRefract")
        uLiquid = GLES20.glGetUniformLocation(p, "uLiquid")
        uHighlight = GLES20.glGetUniformLocation(p, "uHighlight")
        uTint = GLES20.glGetUniformLocation(p, "uTint")
        uTopSpec = GLES20.glGetUniformLocation(p, "uTopSpec")
        uFrosted = GLES20.glGetUniformLocation(p, "uFrosted")
    }

    private fun uploadBackground(bmp: Bitmap) {
        if (bgTex == 0) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            bgTex = ids[0]
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bgTex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        bgTexW = bmp.width.coerceAtLeast(1)
        bgTexH = bmp.height.coerceAtLeast(1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        if (!bmp.isRecycled) bmp.recycle()
    }

    private fun renderFrame() {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE) return
        val bmp = synchronized(lock) {
            val b = pendingBitmap
            pendingBitmap = null
            b
        }
        if (bmp != null) uploadBackground(bmp)
        val w = if (viewW > 0) viewW else width
        val h = if (viewH > 0) viewH else height
        if (w <= 0 || h <= 0) return
        val p = pendingParams
        GLES20.glViewport(0, 0, w, h)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (p != null && p.alpha > 0.001f && bgTex != 0 && program != 0) {
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFuncSeparate(
                GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA,
                GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA
            )
            GLES20.glUseProgram(program)
            fillQuad(p)
            vbo.position(0)
            val stride = 13 * 4
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, stride, vbo)
            vbo.position(2)
            GLES20.glEnableVertexAttribArray(aUv)
            GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, stride, vbo)
            vbo.position(4)
            GLES20.glEnableVertexAttribArray(aBgOS)
            GLES20.glVertexAttribPointer(aBgOS, 4, GLES20.GL_FLOAT, false, stride, vbo)
            vbo.position(8)
            GLES20.glEnableVertexAttribArray(aVSCE)
            GLES20.glVertexAttribPointer(aVSCE, 4, GLES20.GL_FLOAT, false, stride, vbo)
            vbo.position(12)
            GLES20.glEnableVertexAttribArray(aAlpha)
            GLES20.glVertexAttribPointer(aAlpha, 1, GLES20.GL_FLOAT, false, stride, vbo)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bgTex)
            GLES20.glUniform1i(uBgTex, 0)
            GLES20.glUniform2f(uBgTexel, 1f / bgTexW, 1f / bgTexH)
            GLES20.glUniform1f(uRefract, p.refract)
            GLES20.glUniform1f(uLiquid, p.liquid)
            GLES20.glUniform1f(uHighlight, p.highlight)
            GLES20.glUniform4f(uTint, p.tintR, p.tintG, p.tintB, p.tintA)
            GLES20.glUniform1f(uTopSpec, p.topSpec)
            GLES20.glUniform1f(uFrosted, if (p.frosted) 1f else 0f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
            GLES20.glDisableVertexAttribArray(aPos)
            GLES20.glDisableVertexAttribArray(aUv)
            GLES20.glDisableVertexAttribArray(aBgOS)
            GLES20.glDisableVertexAttribArray(aVSCE)
            GLES20.glDisableVertexAttribArray(aAlpha)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        }
        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        postInvalidate()
    }

    private fun fillQuad(p: Params) {
        vbo.clear()
        // 顶点顺序: 左上, 左下, 右上, 右上, 左下, 右下; uv 的 v=0 对应位图第一行(顶部)
        val clip = floatArrayOf(
            -1f, 1f, 0f, 0f,
            -1f, -1f, 0f, 1f,
            1f, 1f, 1f, 0f,
            1f, 1f, 1f, 0f,
            -1f, -1f, 0f, 1f,
            1f, -1f, 1f, 1f
        )
        var i = 0
        while (i < clip.size) {
            vbo.put(clip[i]); vbo.put(clip[i + 1])
            vbo.put(clip[i + 2]); vbo.put(clip[i + 3])
            vbo.put(p.bgOffsetX); vbo.put(p.bgOffsetY); vbo.put(p.bgScaleX); vbo.put(p.bgScaleY)
            vbo.put(p.viewW.toFloat()); vbo.put(p.viewH.toFloat()); vbo.put(p.cornerPx); vbo.put(p.edgePx)
            vbo.put(p.alpha)
            i += 4
        }
        vbo.position(0)
    }

    private fun releaseGl() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            try {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            } catch (_: Throwable) {}
            if (bgTex != 0) { try { GLES20.glDeleteTextures(1, intArrayOf(bgTex), 0) } catch (_: Throwable) {}; bgTex = 0 }
            if (program != 0) { try { GLES20.glDeleteProgram(program) } catch (_: Throwable) {}; program = 0 }
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                try { EGL14.eglDestroySurface(eglDisplay, eglSurface) } catch (_: Throwable) {}
                eglSurface = EGL14.EGL_NO_SURFACE
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                try { EGL14.eglDestroyContext(eglDisplay, eglContext) } catch (_: Throwable) {}
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            try { EGL14.eglTerminate(eglDisplay) } catch (_: Throwable) {}
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
        try {
            windowSurface?.release()
        } catch (_: Throwable) {}
        windowSurface = null
        synchronized(lock) {
            pendingBitmap?.let { if (!it.isRecycled) it.recycle() }
            pendingBitmap = null
        }
    }

    fun releaseView() {
        released = true
        stopGl()
    }

    override fun onDetachedFromWindow() {
        try { releaseView() } catch (_: Throwable) {}
        super.onDetachedFromWindow()
    }

    companion object {
        private const val TAG = "MIMUPro/Glass"
        private const val MSG_INIT = 1
        private const val MSG_RENDER = 2
        private const val MSG_RELEASE = 3
    }
}
