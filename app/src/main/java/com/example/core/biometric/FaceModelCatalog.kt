package com.example.core.biometric

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.security.MessageDigest

internal data class CatalogEntry(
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
) {
    fun toOption(isActive: Boolean): BiometricModelOption = BiometricModelOption(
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
}

internal data class ProbedTensorSpec(
    val inputWidth: Int,
    val inputHeight: Int,
    val embeddingDim: Int
)

internal data class StreamedModelResult(
    val sha256: String,
    val sizeBytes: Long
)

/**
 * Manages the on-disk catalog, registry JSON, bundled asset metadata,
 * tensor validation, and bounded streaming import for `.tflite` face models.
 */
internal class FaceModelCatalog(private val appContext: Context) {
    private var bundledEntryCache: CatalogEntry? = null

    fun modelsRootDir(): File =
        File(appContext.filesDir, MODELS_DIR).apply { if (!exists()) mkdirs() }

    fun customModelsDir(): File =
        File(modelsRootDir(), CUSTOM_MODELS_SUBDIR).apply { if (!exists()) mkdirs() }

    fun customModelFile(storedFileName: String): File =
        File(customModelsDir(), storedFileName)

    private fun registryFile(): File = File(modelsRootDir(), REGISTRY_FILE)

    private fun activeKeyFile(): File = File(modelsRootDir(), ACTIVE_MODEL_KEY_FILE)

    fun readPersistedActiveKey(): String =
        runCatching {
            val file = activeKeyFile()
            if (file.exists()) file.readText().trim() else TfliteFaceEmbeddingEngine.BUNDLED_MODEL_KEY
        }.getOrDefault(TfliteFaceEmbeddingEngine.BUNDLED_MODEL_KEY)

    fun persistActiveKey(key: String) {
        runCatching { activeKeyFile().writeText(key) }
    }

    fun migrateLegacySingleModelIfNeeded() {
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

    fun loadCustomCatalog(): List<CatalogEntry> {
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

    fun saveCustomCatalog(entries: List<CatalogEntry>) {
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

    fun ensureBundledEntry(): CatalogEntry? {
        bundledEntryCache?.let { return it }
        return runCatching {
            val (sha, size) = computeAssetHashAndSize(BUNDLED_ASSET_PATH)
            val buffer = openAssetByteBuffer(BUNDLED_ASSET_PATH)
            val spec = probeByteBuffer(buffer)
            CatalogEntry(
                key = TfliteFaceEmbeddingEngine.BUNDLED_MODEL_KEY,
                displayName = TfliteFaceEmbeddingEngine.BUNDLED_DISPLAY_NAME,
                fileName = TfliteFaceEmbeddingEngine.BUNDLED_FILE_NAME,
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

    fun openAssetByteBuffer(assetPath: String = BUNDLED_ASSET_PATH): ByteBuffer {
        return runCatching {
            appContext.assets.openFd(assetPath).use { afd ->
                FileInputStream(afd.fileDescriptor).channel.use { channel ->
                    channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
                }
            }
        }.getOrElse {
            val bytes = appContext.assets.open(assetPath).use { stream ->
                readBounded(stream, MAX_MODEL_BYTES.toLong())
            }
            ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
                put(bytes)
                rewind()
            }
        }
    }

    private fun computeAssetHashAndSize(assetPath: String): Pair<String, Long> {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        val buf = ByteArray(STREAM_BUFFER_BYTES)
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

    fun sha256Stream(stream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(STREAM_BUFFER_BYTES)
        while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            digest.update(buf, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Streams a model from [input] directly into [destTempFile] without loading the entire
     * file into JVM heap, enforcing size limits and TFLite magic header bytes on the fly.
     */
    fun streamToTempFileAndValidate(
        input: InputStream,
        destTempFile: File,
        minBytes: Long = MIN_MODEL_BYTES.toLong(),
        maxBytes: Long = MAX_MODEL_BYTES.toLong()
    ): StreamedModelResult {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(STREAM_BUFFER_BYTES)
        val header = ByteArray(8)
        var headerFilled = 0
        var total = 0L

        try {
            FileOutputStream(destTempFile).use { output ->
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    require(total <= maxBytes) {
                        "Model size exceeds maximum allowed limit (150 MB)."
                    }
                    if (headerFilled < header.size) {
                        val copyLen = minOf(header.size - headerFilled, read)
                        System.arraycopy(buf, 0, header, headerFilled, copyLen)
                        headerFilled += copyLen
                        if (headerFilled == header.size) {
                            require(hasValidTfliteMagic(header)) {
                                "Selected file is not a valid TensorFlow Lite FlatBuffer (.tflite)."
                            }
                        }
                    }
                    digest.update(buf, 0, read)
                    output.write(buf, 0, read)
                }
            }
            require(total in minBytes..maxBytes) {
                "Model size invalid ($total bytes). Expected 100 KB – 150 MB."
            }
            require(headerFilled == header.size && hasValidTfliteMagic(header)) {
                "Selected file is not a valid TensorFlow Lite FlatBuffer (.tflite)."
            }
            val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            return StreamedModelResult(sha256 = sha256, sizeBytes = total)
        } catch (t: Throwable) {
            destTempFile.delete()
            throw t
        }
    }

    fun probeModelFile(file: File): ProbedTensorSpec {
        val buffer = FileInputStream(file).channel.use { channel ->
            channel.map(FileChannel.MapMode.READ_ONLY, 0, file.length())
        }
        return probeByteBuffer(buffer)
    }

    fun probeByteBuffer(buffer: ByteBuffer): ProbedTensorSpec {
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

    fun resolveDisplayName(uri: Uri, fallback: String): String {
        val queried = runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (col >= 0 && cursor.moveToFirst()) cursor.getString(col) else null
            }
        }.getOrNull()
        return queried?.takeIf { it.isNotBlank() } ?: fallback
    }

    fun sanitizeFileName(raw: String): String {
        val segment = raw.substringAfterLast('/').substringAfterLast(':').trim()
        val cleaned = segment.replace(Regex("[^A-Za-z0-9._\\- ]"), "_").trim()
        val base = cleaned.ifBlank { "custom_face_model.tflite" }
        return if (base.endsWith(".tflite", ignoreCase = true)) base else "$base.tflite"
    }

    fun sanitizeDisplayName(fileName: String, existing: List<CatalogEntry>): String {
        val stem = fileName.removeSuffix(".tflite").removeSuffix(".TFLITE")
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(44)
            .ifBlank { "Custom Face Model" }
        val existingNames = existing.map { it.displayName.lowercase() }.toSet()
        if (stem.lowercase() !in existingNames &&
            stem.lowercase() != TfliteFaceEmbeddingEngine.BUNDLED_DISPLAY_NAME.lowercase()
        ) {
            return stem
        }
        var suffix = 2
        while ("$stem ($suffix)".lowercase() in existingNames) {
            suffix++
        }
        return "$stem ($suffix)"
    }

    fun hasValidTfliteMagic(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        return bytes[4] == 'T'.code.toByte() &&
            bytes[5] == 'F'.code.toByte() &&
            bytes[6] == 'L'.code.toByte() &&
            bytes[7] == '3'.code.toByte()
    }

    private fun readBounded(input: InputStream, maxBytes: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(STREAM_BUFFER_BYTES)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            total += read
            require(total <= maxBytes) { "Asset exceeds maximum allowed size." }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    companion object {
        const val BUNDLED_ASSET_PATH = "models/facenet_512.tflite"
        const val MIN_MODEL_BYTES = 100 * 1024
        const val MAX_MODEL_BYTES = 150 * 1024 * 1024

        private const val MODELS_DIR = "models"
        private const val CUSTOM_MODELS_SUBDIR = "custom"
        private const val REGISTRY_FILE = "registry.json"
        private const val ACTIVE_MODEL_KEY_FILE = "active_model_key.txt"
        private const val LEGACY_IMPORTED_MODEL_FILE = "face_embedding.tflite"
        private const val STREAM_BUFFER_BYTES = 64 * 1024
    }
}
