package com.voxmotion.core.rendering

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * OpenGL ES 2.0 shader-based GPU post-processor for documentary visual effects:
 * brightness, contrast, saturation, sepia, grayscale, vignette, film grain, RGB gain,
 * chromatic aberration (RGB split), and chroma key / green screen alpha removal.
 * Properly manages and releases EGLDisplay, EGLSurface, EGLContext, textures, and programs.
 */
object GlEffectShaders {
    const val VERTEX_SHADER = """
        attribute vec4 aPosition;
        attribute vec2 aTexCoord;
        varying vec2 vTexCoord;
        void main() {
            gl_Position = aPosition;
            vTexCoord = aTexCoord;
        }
    """

    const val FRAGMENT_SHADER = """
        precision mediump float;
        varying vec2 vTexCoord;
        uniform sampler2D uTexture;
        uniform float uBrightness;
        uniform float uContrast;
        uniform float uSaturation;
        uniform float uSepia;
        uniform float uGrayscale;
        uniform float uVignette;
        uniform float uFilmGrain;
        uniform float uTimeSeed;
        uniform float uRgbSplit;
        uniform float uChromaEnabled;
        uniform vec3 uChromaColor;
        uniform float uChromaSimilarity;
        uniform float uChromaSmoothness;
        uniform vec3 uRgbGain;

        float rand(vec2 co) {
            return fract(sin(dot(co.xy, vec2(12.9898, 78.233)) + uTimeSeed) * 43758.5453);
        }

        void main() {
            vec4 col = texture2D(uTexture, vTexCoord);
            vec3 rgb = col.rgb;
            if (uRgbSplit > 0.001) {
                float off = uRgbSplit * 0.018;
                float r = texture2D(uTexture, clamp(vTexCoord + vec2(off, 0.0), 0.0, 1.0)).r;
                float b = texture2D(uTexture, clamp(vTexCoord - vec2(off, 0.0), 0.0, 1.0)).b;
                rgb = vec3(r, col.g, b);
            }
            float alpha = col.a;
            if (uChromaEnabled > 0.5) {
                float dist = length(rgb - uChromaColor);
                float mask = smoothstep(uChromaSimilarity, uChromaSimilarity + max(0.01, uChromaSmoothness), dist);
                alpha *= mask;
            }
            rgb *= uRgbGain;
            rgb += vec3(uBrightness);
            rgb = (rgb - 0.5) * uContrast + 0.5;

            float lum = dot(rgb, vec3(0.299, 0.587, 0.114));
            rgb = mix(vec3(lum), rgb, uSaturation);
            rgb = mix(rgb, vec3(lum), uGrayscale);

            vec3 sepiaCol = vec3(
                dot(rgb, vec3(0.393, 0.769, 0.189)),
                dot(rgb, vec3(0.349, 0.686, 0.168)),
                dot(rgb, vec3(0.272, 0.534, 0.131))
            );
            rgb = mix(rgb, sepiaCol, uSepia);

            if (uFilmGrain > 0.001) {
                float noise = (rand(vTexCoord * 512.0) - 0.5) * uFilmGrain * 0.22;
                rgb += vec3(noise);
            }
            if (uVignette > 0.001) {
                vec2 center = vTexCoord - vec2(0.5);
                float dist = length(center) * 1.4142;
                float vig = 1.0 - smoothstep(0.45, 1.05, dist) * uVignette * 0.78;
                rgb *= vig;
            }
            gl_FragColor = vec4(clamp(rgb, 0.0, 1.0), alpha);
        }
    """
}

data class GlEffectUniforms(
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val sepia: Float = 0f,
    val grayscale: Float = 0f,
    val vignette: Float = 0f,
    val filmGrain: Float = 0f,
    val timeSeed: Float = 0f,
    val rgbSplit: Float = 0f,
    val chromaEnabled: Boolean = false,
    val chromaRed: Float = 0f,
    val chromaGreen: Float = 0.82f,
    val chromaBlue: Float = 0.22f,
    val chromaSimilarity: Float = 0.28f,
    val chromaSmoothness: Float = 0.12f,
    val redGain: Float = 1f,
    val greenGain: Float = 1f,
    val blueGain: Float = 1f
)

