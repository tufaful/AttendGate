package com.example.core.biometric

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.exp

interface AntiSpoofEngine {
    fun getModelInfo(): AntiSpoofModelInfo
    fun listAvailableModels(): List<AntiSpoofModelOption> = emptyList()
    fun selectModel(modelKey: String): Result<AntiSpoofModelInfo> =
        Result.failure(UnsupportedOperationException("Model selection not supported"))
    fun importModelFromUri(
        uri: Uri,
        displayName: String,
        inputFormat: PadInputFormat = PadInputFormat.BGR_0_255,
        cropScale: Float = 2.7f
    ): Result<AntiSpoofModelInfo>
    fun updateCustomModelConfig(
        modelKey: String,
        inputFormat: PadInputFormat,
        cropScale: Float
    ): Result<AntiSpoofModelInfo> =
        Result.failure(UnsupportedOperationException("Model config update not supported"))
    fun removeCustomModel(modelKey: String): AntiSpoofModelInfo = removeCustomModel()
    fun removeCustomModel(): AntiSpoofModelInfo
    fun setHardwareAccelerationMode(mode: HardwareAccelerationMode)
    fun evaluate(
        alignedFaceBitmap: Bitmap,
        sensitivity: Float = 0.55f,
        enabled: Boolean = true,
        contextFaceBitmap: Bitmap? = null
    ): AntiSpoofResult
    fun close()
}

/**
 * Hybrid Passive Anti-Spoofing / PAD Engine with a full multi-model library:
 * - Permanently ships Apache-2.0 **MiniFASNetV2 (Silent-Face)** inside APK assets
 *   (`models/anti_spoof_minifasnet.tflite`, `[1, 3, 80, 80]` NCHW, BGR `0..255`, 2.7x crop).
 * - Supports adding, switching, configuring, and removing custom `.tflite` PAD models
 *   (both NHWC `[1, H, W, 3]` and NCHW `[1, 3, H, W]`, outputs `[1, 1..3]`).
 * - Always blends `75% neural PAD model + 25% physical screen/glare screening`, falling back
 *   safely to signal-only if a model cannot be loaded.
 */
class TfliteAntiSpoofEngine(context: Context) : AntiSpoofEngine {
    private val appContext = context.applicationContext
    private val catalog = AntiSpoofModelCatalog(appContext)
    private val lock = Any()
    private val gpuRuntime = LiteRtGpuRuntime("attendgate-litert-pad")

    private var hardwareMode: HardwareAccelerationMode = HardwareAccelerationMode.AUTO_GPU_FALLBACK
    private var interpreter: Interpreter? = null
    private var gpuDelegate: GpuDelegate? = null
    private var activeEntry: AntiSpoofCatalogEntry? = null
    private var inputWidth = 0
    private var inputHeight = 0
    private var inputIsNchw = false
    private var inputFormat: PadInputFormat = PadInputFormat.BGR_0_255
    private var activeCropScale = AntiSpoofModelCatalog.BUNDLED_CROP_SCALE
    private var inputDataType: DataType = DataType.FLOAT32
    private var outputLen = 0
    private var outputDataType: DataType = DataType.FLOAT32
    private var reusableInputBuffer: ByteBuffer? = null
    private var reusablePixels: IntArray = IntArray(0)
    private var info: AntiSpoofModelInfo = AntiSpoofModelInfo()

    init {
        gpuRuntime.execute {
            synchronized(lock) {
                catalog.migrateLegacySingleModelIfNeeded()
                val targetKey = catalog.readPersistedActiveKey()
                val loaded = loadByKeyLocked(targetKey)
                if (!loaded.isModelLoaded && targetKey != AntiSpoofModelCatalog.BUNDLED_MODEL_KEY) {
                    catalog.persistActiveKey(AntiSpoofModelCatalog.BUNDLED_MODEL_KEY)
                    loadByKeyLocked(AntiSpoofModelCatalog.BUNDLED_MODEL_KEY)
                }
            }
        }
    }

