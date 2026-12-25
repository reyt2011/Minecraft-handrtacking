package com.reyt.minecraftheadtracking

import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.view.Surface
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.core.content.ContextCompat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executor
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** Renders one CameraX texture into both VR eye viewports. */
class StereoPreviewView(context: android.content.Context) : GLSurfaceView(context), GLSurfaceView.Renderer {
    @Volatile private var pending: SurfaceRequest? = null
    private var texture: SurfaceTexture? = null
    private var surface: Surface? = null
    private var oesTexture = 0
    private var program = 0
    private var position = 0
    private var texCoord = 0
    private var matrix = 0
    private var rotationHandle = 0
    private var fitHandle = 0
    private var widthPx = 1
    private var heightPx = 1
    private var bufferWidth = 1280
    private var bufferHeight = 720
    @Volatile private var sensorRotationDegrees = 0
    @Volatile private var userRotationDegrees = 0
    private val texMatrix = FloatArray(16)
    private val vertices: FloatBuffer = ByteBuffer.allocateDirect(20 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(floatArrayOf(-1f,-1f,0f,0f,1f, 1f,-1f,0f,1f,1f, -1f,1f,0f,0f,0f, 1f,1f,0f,1f,0f)); position(0)
    }

    init {
        setEGLContextClientVersion(2)
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
        preserveEGLContextOnPause = true
    }

    val surfaceProvider = Preview.SurfaceProvider { request ->
        pending = request
        queueEvent { attachPending() }
    }

    fun setCameraRotation(degrees: Int) {
        userRotationDegrees = ((degrees % 360) + 360) % 360
        requestRender()
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f,0f,0f,1f)
        program = program(VERTEX, FRAGMENT)
        position = GLES20.glGetAttribLocation(program, "aPosition")
        texCoord = GLES20.glGetAttribLocation(program, "aTexCoord")
        matrix = GLES20.glGetUniformLocation(program, "uTexMatrix")
        rotationHandle = GLES20.glGetUniformLocation(program, "uRotation")
        fitHandle = GLES20.glGetUniformLocation(program, "uFit")
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        oesTexture = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexture)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        texture = SurfaceTexture(oesTexture).apply { setOnFrameAvailableListener { requestRender() } }
        attachPending()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        widthPx = width.coerceAtLeast(1); heightPx = height.coerceAtLeast(1)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val st = texture ?: return
        try { st.updateTexImage(); st.getTransformMatrix(texMatrix) } catch (_: Exception) { return }
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexture)
        GLES20.glUniformMatrix4fv(matrix, 1, false, texMatrix, 0)
        GLES20.glUniform1f(rotationHandle, Math.toRadians(((sensorRotationDegrees + userRotationDegrees) % 360).toDouble()).toFloat())
        val combinedRotation = (sensorRotationDegrees + userRotationDegrees) % 360
        val sourceAspect = if (combinedRotation % 180 != 0) bufferHeight.toFloat() / bufferWidth.toFloat() else bufferWidth.toFloat() / bufferHeight.toFloat()
        val targetAspect = (widthPx / 2f) / heightPx.toFloat()
        val fitX: Float
        val fitY: Float
        if (targetAspect > sourceAspect) {
            fitX = 1f
            fitY = sourceAspect / targetAspect
        } else {
            fitX = targetAspect / sourceAspect
            fitY = 1f
        }
        GLES20.glUniform2f(fitHandle, fitX, fitY)
        vertices.position(0)
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 20, vertices)
        vertices.position(3)
        GLES20.glEnableVertexAttribArray(texCoord)
        GLES20.glVertexAttribPointer(texCoord, 2, GLES20.GL_FLOAT, false, 20, vertices)
        // The exact same camera texture is drawn once per eye.
        GLES20.glViewport(0, 0, widthPx / 2, heightPx)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glViewport(widthPx / 2, 0, widthPx - widthPx / 2, heightPx)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(texCoord)
        GLES20.glViewport(0, 0, widthPx, heightPx)
    }

    private fun attachPending() {
        val request = pending ?: return
        val st = texture ?: return
        if (surface != null) return
        pending = null
        val size = request.resolution
        bufferWidth = size.width.coerceAtLeast(1); bufferHeight = size.height.coerceAtLeast(1)
        st.setDefaultBufferSize(bufferWidth, bufferHeight)
        val target = Surface(st); surface = target
        val executor: Executor = ContextCompat.getMainExecutor(context)
        request.setTransformationInfoListener(executor) { info ->
            // Preserve the camera sensor's display transform; user rotation is an additional offset.
            sensorRotationDegrees = ((info.rotationDegrees % 360) + 360) % 360
            requestRender()
        }
        request.provideSurface(target, executor) {
            queueEvent { surface?.release(); surface = null; attachPending() }
        }
    }

    private fun program(vs: String, fs: String): Int {
        fun shader(type: Int, source: String): Int {
            val id = GLES20.glCreateShader(type)
            GLES20.glShaderSource(id, source); GLES20.glCompileShader(id)
            val ok = IntArray(1); GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] == 1) { GLES20.glGetShaderInfoLog(id) }
            return id
        }
        val v = shader(GLES20.GL_VERTEX_SHADER, vs); val f = shader(GLES20.GL_FRAGMENT_SHADER, fs)
        return GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, v); GLES20.glAttachShader(it, f); GLES20.glLinkProgram(it)
            val ok = IntArray(1); GLES20.glGetProgramiv(it, GLES20.GL_LINK_STATUS, ok, 0)
            check(ok[0] == 1) { GLES20.glGetProgramInfoLog(it) }
            GLES20.glDeleteShader(v); GLES20.glDeleteShader(f)
        }
    }

    companion object {
        private const val VERTEX = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            uniform mat4 uTexMatrix;
            uniform vec2 uFit;
            varying vec2 vTexCoord;
            varying vec2 vPos;
            void main() {
                gl_Position = vec4(aPosition.xy * uFit, aPosition.zw);
                vPos = aPosition.xy;
                vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
            }
        """
        private const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES sTexture;
            uniform float uRotation;
            varying vec2 vTexCoord;
            varying vec2 vPos;
            void main() {
                if (length(vPos) > 0.97) {
                    gl_FragColor = vec4(0.0,0.0,0.0,1.0);
                } else {
                    vec2 q = vTexCoord - 0.5;
                    float c = cos(uRotation), s = sin(uRotation);
                    q = vec2(c*q.x - s*q.y, s*q.x + c*q.y);
                    q.x = -q.x;
                    gl_FragColor = texture2D(sTexture, q + 0.5);
                }
            }
        """
    }
}
