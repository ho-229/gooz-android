package app.gooz.android.map.position

import android.graphics.SurfaceTexture
import android.opengl.EGL14.*
import android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES
import android.opengl.GLES20.*
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One ARCore camera texture for both map tracking and the live camera view. */
internal class ArCameraRenderer : AutoCloseable {
    private val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
    private var initialized = false
    private var context = EGL_NO_CONTEXT
    private var idle = EGL_NO_SURFACE
    private var window = EGL_NO_SURFACE
    private lateinit var config: android.opengl.EGLConfig
    private var surface: SurfaceTexture? = null
    private var program = 0
    private val vertices = buffer().apply { put(floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f)); rewind() }
    private val uv = buffer()
    private fun buffer() = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()

    fun open(): Int {
        check(eglInitialize(display, null, 0, null, 0))
        initialized = true
        val choices = arrayOfNulls<android.opengl.EGLConfig>(1)
        check(eglChooseConfig(display, intArrayOf(EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,EGL_SURFACE_TYPE,
            EGL_WINDOW_BIT or EGL_PBUFFER_BIT,EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_NONE),
            0, choices, 0, 1, IntArray(1), 0))
        config = requireNotNull(choices[0])
        context = eglCreateContext(display, config, EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE),0)
        idle = eglCreatePbufferSurface(display, config, intArrayOf(EGL_WIDTH,1,EGL_HEIGHT,1,EGL_NONE),0)
        return current(null) {
            program = glCreateProgram()
            fun attach(type: Int, source: String) {
                val shader = glCreateShader(type)
                glShaderSource(shader,source)
                glCompileShader(shader)
                glAttachShader(program,shader)
                glDeleteShader(shader)
            }
            attach(GL_VERTEX_SHADER,"attribute vec2 pos, uv; varying vec2 tex; void main(){tex=uv;gl_Position=vec4(pos,0.,1.);}")
            attach(GL_FRAGMENT_SHADER,"#extension GL_OES_EGL_image_external : require\nprecision mediump float; uniform samplerExternalOES camera; varying vec2 tex; void main(){gl_FragColor=texture2D(camera,tex);}")
            glBindAttribLocation(program,0,"pos")
            glBindAttribLocation(program,1,"uv")
            glLinkProgram(program)
            val linked = IntArray(1)
            glGetProgramiv(program,GL_LINK_STATUS,linked,0)
            check(linked[0] != 0) { glGetProgramInfoLog(program) }
            val names = IntArray(1)
            glGenTextures(1,names,0)
            glBindTexture(GL_TEXTURE_EXTERNAL_OES,names[0])
            glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_MIN_FILTER,GL_LINEAR)
            glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_MAG_FILTER,GL_LINEAR)
            glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE)
            names[0]
        }
    }

    fun <T> current(target: SurfaceTexture?, work: () -> T): T {
        if (surface !== target) {
            if (window != EGL_NO_SURFACE) eglDestroySurface(display, window)
            window = if (target == null) EGL_NO_SURFACE else eglCreateWindowSurface(display,config,target,intArrayOf(EGL_NONE),0)
            check(target == null || window != EGL_NO_SURFACE)
            surface = target
        }
        val previous = eglGetCurrentContext()
        val draw = eglGetCurrentSurface(EGL_DRAW)
        val read = eglGetCurrentSurface(EGL_READ)
        val oldDisplay = eglGetCurrentDisplay()
        val dest = if (target == null) idle else window
        check(eglMakeCurrent(display,dest,dest,context))
        try { return work() } finally {
            eglMakeCurrent(if (oldDisplay == EGL_NO_DISPLAY) display else oldDisplay,draw,read,previous)
        }
    }

    fun draw(frame: Frame, texture: Int, width: Int, height: Int) {
        frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,vertices,Coordinates2d.TEXTURE_NORMALIZED,uv)
        vertices.rewind()
        uv.rewind()
        glViewport(0,0,width,height)
        glUseProgram(program)
        glActiveTexture(GL_TEXTURE0)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        glBindTexture(GL_TEXTURE_EXTERNAL_OES,texture)
        glEnableVertexAttribArray(0)
        glEnableVertexAttribArray(1)
        glVertexAttribPointer(0,2,GL_FLOAT,false,0,vertices)
        glVertexAttribPointer(1,2,GL_FLOAT,false,0,uv)
        glDrawArrays(GL_TRIANGLE_STRIP,0,4)
        eglSwapBuffers(display,window)
    }

    override fun close() {
        if (!initialized) return
        if (window != EGL_NO_SURFACE) eglDestroySurface(display,window)
        if (idle != EGL_NO_SURFACE) eglDestroySurface(display,idle)
        if (context != EGL_NO_CONTEXT) eglDestroyContext(display,context)
        eglTerminate(display)
    }
}
