package com.example.core.biometric

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.sqrt

interface FaceEmbeddingEngine {
    fun getModelInfo(): ModelInfo
    fun listAvailableModels(): List<BiometricModelOption>
    fun reloadModel(): ModelInfo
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
 * Production TensorFlow Lite face-embedding extractor with multi-model library support.
 *
 * Strictly separates biometric recognition from ML Kit face detection:
 * - Permanently registers the bundled default model (`assets/models/facenet_512.tflite`)
 *   which can NEVER be deleted or removed.
 * - Supports storing multiple admin-imported custom `.tflite` models inside app-private
 *   storage (`files/models/custom/`) with a JSON catalog manifest (`files/models/registry.json`).
 * - Verifies TFLite FlatBuffer magic bytes (`TFL3`), tensor shapes (`[1,H,W,3] -> [1,64..2048]`),
 *   and SHA-256 integrity hashes.
 * - Persists active model selection across restarts and falls back safely to the built-in
 *   `facenet_512` model if a custom file is unavailable or removed.
 */
class TfliteFaceEmbeddingEngine(private val context: Context) : FaceEmbeddingEngine {
    private val appContext = context.applicationContext
    private val lock = Any()
    private var interpreter: Interpreter? = null
    private var inputWidth: Int = 0
    private var inputHeight: Int = 0
    private var inputDataType: DataType = DataType.FLOAT32
    private var outputDim: Int = 0
    private var outputDataType: DataType = DataType.FLOAT32
    private var activeModelKey: String = BUNDLED_MODEL_KEY
    private var bundledEntryCache: CatalogEntry? = null
    private var currentInfo: ModelInfo = ModelInfo(
        isAvailable = false,
        errorReason = "No validated face recognition .tflite model installed."
    )

    private data class CatalogEntry(
        val key: String,
        val displayName: String,
        val fileName: String,
        val storedFileName: String,
        val isBuiltIn: Boolean,
        val inputWidth: Int,
        val inputHeight: Int,
        val embeddingDim: Int,
        val sha256: String,
        val fileSizeBytes: Long,
        val importedAtUtcMs: Long? = null
    )

    private data class ProbedTensorSpec(
        val inputWidth: Int,
        val inputHeight: Int,
        val embeddingDim: Int
    )

    init {
        synchronized(lock) {
            migrateLegacySingleModelIfNeeded()
            activeModelKey = readPersistedActiveKey().ifBlank { BUNDLED_MODEL_KEY }
        }
        reloadModel()
    }

    override fun getModelInfo(): ModelInfo = synchronized(lock) { currentInfo }

    override fun listAvailableModels(): List<BiometricModelOption> = synchronized(lock) {
        val result = mutableListOf<BiometricModelOption>()
        val bundled = ensureBundledEntry()
        if (bundled != null) {
            result.add(bundled.toOption(isActive = currentInfo.isAvailable && currentInfo.modelKey == bundled.key))
        }
        val customEntries = loadCustomCatalog()
        for (entry in customEntries) {
            val file = customModelFile(entry.storedFileName)
            if (file.exists() && file.length() >= MIN_MODEL_BYTES) {
                result.add(entry.toOption(isActive = currentInfo.isAvailable && currentInfo.modelKey == entry.key))
            }
        }
        result
    }

