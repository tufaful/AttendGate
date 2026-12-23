package com.example.core.biometric

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.UUID
import kotlin.math.sqrt

interface FaceEmbeddingEngine {
    fun getModelInfo(): ModelInfo
    fun listAvailableModels(): List<BiometricModelOption>
    fun reloadModel(): ModelInfo
    fun setHardwareAccelerationMode(mode: HardwareAccelerationMode): ModelInfo = getModelInfo()
    fun selectModel(modelKey: String): Result<ModelInfo>
    fun importModelFromUri(
        uri: Uri,
        displayName: String,
        activateImmediately: Boolean = false
    ): Result<BiometricModelOption>
    fun importModelFromBytes(
        bytes: ByteArray,
        displayName: String,
        activateImmediately: Boolean = false
    ): Result<BiometricModelOption>
    fun removeCustomModel(modelKey: String): Result<ModelInfo>
    fun exportImportedModelBytes(): ByteArray?
    fun removeImportedModel(): ModelInfo
    fun extractEmbedding(
        alignedFaceBitmap: Bitmap,
        normalizationMode: ModelNormalizationMode = ModelNormalizationMode.MINUS_ONE_TO_ONE
    ): EmbeddingResult
    fun close()
}

/**
 * Production LiteRT / TensorFlow Lite face-embedding extractor with multi-model library support.
 *
 * Strictly separates biometric recognition from ML Kit face detection:
 * - Permanently registers the bundled default model (`assets/models/facenet_512.tflite`)
 *   which can NEVER be deleted or removed.
 * - Delegates catalog persistence, validation, and bounded streaming `.tflite` import
 *   to [FaceModelCatalog].
 */
class TfliteFaceEmbeddingEngine(private val context: Context) : FaceEmbeddingEngine {
    private val appContext = context.applicationContext
    private val catalog = FaceModelCatalog(appContext)
    private val lock = Any()
    private val gpuRuntime = LiteRtGpuRuntime("attendgate-litert-face")
    private var interpreter: Interpreter? = null
    private var gpuDelegate: GpuDelegate? = null
    private var hardwareMode: HardwareAccelerationMode = HardwareAccelerationMode.AUTO_GPU_FALLBACK
    private var inputWidth: Int = 0
    private var inputHeight: Int = 0
    private var inputDataType: DataType = DataType.FLOAT32
    private var outputDim: Int = 0
    private var outputDataType: DataType = DataType.FLOAT32
    private var activeModelKey: String = BUNDLED_MODEL_KEY
    private var reusableInputBuffer: ByteBuffer? = null
    private var reusableInputCapacity: Int = 0
    private var reusablePixels: IntArray = IntArray(0)
    private var reusableFloatOut: Array<FloatArray>? = null
    private var reusableByteOut: Array<ByteArray>? = null
    private var currentInfo: ModelInfo = ModelInfo(
        isAvailable = false,
        errorReason = "No validated face recognition .tflite model installed."
    )

    init {
        synchronized(lock) {
            catalog.migrateLegacySingleModelIfNeeded()
            activeModelKey = catalog.readPersistedActiveKey().ifBlank { BUNDLED_MODEL_KEY }
        }
        reloadModel()
    }

    override fun getModelInfo(): ModelInfo = synchronized(lock) { currentInfo }

    override fun listAvailableModels(): List<BiometricModelOption> = synchronized(lock) {
        val result = mutableListOf<BiometricModelOption>()
        val bundled = catalog.ensureBundledEntry()
        if (bundled != null) {
            result.add(bundled.toOption(isActive = currentInfo.isAvailable && currentInfo.modelKey == bundled.key))
        }
        for (entry in catalog.loadCustomCatalog()) {
            val file = catalog.customModelFile(entry.storedFileName)
            if (file.exists() && file.length() >= FaceModelCatalog.MIN_MODEL_BYTES) {
                result.add(entry.toOption(isActive = currentInfo.isAvailable && currentInfo.modelKey == entry.key))
            }
        }
        result
    }