    override fun getModelInfo(): AntiSpoofModelInfo = synchronized(lock) { info }

    override fun listAvailableModels(): List<AntiSpoofModelOption> = synchronized(lock) {
        val activeKey = activeEntry?.key ?: catalog.readPersistedActiveKey()
        buildList {
            catalog.ensureBundledEntry()?.let { add(it.toOption(isActive = it.key == activeKey)) }
            catalog.loadCustomCatalog().forEach { entry ->
                if (catalog.customModelFile(entry.storedFileName).exists()) {
                    add(entry.toOption(isActive = entry.key == activeKey))
                }
            }
        }
    }

    override fun setHardwareAccelerationMode(mode: HardwareAccelerationMode) {
        gpuRuntime.execute {
            synchronized(lock) {
                if (hardwareMode == mode) return@synchronized
                hardwareMode = mode
                val key = activeEntry?.key ?: catalog.readPersistedActiveKey()
                loadByKeyLocked(key)
            }
        }
    }

    override fun selectModel(modelKey: String): Result<AntiSpoofModelInfo> = gpuRuntime.execute {
        synchronized(lock) {
            runCatching {
                val target = resolveEntryLocked(modelKey)
                    ?: error("Selected anti-spoof model was not found in the library.")
                val previousKey = activeEntry?.key ?: AntiSpoofModelCatalog.BUNDLED_MODEL_KEY
                val loaded = loadEntryLocked(target)
                if (!loaded.isModelLoaded) {
                    // Attempt clean rollback to previous model on failure.
                    resolveEntryLocked(previousKey)?.let { loadEntryLocked(it) }
                    error(loaded.errorReason ?: "Failed to initialize '${target.displayName}'.")
                }
                catalog.persistActiveKey(target.key)
                loaded
            }
        }
    }