class EglOffscreenProcessor(private val width: Int, private val height: Int) {
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program: Int = 0
    private var textureId: Int = 0
    private var isInitialized = false

    private val quadVertices: FloatBuffer = ByteBuffer.allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            position(0)
        }
    private val texCoords: FloatBuffer = ByteBuffer.allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f))
            position(0)
        }

    fun initialize(): Boolean {
        if (isInitialized) return true
        return runCatching {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            EGL14.eglInitialize(eglDisplay, version, 0, version, 1)
            val configAttribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0)
            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            val surfAttribs = intArrayOf(EGL14.EGL_WIDTH, width, EGL14.EGL_HEIGHT, height, EGL14.EGL_NONE)
            eglSurface = EGL14.eglCreatePbufferSurface(eglDisplay, configs[0], surfAttribs, 0)
            EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)

            val vs = compileShader(GLES20.GL_VERTEX_SHADER, GlEffectShaders.VERTEX_SHADER)
            val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, GlEffectShaders.FRAGMENT_SHADER)
            program = GLES20.glCreateProgram().also {
                GLES20.glAttachShader(it, vs)
                GLES20.glAttachShader(it, fs)
                GLES20.glLinkProgram(it)
            }
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)

            val tex = IntArray(1)
            GLES20.glGenTextures(1, tex, 0)
            textureId = tex[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            isInitialized = true
            true
        }.getOrDefault(false)
    }

    fun applyEffects(source: Bitmap, uniforms: GlEffectUniforms): Bitmap {
        if (!initialize()) return source
        return runCatching {
            EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
            GLES20.glViewport(0, 0, width, height)
            GLES20.glUseProgram(program)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, source, 0)

            val aPos = GLES20.glGetAttribLocation(program, "aPosition")
            val aTex = GLES20.glGetAttribLocation(program, "aTexCoord")
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quadVertices)
            GLES20.glEnableVertexAttribArray(aTex)
            GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, texCoords)

            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uBrightness"), uniforms.brightness)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uContrast"), uniforms.contrast)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uSaturation"), uniforms.saturation)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uSepia"), uniforms.sepia)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uGrayscale"), uniforms.grayscale)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uVignette"), uniforms.vignette)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uFilmGrain"), uniforms.filmGrain)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uTimeSeed"), uniforms.timeSeed)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uRgbSplit"), uniforms.rgbSplit)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uChromaEnabled"), if (uniforms.chromaEnabled) 1f else 0f)
            GLES20.glUniform3f(
                GLES20.glGetUniformLocation(program, "uChromaColor"),
                uniforms.chromaRed,
                uniforms.chromaGreen,
                uniforms.chromaBlue
            )
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uChromaSimilarity"), uniforms.chromaSimilarity)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uChromaSmoothness"), uniforms.chromaSmoothness)
            GLES20.glUniform3f(
                GLES20.glGetUniformLocation(program, "uRgbGain"),
                uniforms.redGain,
                uniforms.greenGain,
                uniforms.blueGain
            )
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            val buf = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.LITTLE_ENDIAN)
            GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
            buf.rewind()
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                copyPixelsFromBuffer(buf)
            }
        }.getOrDefault(source)
    }

    fun release() {
        if (!isInitialized) return
        runCatching {
            if (textureId != 0) GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
            if (program != 0) GLES20.glDeleteProgram(program)
            if (eglDisplay !== EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
            }
        }
        eglDisplay = EGL14.EGL_NO_DISPLAY
        eglContext = EGL14.EGL_NO_CONTEXT
        eglSurface = EGL14.EGL_NO_SURFACE
        program = 0
        textureId = 0
        isInitialized = false
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }
}