    override fun reloadModel(): ModelInfo = gpuRuntime.execute {
        synchronized(lock) { reloadModelLocked() }
    }

    override fun setHardwareAccelerationMode(mode: HardwareAccelerationMode): ModelInfo = gpuRuntime.execute {
        synchronized(lock) {
            if (hardwareMode == mode && currentInfo.isAvailable) return@synchronized currentInfo
            hardwareMode = mode
            reloadModelLocked()
        }
    }

    private fun reloadModelLocked(): ModelInfo {
        closeInternal()
        val desiredKey = catalog.readPersistedActiveKey().ifBlank { BUNDLED_MODEL_KEY }

        if (desiredKey != BUNDLED_MODEL_KEY) {
            val custom = catalog.loadCustomCatalog().firstOrNull { it.key == desiredKey }
            if (custom != null) {
                val file = catalog.customModelFile(custom.storedFileName)
                if (file.exists() && file.length() >= FaceModelCatalog.MIN_MODEL_BYTES) {
                    val loaded = loadFromFile(
                        file = file,
                        modelKey = custom.key,
                        modelId = custom.displayName,
                        sourceLabel = "Custom model",
                        isBuiltIn = false,
                        knownSha256 = custom.sha256
                    )
                    if (loaded.isAvailable) {
                        activeModelKey = custom.key
                        return loaded
                    }
                }
            }
        }

        val bundledAttempt = loadBundledDefaultInternal()
        if (bundledAttempt != null && bundledAttempt.isAvailable) {
            activeModelKey = BUNDLED_MODEL_KEY
            catalog.persistActiveKey(BUNDLED_MODEL_KEY)
            return bundledAttempt
        }

        currentInfo = ModelInfo(
            isAvailable = false,
            errorReason = "No validated face recognition .tflite model found."
        )
        return currentInfo
    }

    override fun selectModel(modelKey: String): Result<ModelInfo> = gpuRuntime.execute {
        synchronized(lock) {
            runCatching {
            if (modelKey == BUNDLED_MODEL_KEY) {
                closeInternal()
                val loaded = loadBundledDefaultInternal()
                    ?: error("Built-in FaceNet 512 model asset could not be loaded.")
                check(loaded.isAvailable) {
                    loaded.errorReason ?: "Built-in FaceNet 512 model failed to initialize."
                }
                activeModelKey = BUNDLED_MODEL_KEY
                catalog.persistActiveKey(BUNDLED_MODEL_KEY)
                return@runCatching loaded
            }

            val entry = catalog.loadCustomCatalog().firstOrNull { it.key == modelKey }
                ?: error("Selected custom model was not found in library.")
            val file = catalog.customModelFile(entry.storedFileName)
            check(file.exists() && file.length() >= FaceModelCatalog.MIN_MODEL_BYTES) {
                "Selected model file is missing from device storage."
            }

            val previousKey = activeModelKey
            closeInternal()
            val loaded = loadFromFile(
                file = file,
                modelKey = entry.key,
                modelId = entry.displayName,
                sourceLabel = "Custom model",
                isBuiltIn = false,
                knownSha256 = entry.sha256
            )
            if (!loaded.isAvailable) {
                catalog.persistActiveKey(previousKey)
                reloadModel()
                error(loaded.errorReason ?: "Failed to activate selected model.")
            }
            activeModelKey = entry.key
            catalog.persistActiveKey(entry.key)
            loaded
            }
        }
    }

    override fun importModelFromUri(
        uri: Uri,
        displayName: String,
        activateImmediately: Boolean
    ): Result<BiometricModelOption> = gpuRuntime.execute {
        synchronized(lock) {
            runCatching {
                val resolvedName = catalog.resolveDisplayName(uri, displayName)
                appContext.contentResolver.openInputStream(uri)?.use { stream ->
                    importModelFromStream(stream, resolvedName, activateImmediately)
                } ?: error("Unable to open selected model file.")
            }
        }
    }