    override fun importModelFromUri(
        uri: Uri,
        displayName: String,
        inputFormat: PadInputFormat,
        cropScale: Float
    ): Result<AntiSpoofModelInfo> = gpuRuntime.execute {
        synchronized(lock) {
            runCatching {
                val rawName = catalog.resolveDisplayName(uri, displayName)
                val safeFileName = catalog.sanitizeFileName(rawName)
                val tempFile = File(catalog.customModelsDir(), "import_${System.currentTimeMillis()}.tmp")

                val streamed = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                    catalog.streamToTempFileAndValidate(stream, tempFile)
                } ?: error("Unable to open selected anti-spoof model file.")

                val existingCustom = catalog.loadCustomCatalog().toMutableList()
                val bundled = catalog.ensureBundledEntry()
                if (bundled != null && bundled.sha256 == streamed.sha256) {
                    tempFile.delete()
                    error("This model is identical to the built-in MiniFASNet V2 default.")
                }
                if (existingCustom.any { it.sha256 == streamed.sha256 && catalog.customModelFile(it.storedFileName).exists() }) {
                    tempFile.delete()
                    error("This anti-spoof model is already in your library (duplicate SHA-256).")
                }

                val spec = try {
                    catalog.probeModelFile(tempFile)
                } catch (t: Throwable) {
                    tempFile.delete()
                    throw t
                }

                val modelKey = "custom:pad_${streamed.sha256.take(10)}"
                val storedFileName = "${modelKey.replace(":", "_")}.tflite"
                val destFile = catalog.customModelFile(storedFileName)
                if (destFile.exists()) destFile.delete()
                val persisted = tempFile.renameTo(destFile) || run {
                    tempFile.copyTo(destFile, overwrite = true)
                    tempFile.delete()
                    true
                }
                check(persisted) { "Failed to persist anti-spoof model file." }

                val label = catalog.sanitizeDisplayName(safeFileName, existingCustom)
                val entry = AntiSpoofCatalogEntry(
                    key = modelKey,
                    displayName = label,
                    fileName = safeFileName,
                    storedFileName = storedFileName,
                    isBuiltIn = false,
                    inputWidth = spec.inputWidth,
                    inputHeight = spec.inputHeight,
                    isNchw = spec.isNchw,
                    inputFormat = inputFormat,
                    cropScale = cropScale.coerceIn(1.0f, 3.5f),
                    outputClasses = spec.outputClasses,
                    sha256 = streamed.sha256,
                    fileSizeBytes = streamed.sizeBytes,
                    importedAtUtcMs = System.currentTimeMillis()
                )
                existingCustom.add(entry)
                catalog.saveCustomCatalog(existingCustom)
                // Keep newly imported model inactive until admin explicitly switches to it.
                info
            }
        }
    }

    override fun updateCustomModelConfig(
        modelKey: String,
        inputFormat: PadInputFormat,
        cropScale: Float
    ): Result<AntiSpoofModelInfo> = gpuRuntime.execute {
        synchronized(lock) {
            runCatching {
                require(modelKey != AntiSpoofModelCatalog.BUNDLED_MODEL_KEY) {
                    "Built-in MiniFASNet V2 configuration is locked."
                }
                val custom = catalog.loadCustomCatalog().toMutableList()
                val idx = custom.indexOfFirst { it.key == modelKey }
                require(idx >= 0) { "Custom anti-spoof model not found." }
                val updated = custom[idx].copy(
                    inputFormat = inputFormat,
                    cropScale = cropScale.coerceIn(1.0f, 3.5f)
                )
                custom[idx] = updated
                catalog.saveCustomCatalog(custom)
                if (activeEntry?.key == modelKey) {
                    activeEntry = updated
                    this.inputFormat = updated.inputFormat
                    this.activeCropScale = updated.cropScale
                    info = info.copy(
                        inputFormat = updated.inputFormat,
                        cropScale = updated.cropScale
                    )
                }
                info
            }
        }
    }

    override fun removeCustomModel(modelKey: String): AntiSpoofModelInfo = gpuRuntime.execute {
        synchronized(lock) {
            if (modelKey == AntiSpoofModelCatalog.BUNDLED_MODEL_KEY) {
                return@synchronized info
            }
            val custom = catalog.loadCustomCatalog().toMutableList()
            val target = custom.firstOrNull { it.key == modelKey }
            if (target != null) {
                catalog.customModelFile(target.storedFileName).delete()
                custom.removeAll { it.key == modelKey }
                catalog.saveCustomCatalog(custom)
            }
            val wasActive = activeEntry?.key == modelKey || catalog.readPersistedActiveKey() == modelKey
            if (wasActive) {
                catalog.persistActiveKey(AntiSpoofModelCatalog.BUNDLED_MODEL_KEY)
                loadByKeyLocked(AntiSpoofModelCatalog.BUNDLED_MODEL_KEY)
            } else {
                info
            }
        }
    }

    override fun removeCustomModel(): AntiSpoofModelInfo {
        val activeKey = synchronized(lock) { activeEntry?.key ?: catalog.readPersistedActiveKey() }
        return if (activeKey == AntiSpoofModelCatalog.BUNDLED_MODEL_KEY) {
            getModelInfo()
        } else {
            removeCustomModel(activeKey)
        }
    }

    override fun evaluate(
        alignedFaceBitmap: Bitmap,
        sensitivity: Float,
        enabled: Boolean,
        contextFaceBitmap: Bitmap?
    ): AntiSpoofResult {
        if (!enabled) return AntiSpoofResult.Skipped()
        val threshold = AntiSpoofAnalyzer.thresholdForSensitivity(sensitivity)
        val signalResult = AntiSpoofAnalyzer.analyzeBitmap(alignedFaceBitmap, sensitivity)

        val modelLiveScore = gpuRuntime.execute {
            synchronized(lock) {
                val inputBitmap = if (
                    activeCropScale >= 1.5f &&
                    contextFaceBitmap != null &&
                    !contextFaceBitmap.isRecycled
                ) {
                    contextFaceBitmap
                } else {
                    alignedFaceBitmap
                }
                runModelInferenceLocked(inputBitmap)
            }
        }

        return if (modelLiveScore != null) {
            // Hybrid blend: 85% neural PAD model + 15% physical screen/glare screening
            // prevents normal ceiling/sunlight highlights from falsely flagging real faces.
            val blendedScore = (modelLiveScore * 0.85f + signalResult.liveScore * 0.15f).coerceIn(0f, 1f)
            val strongLiveNeural = modelLiveScore >= 0.72f && signalResult.reason != "SCREEN_MOIRE_DETECTED"
            val combinedScore = if (strongLiveNeural) maxOf(blendedScore, threshold) else blendedScore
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

    private fun runModelInferenceLocked(bitmap: Bitmap): Float? {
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

        if (inputDataType == DataType.FLOAT32) {
            val encoded = encodePixelsToFloatArray(pixels, inputWidth, inputHeight, inputIsNchw, inputFormat)
            for (v in encoded) buf.putFloat(v)
        } else {
            val useBgr = inputFormat == PadInputFormat.BGR_0_255
            if (inputIsNchw) {
                for (c in 0..2) {
                    for (p in pixels) {
                        val value = channelByte(p, c, useBgr)
                        buf.put(value.toByte())
                    }
                }
            } else {
                for (p in pixels) {
                    buf.put(channelByte(p, 0, useBgr).toByte())
                    buf.put(channelByte(p, 1, useBgr).toByte())
                    buf.put(channelByte(p, 2, useBgr).toByte())
                }
            }
        }
        buf.rewind()
        return buf
    }

    private fun resolveEntryLocked(key: String): AntiSpoofCatalogEntry? {
        if (key == AntiSpoofModelCatalog.BUNDLED_MODEL_KEY) {
            return catalog.ensureBundledEntry()
        }
        val custom = catalog.loadCustomCatalog().firstOrNull { it.key == key } ?: return null
        return if (catalog.customModelFile(custom.storedFileName).exists()) custom else null
    }

    private fun loadByKeyLocked(key: String): AntiSpoofModelInfo {
        val entry = resolveEntryLocked(key) ?: catalog.ensureBundledEntry()
        if (entry == null) {
            closeInternal()
            info = AntiSpoofModelInfo(
                activeBackend = "BUILTIN_HEURISTIC",
                errorReason = "No anti-spoof model asset available."
            )
            return info
        }
        return loadEntryLocked(entry)
    }

    private fun loadEntryLocked(entry: AntiSpoofCatalogEntry): AntiSpoofModelInfo {
        closeInternal()
        return runCatching {
            val mapped = if (entry.isBuiltIn) {
                catalog.openAssetByteBuffer(entry.storedFileName)
            } else {
                val file = catalog.customModelFile(entry.storedFileName)
                require(file.exists() && file.length() >= AntiSpoofModelCatalog.MIN_MODEL_BYTES) {
                    "Custom anti-spoof model file is missing or invalid."
                }
                FileInputStream(file).channel.use { ch ->
                    ch.map(FileChannel.MapMode.READ_ONLY, 0, file.length())
                }
            }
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
            val outTensor = tflite.getOutputTensor(0)
            val spec = AntiSpoofModelCatalog.parsePadTensorSpec(inTensor.shape(), outTensor.shape())

            gpuDelegate = createdDelegate
            interpreter = tflite
            activeEntry = entry
            inputWidth = spec.inputWidth
            inputHeight = spec.inputHeight
            inputIsNchw = spec.isNchw
            inputFormat = entry.inputFormat
            activeCropScale = entry.cropScale
            inputDataType = inTensor.dataType()
            outputLen = spec.outputClasses
            outputDataType = outTensor.dataType()
            info = AntiSpoofModelInfo(
                isCustomModelLoaded = !entry.isBuiltIn,
                isModelLoaded = true,
                modelKey = entry.key,
                isBuiltIn = entry.isBuiltIn,
                modelName = entry.displayName,
                inputWidth = spec.inputWidth,
                inputHeight = spec.inputHeight,
                isNchw = spec.isNchw,
                inputFormat = entry.inputFormat,
                cropScale = entry.cropScale,
                outputClasses = spec.outputClasses,
                sha256 = entry.sha256,
                fileSizeBytes = entry.fileSizeBytes,
                activeBackend = activeBackend
            )
            info
        }.getOrElse { err ->
            closeInternal()
            info = AntiSpoofModelInfo(
                isCustomModelLoaded = false,
                isModelLoaded = false,
                modelKey = entry.key,
                isBuiltIn = entry.isBuiltIn,
                activeBackend = "BUILTIN_HEURISTIC",
                errorReason = err.message ?: "Failed to load anti-spoof model."
            )
            info
        }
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
        activeEntry = null
        reusableInputBuffer = null
        reusablePixels = IntArray(0)
    }

    companion object {
        private fun channelByte(argb: Int, channelIdx: Int, bgr: Boolean): Int {
            val r = (argb shr 16) and 0xFF
            val g = (argb shr 8) and 0xFF
            val b = argb and 0xFF
            return when (channelIdx) {
                0 -> if (bgr) b else r
                1 -> g
                else -> if (bgr) r else b
            }
        }

        /**
         * Pure pixel-to-tensor encoder supporting NHWC/NCHW layouts and BGR[0..255] / RGB[0..1] / RGB[-1..1].
         */
        fun encodePixelsToFloatArray(
            pixels: IntArray,
            width: Int,
            height: Int,
            isNchw: Boolean,
            format: PadInputFormat
        ): FloatArray {
            val count = width * height
            val out = FloatArray(count * 3)
            val useBgr = format == PadInputFormat.BGR_0_255
            fun norm(v: Int): Float = when (format) {
                PadInputFormat.BGR_0_255 -> v.toFloat()
                PadInputFormat.RGB_0_1 -> v / 255f
                PadInputFormat.RGB_MINUS_ONE_TO_ONE -> (v - 127.5f) / 127.5f
            }
            if (isNchw) {
                for (i in 0 until count) {
                    val p = pixels[i]
                    out[i] = norm(channelByte(p, 0, useBgr))
                    out[count + i] = norm(channelByte(p, 1, useBgr))
                    out[count * 2 + i] = norm(channelByte(p, 2, useBgr))
                }
            } else {
                var o = 0
                for (i in 0 until count) {
                    val p = pixels[i]
                    out[o++] = norm(channelByte(p, 0, useBgr))
                    out[o++] = norm(channelByte(p, 1, useBgr))
                    out[o++] = norm(channelByte(p, 2, useBgr))
                }
            }
            return out
        }

        fun interpretLiveProbability(outputs: FloatArray): Float = when (outputs.size) {
            1 -> {
                val v = outputs[0]
                if (v in 0f..1f) v else (1f / (1f + exp(-v)))
            }
            2 -> {
                val probs = ensureSoftmax(outputs)
                // Convention: index 1 = live/real, index 0 = spoof.
                probs[1].coerceIn(0f, 1f)
            }
            3 -> {
                val probs = ensureSoftmax(outputs)
                // Silent-Face 3-class convention: index 1 = real face, indices 0/2 = spoof types.
                probs[1].coerceIn(0f, 1f)
            }
            else -> 0.5f
        }

        fun ensureSoftmax(raw: FloatArray): FloatArray {
            val sum = raw.sum()
            if (raw.all { it in 0f..1f } && sum in 0.95f..1.05f) return raw
            val maxVal = raw.maxOrNull() ?: 0f
            val exps = FloatArray(raw.size) { i -> exp(raw[i] - maxVal) }
            val denom = exps.sum().coerceAtLeast(1e-6f)
            return FloatArray(raw.size) { i -> exps[i] / denom }
        }
    }
}