    override fun reloadModel(): ModelInfo = synchronized(lock) {
        closeInternal()
        val desiredKey = readPersistedActiveKey().ifBlank { BUNDLED_MODEL_KEY }

        if (desiredKey != BUNDLED_MODEL_KEY) {
            val custom = loadCustomCatalog().firstOrNull { it.key == desiredKey }
            if (custom != null) {
                val file = customModelFile(custom.storedFileName)
                if (file.exists() && file.length() >= MIN_MODEL_BYTES) {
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
            persistActiveKey(BUNDLED_MODEL_KEY)
            return bundledAttempt
        }

        currentInfo = ModelInfo(
            isAvailable = false,
            errorReason = "No validated face recognition .tflite model found."
        )
        return currentInfo
    }

    override fun selectModel(modelKey: String): Result<ModelInfo> = synchronized(lock) {
        runCatching {
            if (modelKey == BUNDLED_MODEL_KEY) {
                closeInternal()
                val loaded = loadBundledDefaultInternal()
                    ?: error("Built-in FaceNet 512 model asset could not be loaded.")
                check(loaded.isAvailable) {
                    loaded.errorReason ?: "Built-in FaceNet 512 model failed to initialize."
                }
                activeModelKey = BUNDLED_MODEL_KEY
                persistActiveKey(BUNDLED_MODEL_KEY)
                return@runCatching loaded
            }

            val entry = loadCustomCatalog().firstOrNull { it.key == modelKey }
                ?: error("Selected custom model was not found in library.")
            val file = customModelFile(entry.storedFileName)
            check(file.exists() && file.length() >= MIN_MODEL_BYTES) {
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
                // Safely restore previous or default model
                persistActiveKey(previousKey)
                reloadModel()
                error(loaded.errorReason ?: "Failed to activate selected model.")
            }
            activeModelKey = entry.key
            persistActiveKey(entry.key)
            loaded
        }
    }

    override fun importModelFromUri(
        uri: Uri,
        displayName: String,
        activateImmediately: Boolean
    ): Result<BiometricModelOption> = synchronized(lock) {
        runCatching {
            val resolvedName = resolveDisplayName(uri, displayName)
            val bytes = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                val data = stream.readBytes()
                require(data.size in MIN_MODEL_BYTES..MAX_MODEL_BYTES) {
                    "Model size invalid (${data.size} bytes). Expected 100 KB – 150 MB."
                }
                data
            } ?: error("Unable to open selected model file.")
            importModelFromBytes(bytes, resolvedName, activateImmediately).getOrThrow()
        }
    }

    override fun importModelFromBytes(
        bytes: ByteArray,
        displayName: String,
        activateImmediately: Boolean
    ): Result<BiometricModelOption> = synchronized(lock) {
        runCatching {
            require(bytes.size in MIN_MODEL_BYTES..MAX_MODEL_BYTES) {
                "Model size invalid (${bytes.size} bytes). Expected 100 KB – 150 MB."
            }
            require(hasValidTfliteMagic(bytes)) {
                "Selected file is not a valid TensorFlow Lite FlatBuffer (.tflite)."
            }

            val sha256 = sha256Stream(ByteArrayInputStream(bytes))

            // Check duplicate against built-in default model
            val bundled = ensureBundledEntry()
            if (bundled != null && bundled.sha256 == sha256) {
                if (activateImmediately) {
                    selectModel(BUNDLED_MODEL_KEY).getOrThrow()
                    return@runCatching bundled.toOption(isActive = true)
                }
                error("This model is identical to the built-in FaceNet 512 default model.")
            }

            // Check duplicate against existing custom models
            val catalog = loadCustomCatalog().toMutableList()
            val existingDuplicate = catalog.firstOrNull { entry ->
                entry.sha256 == sha256 && customModelFile(entry.storedFileName).exists()
            }
            if (existingDuplicate != null) {
                if (activateImmediately) {
                    selectModel(existingDuplicate.key).getOrThrow()
                    return@runCatching existingDuplicate.toOption(isActive = true)
                }
                error("This model is already in your library as '${existingDuplicate.displayName}'.")
            }

            val sanitizedFileName = sanitizeFileName(displayName)
            val cleanDisplayName = sanitizeDisplayName(sanitizedFileName, catalog)
            val modelKey = "custom:${UUID.randomUUID().toString().replace("-", "").take(12)}"
            val storedFileName = "${modelKey.replace(":", "_")}.tflite"
            val destFile = customModelFile(storedFileName)
            val tempFile = File(destFile.parentFile, "$storedFileName.tmp")

            tempFile.writeBytes(bytes)
            val spec = try {
                probeModelFile(tempFile)
            } catch (e: Throwable) {
                tempFile.delete()
                throw e
            }

            if (destFile.exists()) destFile.delete()
            check(tempFile.renameTo(destFile)) { "Failed to persist verified model file." }

            val newEntry = CatalogEntry(
                key = modelKey,
                displayName = cleanDisplayName,
                fileName = sanitizedFileName,
                storedFileName = storedFileName,
                isBuiltIn = false,
                inputWidth = spec.inputWidth,
                inputHeight = spec.inputHeight,
                embeddingDim = spec.embeddingDim,
                sha256 = sha256,
                fileSizeBytes = bytes.size.toLong(),
                importedAtUtcMs = System.currentTimeMillis()
            )
            catalog.add(newEntry)
            saveCustomCatalog(catalog)

            if (activateImmediately) {
                selectModel(newEntry.key).getOrThrow()
                newEntry.toOption(isActive = true)
            } else {
                newEntry.toOption(isActive = false)
            }
        }
    }

    override fun removeCustomModel(modelKey: String): Result<ModelInfo> = synchronized(lock) {
        runCatching {
            require(modelKey != BUNDLED_MODEL_KEY) {
                "Built-in default model cannot be removed."
            }
            val catalog = loadCustomCatalog().toMutableList()
            val index = catalog.indexOfFirst { it.key == modelKey }
            require(index >= 0) { "Custom model not found." }
            val removed = catalog.removeAt(index)
            val wasActive = activeModelKey == removed.key

            if (wasActive) {
                closeInternal()
            }
            customModelFile(removed.storedFileName).delete()
            saveCustomCatalog(catalog)

            if (wasActive) {
                persistActiveKey(BUNDLED_MODEL_KEY)
                activeModelKey = BUNDLED_MODEL_KEY
                reloadModel()
            } else {
                currentInfo
            }
        }
    }

    override fun exportImportedModelBytes(): ByteArray? = synchronized(lock) {
        if (!currentInfo.isAvailable || currentInfo.isBuiltIn) {
            return null
        }
        val activeCustom = loadCustomCatalog().firstOrNull { it.key == currentInfo.modelKey } ?: return null
        val file = customModelFile(activeCustom.storedFileName)
        if (file.exists() && file.length() in MIN_MODEL_BYTES..MAX_MODEL_BYTES) {
            runCatching { file.readBytes() }.getOrNull()
        } else {
            null
        }
    }

    override fun removeImportedModel(): ModelInfo = synchronized(lock) {
        if (!currentInfo.isBuiltIn && currentInfo.modelKey.isNotBlank()) {
            removeCustomModel(currentInfo.modelKey).getOrElse { currentInfo }
        } else {
            currentInfo
        }
    }

    private fun modelsRootDir(): File =
        File(appContext.filesDir, MODELS_DIR).apply { if (!exists()) mkdirs() }

    private fun customModelsDir(): File =
        File(modelsRootDir(), CUSTOM_MODELS_SUBDIR).apply { if (!exists()) mkdirs() }

    private fun customModelFile(storedFileName: String): File =
        File(customModelsDir(), storedFileName)

    private fun registryFile(): File = File(modelsRootDir(), REGISTRY_FILE)

    private fun activeKeyFile(): File = File(modelsRootDir(), ACTIVE_MODEL_KEY_FILE)

    private fun readPersistedActiveKey(): String =
        runCatching {
            val file = activeKeyFile()
            if (file.exists()) file.readText().trim() else BUNDLED_MODEL_KEY
        }.getOrDefault(BUNDLED_MODEL_KEY)

    private fun persistActiveKey(key: String) {
        runCatching { activeKeyFile().writeText(key) }
    }

    private fun migrateLegacySingleModelIfNeeded() {
        val legacyFile = File(modelsRootDir(), LEGACY_IMPORTED_MODEL_FILE)
        if (!legacyFile.exists()) return
        if (legacyFile.length() !in MIN_MODEL_BYTES..MAX_MODEL_BYTES) {
            legacyFile.delete()
            return
        }
        runCatching {
            val header = ByteArray(8)
            FileInputStream(legacyFile).use { it.read(header) }
            if (!hasValidTfliteMagic(header)) {
                legacyFile.delete()
                return
            }
            val sha = FileInputStream(legacyFile).use { sha256Stream(it) }
            val bundled = ensureBundledEntry()
            val catalog = loadCustomCatalog().toMutableList()
            val duplicate = (bundled != null && bundled.sha256 == sha) ||
                catalog.any { it.sha256 == sha && customModelFile(it.storedFileName).exists() }
            if (duplicate) {
                legacyFile.delete()
                return
            }
            val spec = probeModelFile(legacyFile)
            val modelKey = "custom:legacy_${sha.take(8)}"
            val storedFileName = "${modelKey.replace(":", "_")}.tflite"
            val destFile = customModelFile(storedFileName)
            if (destFile.exists()) destFile.delete()
            val moved = legacyFile.renameTo(destFile) || run {
                legacyFile.copyTo(destFile, overwrite = true)
                legacyFile.delete()
                true
            }
            if (moved) {
                catalog.add(
                    CatalogEntry(
                        key = modelKey,
                        displayName = "Imported Custom Model",
                        fileName = LEGACY_IMPORTED_MODEL_FILE,
                        storedFileName = storedFileName,
                        isBuiltIn = false,
                        inputWidth = spec.inputWidth,
                        inputHeight = spec.inputHeight,
                        embeddingDim = spec.embeddingDim,
                        sha256 = sha,
                        fileSizeBytes = destFile.length(),
                        importedAtUtcMs = destFile.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
                    )
                )
                saveCustomCatalog(catalog)
                if (!activeKeyFile().exists()) {
                    persistActiveKey(modelKey)
                }
            }
        }.onFailure {
            legacyFile.delete()
        }
    }

    private fun loadCustomCatalog(): List<CatalogEntry> {
        val file = registryFile()
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val key = obj.optString("key")
                    val stored = obj.optString("storedFileName")
                    if (key.isBlank() || stored.isBlank()) continue
                    add(
                        CatalogEntry(
                            key = key,
                            displayName = obj.optString("displayName", "Custom Model"),
                            fileName = obj.optString("fileName", stored),
                            storedFileName = stored,
                            isBuiltIn = false,
                            inputWidth = obj.optInt("inputWidth", 0),
                            inputHeight = obj.optInt("inputHeight", 0),
                            embeddingDim = obj.optInt("embeddingDim", 0),
                            sha256 = obj.optString("sha256", ""),
                            fileSizeBytes = obj.optLong("fileSizeBytes", 0L),
                            importedAtUtcMs = obj.optLong("importedAtUtcMs", 0L).takeIf { it > 0L }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveCustomCatalog(entries: List<CatalogEntry>) {
        val arr = JSONArray()
        for (entry in entries) {
            if (entry.isBuiltIn) continue
            arr.put(
                JSONObject().apply {
                    put("key", entry.key)
                    put("displayName", entry.displayName)
                    put("fileName", entry.fileName)
                    put("storedFileName", entry.storedFileName)
                    put("inputWidth", entry.inputWidth)
                    put("inputHeight", entry.inputHeight)
                    put("embeddingDim", entry.embeddingDim)
                    put("sha256", entry.sha256)
                    put("fileSizeBytes", entry.fileSizeBytes)
                    put("importedAtUtcMs", entry.importedAtUtcMs ?: System.currentTimeMillis())
                }
            )
        }
        registryFile().writeText(arr.toString())
    }

    private fun ensureBundledEntry(): CatalogEntry? {
        bundledEntryCache?.let { return it }
        return runCatching {
            val (sha, size) = computeAssetHashAndSize(BUNDLED_ASSET_PATH)
            val buffer = openAssetByteBuffer(BUNDLED_ASSET_PATH)
            val spec = probeByteBuffer(buffer)
            CatalogEntry(
                key = BUNDLED_MODEL_KEY,
                displayName = BUNDLED_DISPLAY_NAME,
                fileName = BUNDLED_FILE_NAME,
                storedFileName = BUNDLED_ASSET_PATH,
                isBuiltIn = true,
                inputWidth = spec.inputWidth,
                inputHeight = spec.inputHeight,
                embeddingDim = spec.embeddingDim,
                sha256 = sha,
                fileSizeBytes = size,
                importedAtUtcMs = null
            ).also { bundledEntryCache = it }
        }.getOrNull()
    }

    private fun loadBundledDefaultInternal(): ModelInfo? {
        return runCatching {
            val entry = ensureBundledEntry() ?: return null
            val buffer = openAssetByteBuffer(BUNDLED_ASSET_PATH)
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
    }

    private fun openAssetByteBuffer(assetPath: String): ByteBuffer {
        return runCatching {
            appContext.assets.openFd(assetPath).use { afd ->
                FileInputStream(afd.fileDescriptor).channel.use { channel ->
                    channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
                }
            }
        }.getOrElse {
            val bytes = appContext.assets.open(assetPath).use { it.readBytes() }
            ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
                put(bytes)
                rewind()
            }
        }
    }

    private fun computeAssetHashAndSize(assetPath: String): Pair<String, Long> {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        val buf = ByteArray(64 * 1024)
        appContext.assets.open(assetPath).use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
                total += read
            }
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        return hex to total
    }

    private fun sha256Stream(stream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            digest.update(buf, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun probeModelFile(file: File): ProbedTensorSpec {
        val buffer = FileInputStream(file).channel.use { channel ->
            channel.map(FileChannel.MapMode.READ_ONLY, 0, file.length())
        }
        return probeByteBuffer(buffer)
    }

    private fun probeByteBuffer(buffer: ByteBuffer): ProbedTensorSpec {
        val options = Interpreter.Options().apply { setNumThreads(1) }
        val probe = Interpreter(buffer, options)
        return try {
            val inShape = probe.getInputTensor(0).shape()
            require(inShape.size == 4 && inShape[0] == 1 && inShape[3] == 3) {
                "Expected input shape [1, H, W, 3], found ${inShape.contentToString()}."
            }
            val outShape = probe.getOutputTensor(0).shape()
            val dim = if (outShape.size == 2 && outShape[0] == 1) outShape[1] else -1
            require(dim in 64..2048) {
                "Expected output embedding shape [1, 64..2048], found ${outShape.contentToString()}."
            }
            ProbedTensorSpec(
                inputHeight = inShape[1],
                inputWidth = inShape[2],
                embeddingDim = dim
            )
        } finally {
            runCatching { probe.close() }
        }
    }

    private fun resolveDisplayName(uri: Uri, fallback: String): String {
        val queried = runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (col >= 0 && cursor.moveToFirst()) cursor.getString(col) else null
            }
        }.getOrNull()
        return queried?.takeIf { it.isNotBlank() } ?: fallback
    }

    private fun sanitizeFileName(raw: String): String {
        val segment = raw.substringAfterLast('/').substringAfterLast(':').trim()
        val cleaned = segment.replace(Regex("[^A-Za-z0-9._\\- ]"), "_").trim()
        val base = cleaned.ifBlank { "custom_face_model.tflite" }
        return if (base.endsWith(".tflite", ignoreCase = true)) base else "$base.tflite"
    }

    private fun sanitizeDisplayName(fileName: String, existing: List<CatalogEntry>): String {
        val stem = fileName.removeSuffix(".tflite").removeSuffix(".TFLITE")
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(44)
            .ifBlank { "Custom Face Model" }
        val existingNames = existing.map { it.displayName.lowercase() }.toSet()
        if (stem.lowercase() !in existingNames && stem.lowercase() != BUNDLED_DISPLAY_NAME.lowercase()) {
            return stem
        }
        var suffix = 2
        while ("$stem ($suffix)".lowercase() in existingNames) {
            suffix++
        }
        return "$stem ($suffix)"
    }

    private fun CatalogEntry.toOption(isActive: Boolean): BiometricModelOption = BiometricModelOption(
        key = key,
        displayName = displayName,
        fileName = fileName,
        isBuiltIn = isBuiltIn,
        isActive = isActive,
        inputWidth = inputWidth,
        inputHeight = inputHeight,
        embeddingDim = embeddingDim,
        sha256 = sha256,
        fileSizeBytes = fileSizeBytes,
        importedAtUtcMs = importedAtUtcMs
    )

    private fun hasValidTfliteMagic(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        return bytes[4] == 'T'.code.toByte() &&
            bytes[5] == 'F'.code.toByte() &&
            bytes[6] == 'L'.code.toByte() &&
            bytes[7] == '3'.code.toByte()
    }

    private fun loadFromFile(
        file: File,
        modelKey: String,
        modelId: String,
        sourceLabel: String,
        isBuiltIn: Boolean,
        knownSha256: String? = null
    ): ModelInfo {
        return runCatching {
            val sha = knownSha256?.takeIf { it.isNotBlank() }
                ?: FileInputStream(file).use { sha256Stream(it) }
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
        val options = Interpreter.Options().apply {
            setNumThreads(2)
        }
        val tflite = Interpreter(modelBuffer, options)
        val inTensor = tflite.getInputTensor(0)
        val inShape = inTensor.shape()
        require(inShape.size == 4 && inShape[0] == 1 && inShape[3] == 3) {
            "Expected input shape [1, H, W, 3], found ${inShape.contentToString()}."
        }
        val outTensor = tflite.getOutputTensor(0)
        val outShape = outTensor.shape()
        val dim = if (outShape.size == 2 && outShape[0] == 1) outShape[1] else -1
        require(dim in 64..2048) {
            "Expected output embedding shape [1, 64..2048], found ${outShape.contentToString()}."
        }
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
            fileSizeBytes = fileSizeBytes
        )
        return currentInfo
    }

    override fun extractEmbedding(
        alignedFaceBitmap: Bitmap,
        normalizationMode: ModelNormalizationMode
    ): EmbeddingResult = synchronized(lock) {
        val tflite = interpreter ?: return EmbeddingResult.ModelUnavailable(
            currentInfo.errorReason ?: "No face recognition model installed."
        )
        runCatching {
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
                    val out = Array(1) { FloatArray(outputDim) }
                    tflite.run(inputBuffer, out)
                    out[0]
                }
                DataType.UINT8 -> {
                    val out = Array(1) { ByteArray(outputDim) }
                    tflite.run(inputBuffer, out)
                    val q = tflite.getOutputTensor(0).quantizationParams()
                    FloatArray(outputDim) { i -> ((out[0][i].toInt() and 0xFF) - q.zeroPoint) * q.scale }
                }
                else -> error("Unsupported model output data type: $outputDataType")
            }

            val normalized = l2Normalize(rawEmbedding)
            EmbeddingResult.Success(
                vector = normalized,
                modelId = currentInfo.modelId,
                modelSha256 = currentInfo.sha256
            )
        }.getOrElse { err ->
            EmbeddingResult.Failure(err.message ?: "Inference failed")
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
        val buffer = ByteBuffer.allocateDirect(totalChannels * bytesPerChannel)
            .order(ByteOrder.nativeOrder())
        val pixels = IntArray(width * height)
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
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                buffer.putFloat((r - mean) / stdAdj)
                buffer.putFloat((g - mean) / stdAdj)
                buffer.putFloat((b - mean) / stdAdj)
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

    override fun close() = synchronized(lock) { closeInternal() }

    private fun closeInternal() {
        runCatching { interpreter?.close() }
        interpreter = null
    }

    companion object {
        const val BUNDLED_MODEL_KEY = "bundled:facenet_512"
        const val BUNDLED_DISPLAY_NAME = "FaceNet 512"
        const val BUNDLED_FILE_NAME = "facenet_512.tflite"

        private const val MODELS_DIR = "models"
        private const val CUSTOM_MODELS_SUBDIR = "custom"
        private const val REGISTRY_FILE = "registry.json"
        private const val ACTIVE_MODEL_KEY_FILE = "active_model_key.txt"
        private const val LEGACY_IMPORTED_MODEL_FILE = "face_embedding.tflite"
        private const val BUNDLED_ASSET_PATH = "models/facenet_512.tflite"
        private const val MIN_MODEL_BYTES = 100 * 1024
        private const val MAX_MODEL_BYTES = 150 * 1024 * 1024

        fun l2Normalize(input: FloatArray): FloatArray {
            var sumSq = 0.0
            for (v in input) sumSq += v * v
            val norm = sqrt(sumSq).toFloat()
            if (norm <= 1e-12f) return input.copyOf()
            return FloatArray(input.size) { i -> input[i] / norm }
        }
    }
}