    override fun importModelFromBytes(
        bytes: ByteArray,
        displayName: String,
        activateImmediately: Boolean
    ): Result<BiometricModelOption> = gpuRuntime.execute {
        synchronized(lock) {
            runCatching {
                require(bytes.size in FaceModelCatalog.MIN_MODEL_BYTES..FaceModelCatalog.MAX_MODEL_BYTES) {
                    "Model size invalid (${bytes.size} bytes). Expected 100 KB – 150 MB."
                }
                require(catalog.hasValidTfliteMagic(bytes)) {
                    "Selected file is not a valid TensorFlow Lite FlatBuffer (.tflite)."
                }
                ByteArrayInputStream(bytes).use { stream ->
                    importModelFromStream(stream, displayName, activateImmediately)
                }
            }
        }
    }

    private fun importModelFromStream(
        input: InputStream,
        displayName: String,
        activateImmediately: Boolean
    ): BiometricModelOption {
        val modelKey = "custom:${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val storedFileName = "${modelKey.replace(":", "_")}.tflite"
        val destFile = catalog.customModelFile(storedFileName)
        val tempFile = File(destFile.parentFile, "$storedFileName.tmp")

        val streamed = catalog.streamToTempFileAndValidate(input, tempFile)

        // Check duplicate against built-in default model
        val bundled = catalog.ensureBundledEntry()
        if (bundled != null && bundled.sha256 == streamed.sha256) {
            tempFile.delete()
            if (activateImmediately) {
                selectModel(BUNDLED_MODEL_KEY).getOrThrow()
                return bundled.toOption(isActive = true)
            }
            error("This model is identical to the built-in FaceNet 512 default model.")
        }

        // Check duplicate against existing custom models
        val entries = catalog.loadCustomCatalog().toMutableList()
        val existingDuplicate = entries.firstOrNull { entry ->
            entry.sha256 == streamed.sha256 && catalog.customModelFile(entry.storedFileName).exists()
        }
        if (existingDuplicate != null) {
            tempFile.delete()
            if (activateImmediately) {
                selectModel(existingDuplicate.key).getOrThrow()
                return existingDuplicate.toOption(isActive = true)
            }
            error("This model is already in your library as '${existingDuplicate.displayName}'.")
        }

        val spec = try {
            catalog.probeModelFile(tempFile)
        } catch (e: Throwable) {
            tempFile.delete()
            throw e
        }

        if (destFile.exists()) destFile.delete()
        check(tempFile.renameTo(destFile)) { "Failed to persist verified model file." }

        val sanitizedFileName = catalog.sanitizeFileName(displayName)
        val cleanDisplayName = catalog.sanitizeDisplayName(sanitizedFileName, entries)
        val newEntry = CatalogEntry(
            key = modelKey,
            displayName = cleanDisplayName,
            fileName = sanitizedFileName,
            storedFileName = storedFileName,
            isBuiltIn = false,
            inputWidth = spec.inputWidth,
            inputHeight = spec.inputHeight,
            embeddingDim = spec.embeddingDim,
            sha256 = streamed.sha256,
            fileSizeBytes = streamed.sizeBytes,
            importedAtUtcMs = System.currentTimeMillis()
        )
        entries.add(newEntry)
        catalog.saveCustomCatalog(entries)

        return if (activateImmediately) {
            selectModel(newEntry.key).getOrThrow()
            newEntry.toOption(isActive = true)
        } else {
            newEntry.toOption(isActive = false)
        }
    }

    override fun removeCustomModel(modelKey: String): Result<ModelInfo> = gpuRuntime.execute {
        synchronized(lock) {
            runCatching {
                require(modelKey != BUNDLED_MODEL_KEY) {
                    "Built-in default model cannot be removed."
                }
                val entries = catalog.loadCustomCatalog().toMutableList()
                val index = entries.indexOfFirst { it.key == modelKey }
                require(index >= 0) { "Custom model not found." }
                val removed = entries.removeAt(index)
                val wasActive = activeModelKey == removed.key

                if (wasActive) closeInternal()
                catalog.customModelFile(removed.storedFileName).delete()
                catalog.saveCustomCatalog(entries)

                if (wasActive) {
                    catalog.persistActiveKey(BUNDLED_MODEL_KEY)
                    activeModelKey = BUNDLED_MODEL_KEY
                    reloadModelLocked()
                } else {
                    currentInfo
                }
            }
        }
    }

