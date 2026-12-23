package com.example.core.biometric

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Build
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * Owns a single dedicated worker thread with an optional 1×1 offscreen EGL pbuffer context
 * for LiteRT [org.tensorflow.lite.gpu.GpuDelegate] initialization and inference.
 *
 * Ensures GPU delegates never invoke OpenGL ES APIs on threads without a current EGL context
 * (preventing `E/libEGL: call to OpenGL ES API with no current context` and thread-affinity
 * crashes), and automatically skips emulated/software GLES renderers in favor of CPU XNNPACK.
 */
internal class LiteRtGpuRuntime(private val threadName: String) {
    private val workerThreadRef = AtomicReference<Thread?>()
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, threadName).apply {
            isDaemon = true
            workerThreadRef.set(this)
        }
    }

    private var eglDisplay: EGLDisplay? = null
    private var eglContext: EGLContext? = null
    private var eglSurface: EGLSurface? = null
    private var hasCurrentContext: Boolean = false

    fun <T> execute(block: () -> T): T {
        if (Thread.currentThread() === workerThreadRef.get()) {
            return block()
        }
        return executor.submit<T>(block).get()
    }

    /**
     * Must be called on the dedicated worker thread (inside [execute]).
     * Returns true only when a real hardware-backed OpenGL ES context is active on this thread.
     */
    fun tryAcquireEglContext(): Boolean {
        if (hasCurrentContext && eglContext != null && eglContext != EGL14.EGL_NO_CONTEXT) {
            return true
        }
        if (isLikelyEmulatorOrTestHost()) {
            return false
        }
        return runCatching {
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) return false

            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) return false
            eglDisplay = display

            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) ||
                numConfigs[0] <= 0 ||
                configs[0] == null
            ) {
                releaseEglContext()
                return false
            }
            val config = configs[0]!!

            val surfaceAttribs = intArrayOf(
                EGL14.EGL_WIDTH, 1,
                EGL14.EGL_HEIGHT, 1,
                EGL14.EGL_NONE
            )
            val surface = EGL14.eglCreatePbufferSurface(display, config, surfaceAttribs, 0)
            if (surface == EGL14.EGL_NO_SURFACE) {
                releaseEglContext()
                return false
            }
            eglSurface = surface

            // Prefer OpenGL ES 3.0 (used by LiteRT GPU delegate), falling back to ES 2.0.
            var context = EGL14.eglCreateContext(
                display,
                config,
                EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE),
                0
            )
            if (context == EGL14.EGL_NO_CONTEXT) {
                context = EGL14.eglCreateContext(
                    display,
                    config,
                    EGL14.EGL_NO_CONTEXT,
                    intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
                    0
                )
            }
            if (context == EGL14.EGL_NO_CONTEXT) {
                releaseEglContext()
                return false
            }
            eglContext = context

            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
                releaseEglContext()
                return false
            }

            val renderer = runCatching { GLES20.glGetString(GLES20.GL_RENDERER) }.getOrNull()
            if (isSoftwareRenderer(renderer)) {
                releaseEglContext()
                return false
            }

            hasCurrentContext = true
            true
        }.getOrElse {
            releaseEglContext()
            false
        }
    }

    /**
     * Must be called on the dedicated worker thread (inside [execute]).
     */
    fun releaseEglContext() {
        runCatching {
            val display = eglDisplay
            if (display != null && display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(
                    display,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_CONTEXT
                )
                val surface = eglSurface
                if (surface != null && surface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(display, surface)
                }
                val context = eglContext
                if (context != null && context != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglDestroyContext(display, context)
                }
                EGL14.eglTerminate(display)
            }
        }
        eglDisplay = null
        eglContext = null
        eglSurface = null
        hasCurrentContext = false
    }

    companion object {
        fun isLikelyEmulatorOrTestHost(): Boolean = isLikelyEmulatorOrTestHost(
            fingerprint = Build.FINGERPRINT.orEmpty(),
            hardware = Build.HARDWARE.orEmpty(),
            model = Build.MODEL.orEmpty(),
            product = Build.PRODUCT.orEmpty(),
            manufacturer = Build.MANUFACTURER.orEmpty(),
            brand = Build.BRAND.orEmpty()
        )

        internal fun isLikelyEmulatorOrTestHost(
            fingerprint: String,
            hardware: String,
            model: String,
            product: String,
            manufacturer: String,
            brand: String
        ): Boolean {
            val fp = fingerprint.lowercase()
            val hw = hardware.lowercase()
            val mdl = model.lowercase()
            val prod = product.lowercase()
            val mfg = manufacturer.lowercase()
            val br = brand.lowercase()

            return fp.contains("robolectric") ||
                fp.startsWith("generic") ||
                fp.startsWith("unknown") ||
                fp.contains("sdk_gphone") ||
                fp.contains("emulator") ||
                hw.contains("goldfish") ||
                hw.contains("ranchu") ||
                hw.contains("cutf_cvm") ||
                mdl.contains("google_sdk") ||
                mdl.contains("emulator") ||
                mdl.contains("android sdk built for") ||
                prod.contains("sdk_gphone") ||
                prod.contains("emulator") ||
                prod.contains("simulator") ||
                mfg.contains("genymotion") ||
                (br.startsWith("generic") && fp.contains("test-keys"))
        }

        internal fun isSoftwareRenderer(renderer: String?): Boolean {
            val r = renderer?.trim()?.lowercase().orEmpty()
            if (r.isEmpty()) return true
            return r.contains("swiftshader") ||
                r.contains("llvmpipe") ||
                r.contains("softpipe") ||
                r.contains("emulator") ||
                r.contains("android emulator") ||
                r.contains("goldfish") ||
                r.contains("ranchu") ||
                r.contains("subzero")
        }
    }
}
