package com.example.core.biometric

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.security.MessageDigest
import kotlin.math.exp

interface AntiSpoofEngine {
    fun getModelInfo(): AntiSpoofModelInfo
    fun importModelFromUri(uri: Uri, displayName: String): Result<AntiSpoofModelInfo>
    fun removeCustomModel(): AntiSpoofModelInfo
    fun setHardwareAccelerationMode(mode: HardwareAccelerationMode)
    fun evaluate(
        alignedFaceBitmap: Bitmap,
        sensitivity: Float = 0.55f,
        enabled: Boolean = true
    ): AntiSpoofResult
    fun close()
}

/**
 * Hybrid Passive Anti-Spoofing / PAD Engine:
 * - Always supports real signal-based screening via [AntiSpoofAnalyzer] with zero external assets.
 * - Optionally accepts any user-imported `.tflite` anti-spoofing model (e.g. MiniFASNet / Silent-Face
 *   with input `[1, H, W, 3]` and output `[1, 1]` sigmoid or `[1, 2..3]` softmax probabilities).
 * - Never ships fake/hardcoded ML weights.
 */
class TfliteAntiSpoofEngine(context: Context) : AntiSpoofEngine {
    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "models/antispoof").apply { mkdirs() }
    private val modelFile = File(dir, "pad_model.tflite")
    private val metaFile = File(dir, "pad_model_name.txt")
    private val lock = Any()
    private val gpuRuntime = LiteRtGpuRuntime("attendgate-litert-pad")

    private var hardwareMode: HardwareAccelerationMode = HardwareAccelerationMode.AUTO_GPU_FALLBACK
    private var interpreter: Interpreter? = null
    private var gpuDelegate: GpuDelegate? = null
    private var inputWidth = 0
    private var inputHeight = 0
    private var inputDataType: DataType = DataType.FLOAT32
    private var outputLen = 0
    private var outputDataType: DataType = DataType.FLOAT32
    private var reusableInputBuffer: ByteBuffer? = null
    private var reusablePixels: IntArray = IntArray(0)
    private var info: AntiSpoofModelInfo = AntiSpoofModelInfo()

    init {
        gpuRuntime.execute {
            synchronized(lock) {
                if (modelFile.exists() && modelFile.length() >= MIN_BYTES) {
                    loadStoredModelLocked()
                }
            }
        }
    }

    override fun getModelInfo(): AntiSpoofModelInfo = synchronized(lock) { info }

    override fun setHardwareAccelerationMode(mode: HardwareAccelerationMode) {
        gpuRuntime.execute {
            synchronized(lock) {
                if (hardwareMode == mode) return@synchronized
                hardwareMode = mode
                if (modelFile.exists() && modelFile.length() >= MIN_BYTES) {
                    loadStoredModelLocked()
                }
            }
        }
    }

    override fun importModelFromUri(uri: Uri, displayName: String): Result<AntiSpoofModelInfo> = gpuRuntime.execute {
        synchronized(lock) {
            runCatching {
            val resolvedName = resolveDisplayName(uri, displayName)
            val tempFile = File(dir, "pad_model.tmp")
            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L

            appContext.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        totalBytes += n
                        require(totalBytes <= MAX_BYTES) {
                            "Anti-spoof model exceeds maximum allowed size (50 MB)."
                        }
                        digest.update(buf, 0, n)
                        output.write(buf, 0, n)
                    }
                }
            } ?: error("Unable to open selected anti-spoof model file.")

            if (totalBytes < MIN_BYTES) {
                tempFile.delete()
                error("Model file too small ($totalBytes bytes). Expected at least 50 KB.")
            }

            val header = ByteArray(8)
            FileInputStream(tempFile).use { it.read(header) }
            val hasTfl3 = header[4] == 'T'.code.toByte() &&
                header[5] == 'F'.code.toByte() &&
                header[6] == 'L'.code.toByte() &&
                header[7] == '3'.code.toByte()
            if (!hasTfl3) {
                tempFile.delete()
                error("Selected file is not a valid TensorFlow Lite (.tflite) model.")
            }

            // Probe tensor contract before replacing any existing model
            val probe = probeFile(tempFile)
            closeInternal()
            if (modelFile.exists()) modelFile.delete()
            check(tempFile.renameTo(modelFile)) { "Failed to persist anti-spoof model." }
            metaFile.writeText(resolvedName)

            val loaded = loadStoredModelLocked(knownSha256 = digest.digest().joinToString("") { "%02x".format(it) })
            check(loaded.isCustomModelLoaded) {
                loaded.errorReason ?: "Imported anti-spoof model (${probe.first}x${probe.second}) failed to initialize."
            }
            loaded
            }
        }
    }

    override fun removeCustomModel(): AntiSpoofModelInfo = gpuRuntime.execute {
        synchronized(lock) {
            closeInternal()
            if (modelFile.exists()) modelFile.delete()
            if (metaFile.exists()) metaFile.delete()
            info = AntiSpoofModelInfo(
                isCustomModelLoaded = false,
                activeBackend = "BUILTIN_HEURISTIC"
            )
            info
        }
    }

    override fun evaluate(
        alignedFaceBitmap: Bitmap,
        sensitivity: Float,
        enabled: Boolean
    ): AntiSpoofResult {
        if (!enabled) return AntiSpoofResult.Skipped()
        val threshold = AntiSpoofAnalyzer.thresholdForSensitivity(sensitivity)
        val signalResult = AntiSpoofAnalyzer.analyzeBitmap(alignedFaceBitmap, sensitivity)

        val modelLiveScore = gpuRuntime.execute {
            synchronized(lock) {
                runCustomModelInferenceLocked(alignedFaceBitmap)
            }
        }

        return if (modelLiveScore != null) {
            // Hybrid blend: 75% pluggable neural PAD model + 25% physical screen/glare screening
            val combinedScore = (modelLiveScore * 0.75f + signalResult.liveScore * 0.25f).coerceIn(0f, 1f)
            val source = "HYBRID_TFLITE_AND_SIGNAL"
            if (combinedScore >= threshold) {
                AntiSpoofResult.Pass(liveScore = combinedScore, source = source)
            } else {
                val reason = if (modelLiveScore < threshold) "MODEL_PAD_SPOOF" else signalResult.reason
                AntiSpoofResult.Spoof(liveScore = combinedScore, source = source, reason = reason)
            }
        } else {
            val source = "BUILTIN_SIGNAL"
            if (signalResult.liveScore >= threshold) {
                AntiSpoofResult.Pass(liveScore = signalResult.liveScore, source = source)
            } else {
                AntiSpoofResult.Spoof(
                    liveScore = signalResult.liveScore,
                    source = source,
                    reason = signalResult.reason
                )
            }
        }
    }

    private fun runCustomModelInferenceLocked(bitmap: Bitmap): Float? {
        val tflite = interpreter ?: return null
        if (bitmap.isRecycled || inputWidth <= 0 || inputHeight <= 0) return null
        return runCatching {
            val resized = if (bitmap.width == inputWidth && bitmap.height == inputHeight) {
                bitmap
            } else {
                Bitmap.createScaledBitmap(bitmap, inputWidth, inputHeight, true)
            }
            val buffer = prepareInputBufferLocked(resized)
            if (resized !== bitmap) resized.recycle()

            val floats = when (outputDataType) {
                DataType.FLOAT32 -> {
                    val out = Array(1) { FloatArray(outputLen) }
                    tflite.run(buffer, out)
                    out[0]
                }
                DataType.UINT8 -> {
                    val out = Array(1) { ByteArray(outputLen) }
                    tflite.run(buffer, out)
                    val q = tflite.getOutputTensor(0).quantizationParams()
                    FloatArray(outputLen) { i -> ((out[0][i].toInt() and 0xFF) - q.zeroPoint) * q.scale }
                }
                else -> return null
            }

            interpretLiveProbability(floats)
        }.getOrNull()
    }

    private fun interpretLiveProbability(outputs: FloatArray): Float = when (outputs.size) {
        1 -> {
            val v = outputs[0]
            if (v in 0f..1f) v else (1f / (1f + exp(-v)))
        }
        2 -> {
            val probs = ensureSoftmax(outputs)
            // Convention: index 1 = live/real, index 0 = spoof (MiniFASNet 2-class binary).
            probs[1].coerceIn(0f, 1f)
        }
        3 -> {
            val probs = ensureSoftmax(outputs)
            // Silent-Face 3-class convention: index 1 = real face, indices 0/2 = spoof types.
            probs[1].coerceIn(0f, 1f)
        }
        else -> 0.5f
    }

    private fun ensureSoftmax(raw: FloatArray): FloatArray {
        val sum = raw.sum()
        if (raw.all { it in 0f..1f } && sum in 0.95f..1.05f) return raw
        val maxVal = raw.maxOrNull() ?: 0f
        val exps = FloatArray(raw.size) { i -> exp(raw[i] - maxVal) }
        val denom = exps.sum().coerceAtLeast(1e-6f)
        return FloatArray(raw.size) { i -> exps[i] / denom }
    }

    private fun prepareInputBufferLocked(bitmap: Bitmap): ByteBuffer {
        val bytesPerChannel = if (inputDataType == DataType.FLOAT32) 4 else 1
        val required = inputWidth * inputHeight * 3 * bytesPerChannel
        val buf = reusableInputBuffer?.takeIf { it.capacity() == required }?.apply { clear() }
            ?: ByteBuffer.allocateDirect(required).order(ByteOrder.nativeOrder()).also {
                reusableInputBuffer = it
            }
        val pixelCount = inputWidth * inputHeight
        val pixels = if (reusablePixels.size == pixelCount) reusablePixels else IntArray(pixelCount).also {
            reusablePixels = it
        }
        bitmap.getPixels(pixels, 0, inputWidth, 0, 0, inputWidth, inputHeight)
        for (p in pixels) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            if (inputDataType == DataType.FLOAT32) {
                buf.putFloat(r / 255f)
                buf.putFloat(g / 255f)
                buf.putFloat(b / 255f)
            } else {
                buf.put(r.toByte())
                buf.put(g.toByte())
                buf.put(b.toByte())
            }
        }
        buf.rewind()
        return buf
    }

    private fun loadStoredModelLocked(knownSha256: String? = null): AntiSpoofModelInfo {
        closeInternal()
        if (!modelFile.exists() || modelFile.length() < MIN_BYTES) {
            info = AntiSpoofModelInfo()
            return info
        }
        return runCatching {
            val mapped = FileInputStream(modelFile).channel.use { ch ->
                ch.map(FileChannel.MapMode.READ_ONLY, 0, modelFile.length())
            }
            val sha = knownSha256 ?: computeSha256(modelFile)
            val displayName = if (metaFile.exists()) metaFile.readText().trim() else modelFile.name
            val cpuThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

            var activeBackend = "CPU"
            var createdDelegate: GpuDelegate? = null
            val tflite = if (hardwareMode == HardwareAccelerationMode.AUTO_GPU_FALLBACK) {
                if (gpuRuntime.tryAcquireEglContext()) {
                    try {
                        val delegate = GpuDelegate()
                        createdDelegate = delegate
                        val opts = Interpreter.Options().apply {
                            addDelegate(delegate)
                            setNumThreads(cpuThreads)
                        }
                        val gpuInterp = Interpreter(mapped, opts)
                        activeBackend = "GPU"
                        gpuInterp
                    } catch (_: Throwable) {
                        runCatching { createdDelegate?.close() }
                        createdDelegate = null
                        gpuRuntime.releaseEglContext()
                        activeBackend = "CPU_FALLBACK"
                        Interpreter(mapped, Interpreter.Options().apply { setNumThreads(cpuThreads) })
                    }
                } else {
                    activeBackend = "CPU_FALLBACK"
                    Interpreter(mapped, Interpreter.Options().apply { setNumThreads(cpuThreads) })
                }
            } else {
                Interpreter(mapped, Interpreter.Options().apply { setNumThreads(cpuThreads) })
            }

            val inTensor = tflite.getInputTensor(0)
            val inShape = inTensor.shape()
            require(inShape.size == 4 && inShape[0] == 1 && inShape[3] == 3) {
                "Expected PAD input [1, H, W, 3], found ${inShape.contentToString()}."
            }
            val outTensor = tflite.getOutputTensor(0)
            val outShape = outTensor.shape()
            val classes = if (outShape.size == 2 && outShape[0] == 1) outShape[1] else -1
            require(classes in 1..3) {
                "Expected PAD output [1, 1..3], found ${outShape.contentToString()}."
            }

            gpuDelegate = createdDelegate
            interpreter = tflite
            inputHeight = inShape[1]
            inputWidth = inShape[2]
            inputDataType = inTensor.dataType()
            outputLen = classes
            outputDataType = outTensor.dataType()
            info = AntiSpoofModelInfo(
                isCustomModelLoaded = true,
                modelName = displayName.ifBlank { "Anti-Spoof PAD" },
                inputWidth = inputWidth,
                inputHeight = inputHeight,
                sha256 = sha,
                fileSizeBytes = modelFile.length(),
                activeBackend = activeBackend
            )
            info
        }.getOrElse { err ->
            closeInternal()
            info = AntiSpoofModelInfo(
                isCustomModelLoaded = false,
                activeBackend = "BUILTIN_HEURISTIC",
                errorReason = err.message ?: "Failed to load anti-spoof model."
            )
            info
        }
    }

    private fun probeFile(file: File): Pair<Int, Int> {
        val mapped = FileInputStream(file).channel.use { ch ->
            ch.map(FileChannel.MapMode.READ_ONLY, 0, file.length())
        }
        val interp = Interpreter(mapped, Interpreter.Options().apply { setNumThreads(1) })
        return try {
            val inShape = interp.getInputTensor(0).shape()
            val outShape = interp.getOutputTensor(0).shape()
            require(inShape.size == 4 && inShape[0] == 1 && inShape[3] == 3) {
                "Expected PAD input [1, H, W, 3], found ${inShape.contentToString()}."
            }
            require(outShape.size == 2 && outShape[0] == 1 && outShape[1] in 1..3) {
                "Expected PAD output [1, 1..3], found ${outShape.contentToString()}."
            }
            inShape[2] to inShape[1]
        } finally {
            runCatching { interp.close() }
        }
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun resolveDisplayName(uri: Uri, fallback: String): String {
        val queried = runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
        return queried?.takeIf { it.isNotBlank() } ?: fallback.ifBlank { "anti_spoof.tflite" }
    }

    override fun close() = gpuRuntime.execute {
        synchronized(lock) { closeInternal() }
    }

    private fun closeInternal() {
        runCatching { interpreter?.close() }
        interpreter = null
        runCatching { gpuDelegate?.close() }
        gpuDelegate = null
        gpuRuntime.releaseEglContext()
        reusableInputBuffer = null
        reusablePixels = IntArray(0)
    }

    companion object {
        private const val MIN_BYTES = 50L * 1024L
        private const val MAX_BYTES = 50L * 1024L * 1024L
    }
}