    override fun exportImportedModelBytes(): ByteArray? = synchronized(lock) {
        if (!currentInfo.isAvailable || currentInfo.isBuiltIn) return null
        val activeCustom = catalog.loadCustomCatalog().firstOrNull { it.key == currentInfo.modelKey } ?: return null
        val file = catalog.customModelFile(activeCustom.storedFileName)
        if (file.exists() && file.length() in FaceModelCatalog.MIN_MODEL_BYTES..FaceModelCatalog.MAX_MODEL_BYTES) {
            runCatching { file.readBytes() }.getOrNull()
        } else {
            null
        }
    }

    override fun removeImportedModel(): ModelInfo = gpuRuntime.execute {
        synchronized(lock) {
            if (!currentInfo.isBuiltIn && currentInfo.modelKey.isNotBlank()) {
                removeCustomModel(currentInfo.modelKey).getOrElse { currentInfo }
            } else {
                currentInfo
            }
        }
    }

    private fun loadBundledDefaultInternal(): ModelInfo? = runCatching {
        val entry = catalog.ensureBundledEntry() ?: return null
        val buffer = catalog.openAssetByteBuffer()
        initializeInterpreter(
            modelBuffer = buffer,
            modelKey = entry.key,
            modelId = entry.displayName,
            sourceLabel = "Built-in default",
            isBuiltIn = true,
            sha256 = entry.sha256,
            fileSizeBytes = entry.fileSizeBytes
        )
    }.getOrNull()

    private fun loadFromFile(
        file: File,
        modelKey: String,
        modelId: String,
        sourceLabel: String,
        isBuiltIn: Boolean,
        knownSha256: String? = null
    ): ModelInfo = runCatching {
        val sha = knownSha256?.takeIf { it.isNotBlank() }
            ?: FileInputStream(file).use { catalog.sha256Stream(it) }
        val buffer = FileInputStream(file).channel.use { channel ->
            channel.map(FileChannel.MapMode.READ_ONLY, 0, file.length())
        }
        initializeInterpreter(
            modelBuffer = buffer,
            modelKey = modelKey,
            modelId = modelId,
            sourceLabel = sourceLabel,
            isBuiltIn = isBuiltIn,
            sha256 = sha,
            fileSizeBytes = file.length()
        )
    }.getOrElse { err ->
        closeInternal()
        currentInfo = ModelInfo(
            isAvailable = false,
            errorReason = err.message ?: "Failed to initialize TFLite interpreter."
        )
        currentInfo
    }

    private fun initializeInterpreter(
        modelBuffer: ByteBuffer,
        modelKey: String,
        modelId: String,
        sourceLabel: String,
        isBuiltIn: Boolean,
        sha256: String,
        fileSizeBytes: Long
    ): ModelInfo {
        val cpuThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        var createdDelegate: GpuDelegate? = null
        var activeBackend = "CPU"
        val tflite = if (hardwareMode == HardwareAccelerationMode.AUTO_GPU_FALLBACK) {
            if (gpuRuntime.tryAcquireEglContext()) {
                try {
                    val delegate = GpuDelegate()
                    createdDelegate = delegate
                    val options = Interpreter.Options().apply {
                        addDelegate(delegate)
                        setNumThreads(cpuThreads)
                    }
                    val gpuInterpreter = Interpreter(modelBuffer, options)
                    activeBackend = "GPU"
                    gpuInterpreter
                } catch (_: Throwable) {
                    runCatching { createdDelegate?.close() }
                    createdDelegate = null
                    gpuRuntime.releaseEglContext()
                    activeBackend = "CPU_FALLBACK"
                    Interpreter(modelBuffer, Interpreter.Options().apply { setNumThreads(cpuThreads) })
                }
            } else {
                activeBackend = "CPU_FALLBACK"
                Interpreter(modelBuffer, Interpreter.Options().apply { setNumThreads(cpuThreads) })
            }
        } else {
            Interpreter(modelBuffer, Interpreter.Options().apply { setNumThreads(cpuThreads) })
        }
        val inTensor = try {
            tflite.getInputTensor(0)
        } catch (t: Throwable) {
            runCatching { tflite.close() }
            runCatching { createdDelegate?.close() }
            throw t
        }
        val inShape = inTensor.shape()
        if (!(inShape.size == 4 && inShape[0] == 1 && inShape[3] == 3)) {
            runCatching { tflite.close() }
            runCatching { createdDelegate?.close() }
            throw IllegalArgumentException(
                "Expected input shape [1, H, W, 3], found ${inShape.contentToString()}."
            )
        }
        val outTensor = tflite.getOutputTensor(0)
        val outShape = outTensor.shape()
        val dim = if (outShape.size == 2 && outShape[0] == 1) outShape[1] else -1
        if (dim !in 64..2048) {
            runCatching { tflite.close() }
            runCatching { createdDelegate?.close() }
            throw IllegalArgumentException(
                "Expected output embedding shape [1, 64..2048], found ${outShape.contentToString()}."
            )
        }
        gpuDelegate = createdDelegate
        interpreter = tflite
        inputHeight = inShape[1]
        inputWidth = inShape[2]
        inputDataType = inTensor.dataType()
        outputDim = dim
        outputDataType = outTensor.dataType()
        currentInfo = ModelInfo(
            isAvailable = true,
            modelKey = modelKey,
            modelId = modelId,
            sourceLabel = sourceLabel,
            isBuiltIn = isBuiltIn,
            inputWidth = inputWidth,
            inputHeight = inputHeight,
            embeddingDim = outputDim,
            sha256 = sha256,
            fileSizeBytes = fileSizeBytes,
            activeBackend = activeBackend
        )
        return currentInfo
    }

    override fun extractEmbedding(
        alignedFaceBitmap: Bitmap,
        normalizationMode: ModelNormalizationMode
    ): EmbeddingResult = gpuRuntime.execute {
        synchronized(lock) {
            val tflite = interpreter ?: return@synchronized EmbeddingResult.ModelUnavailable(
                currentInfo.errorReason ?: "No face recognition model installed."
            )
        runCatching {
            require(!alignedFaceBitmap.isRecycled) { "Face bitmap was recycled before inference." }
            val resized = if (alignedFaceBitmap.width == inputWidth && alignedFaceBitmap.height == inputHeight) {
                alignedFaceBitmap
            } else {
                Bitmap.createScaledBitmap(alignedFaceBitmap, inputWidth, inputHeight, true)
            }
            val inputBuffer = bitmapToInputBuffer(
                bitmap = resized,
                width = inputWidth,
                height = inputHeight,
                dataType = inputDataType,
                normalizationMode = normalizationMode
            )
            if (resized !== alignedFaceBitmap) resized.recycle()

            val rawEmbedding = when (outputDataType) {
                DataType.FLOAT32 -> {
                    val out = reusableFloatOut?.takeIf { it[0].size == outputDim }
                        ?: Array(1) { FloatArray(outputDim) }.also { reusableFloatOut = it }
                    tflite.run(inputBuffer, out)
                    out[0]
                }
                DataType.UINT8 -> {
                    val out = reusableByteOut?.takeIf { it[0].size == outputDim }
                        ?: Array(1) { ByteArray(outputDim) }.also { reusableByteOut = it }
                    tflite.run(inputBuffer, out)
                    val q = tflite.getOutputTensor(0).quantizationParams()
                    FloatArray(outputDim) { i -> ((out[0][i].toInt() and 0xFF) - q.zeroPoint) * q.scale }
                }
                else -> error("Unsupported model output data type: $outputDataType")
            }

            EmbeddingResult.Success(
                vector = l2Normalize(rawEmbedding),
                modelId = currentInfo.modelId,
                modelSha256 = currentInfo.sha256
            )
        }.getOrElse { err ->
            EmbeddingResult.Failure(err.message ?: "Inference failed")
        }
        }
    }

    private fun bitmapToInputBuffer(
        bitmap: Bitmap,
        width: Int,
        height: Int,
        dataType: DataType,
        normalizationMode: ModelNormalizationMode
    ): ByteBuffer {
        val bytesPerChannel = if (dataType == DataType.FLOAT32) 4 else 1
        val totalChannels = height * width * 3
        val requiredCapacity = totalChannels * bytesPerChannel
        val existingBuffer = reusableInputBuffer
        val buffer = if (existingBuffer != null && reusableInputCapacity == requiredCapacity) {
            existingBuffer.clear()
            existingBuffer
        } else {
            ByteBuffer.allocateDirect(requiredCapacity)
                .order(ByteOrder.nativeOrder())
                .also {
                    reusableInputBuffer = it
                    reusableInputCapacity = requiredCapacity
                }
        }
        val pixelCount = width * height
        val pixels = if (reusablePixels.size == pixelCount) {
            reusablePixels
        } else {
            IntArray(pixelCount).also { reusablePixels = it }
        }
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        if (dataType == DataType.FLOAT32 && normalizationMode == ModelNormalizationMode.FACE_NET_WHITENING) {
            var sum = 0.0
            for (pixel in pixels) {
                sum += ((pixel shr 16) and 0xFF) + ((pixel shr 8) and 0xFF) + (pixel and 0xFF)
            }
            val mean = (sum / totalChannels).toFloat()
            var sqDiff = 0.0
            for (pixel in pixels) {
                val dr = ((pixel shr 16) and 0xFF) - mean
                val dg = ((pixel shr 8) and 0xFF) - mean
                val db = (pixel and 0xFF) - mean
                sqDiff += dr * dr + dg * dg + db * db
            }
            val std = sqrt((sqDiff / totalChannels).coerceAtLeast(0.0)).toFloat()
            val stdAdj = kotlin.math.max(std, 1.0f / sqrt(totalChannels.toFloat()))
            for (pixel in pixels) {
                buffer.putFloat((((pixel shr 16) and 0xFF) - mean) / stdAdj)
                buffer.putFloat((((pixel shr 8) and 0xFF) - mean) / stdAdj)
                buffer.putFloat(((pixel and 0xFF) - mean) / stdAdj)
            }
        } else {
            for (pixel in pixels) {
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                if (dataType == DataType.FLOAT32) {
                    when (normalizationMode) {
                        ModelNormalizationMode.ZERO_TO_ONE -> {
                            buffer.putFloat(r / 255.0f)
                            buffer.putFloat(g / 255.0f)
                            buffer.putFloat(b / 255.0f)
                        }
                        else -> {
                            buffer.putFloat((r - 127.5f) / 128.0f)
                            buffer.putFloat((g - 127.5f) / 128.0f)
                            buffer.putFloat((b - 127.5f) / 128.0f)
                        }
                    }
                } else {
                    buffer.put(r.toByte())
                    buffer.put(g.toByte())
                    buffer.put(b.toByte())
                }
            }
        }
        buffer.rewind()
        return buffer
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
        reusableInputCapacity = 0
        reusablePixels = IntArray(0)
        reusableFloatOut = null
        reusableByteOut = null
    }

    companion object {
        const val BUNDLED_MODEL_KEY = "bundled:facenet_512"
        const val BUNDLED_DISPLAY_NAME = "FaceNet 512"
        const val BUNDLED_FILE_NAME = "facenet_512.tflite"

        fun l2Normalize(input: FloatArray): FloatArray {
            var sumSq = 0.0
            for (v in input) sumSq += v * v
            val norm = sqrt(sumSq).toFloat()
            if (norm <= 1e-12f) return input.copyOf()
            return FloatArray(input.size) { i -> input[i] / norm }
        }
    }
}
