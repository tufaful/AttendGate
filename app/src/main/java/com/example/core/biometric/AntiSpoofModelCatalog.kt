package com.example.core.biometric

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import org.tensorflow.lite.Interpreter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.security.MessageDigest

internal data class AntiSpoofCatalogEntry(
    val key: String,
    val displayName: String,
    val fileName: String,
    val storedFileName: String,
    val isBuiltIn: Boolean,
    val inputWidth: Int,
    val inputHeight: Int,
    val isNchw: Boolean,
    val inputFormat: PadInputFormat,
    val cropScale: Float,
    val outputClasses: Int,
    val sha256: String,
    val fileSizeBytes: Long,
    val importedAtUtcMs: Long? = null
) {
    fun toOption(isActive: Boolean): AntiSpoofModelOption = AntiSpoofModelOption(
        key = key,
        displayName = displayName,
        fileName = fileName,
        isBuiltIn = isBuiltIn,
        isActive = isActive,
        inputWidth = inputWidth,
        inputHeight = inputHeight,
        isNchw = isNchw,
        inputFormat = inputFormat,
        cropScale = cropScale,
        outputClasses = outputClasses,
        sha256 = sha256,
        fileSizeBytes = fileSizeBytes,
        importedAtUtcMs = importedAtUtcMs
    )
}

internal data class ProbedPadTensorSpec(
    val inputWidth: Int,
    val inputHeight: Int,
    val isNchw: Boolean,
    val outputClasses: Int
)

/**
 * Manages the on-disk multi-model library, registry JSON, permanently bundled MiniFASNetV2
 * asset metadata, NHWC/NCHW tensor validation, and bounded streaming import for `.tflite` PAD models.
 */
internal class AntiSpoofModelCatalog(private val appContext: Context) {
    private var bundledEntryCache: AntiSpoofCatalogEntry? = null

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
            if (file.exists()) {
                file.readText().trim().ifBlank { BUNDLED_MODEL_KEY }
            } else {
                BUNDLED_MODEL_KEY
            }
        }.getOrDefault(BUNDLED_MODEL_KEY)

    fun persistActiveKey(key: String) {
        runCatching { activeKeyFile().writeText(key) }
    }

    /**
     * Migrates any legacy single imported PAD model (`models/antispoof/pad_model.tflite`)
     * into the multi-model custom library without losing user data.
     */
    fun migrateLegacySingleModelIfNeeded() {
        val legacyFile = File(modelsRootDir(), LEGACY_MODEL_FILE)
        val legacyMeta = File(modelsRootDir(), LEGACY_META_FILE)
        if (!legacyFile.exists()) return
        if (legacyFile.length() !in MIN_MODEL_BYTES..MAX_MODEL_BYTES) {
            legacyFile.delete()
            legacyMeta.delete()
            return
        }
        runCatching {
            val header = ByteArray(8)
            FileInputStream(legacyFile).use { it.read(header) }
            if (!hasValidTfliteMagic(header)) {
                legacyFile.delete()
                legacyMeta.delete()
                return
            }
            val sha = FileInputStream(legacyFile).use { sha256Stream(it) }
            val bundled = ensureBundledEntry()
            val catalog = loadCustomCatalog().toMutableList()
            val duplicate = (bundled != null && bundled.sha256 == sha) ||
                catalog.any { it.sha256 == sha && customModelFile(it.storedFileName).exists() }
            if (duplicate) {
                legacyFile.delete()
                legacyMeta.delete()
                return
            }
            val spec = probeModelFile(legacyFile)
            val modelKey = "custom:pad_legacy_${sha.take(8)}"
            val storedFileName = "${modelKey.replace(":", "_")}.tflite"
            val destFile = customModelFile(storedFileName)
            if (destFile.exists()) destFile.delete()
            val moved = legacyFile.renameTo(destFile) || run {
                legacyFile.copyTo(destFile, overwrite = true)
                legacyFile.delete()
                true
            }
            if (moved) {
                val rawName = if (legacyMeta.exists()) legacyMeta.readText().trim() else ""
                val displayName = rawName.ifBlank { "Imported PAD Model" }
                legacyMeta.delete()
                catalog.add(
                    AntiSpoofCatalogEntry(
                        key = modelKey,
                        displayName = displayName,
                        fileName = LEGACY_MODEL_FILE,
                        storedFileName = storedFileName,
                        isBuiltIn = false,
                        inputWidth = spec.inputWidth,
                        inputHeight = spec.inputHeight,
                        isNchw = spec.isNchw,
                        inputFormat = if (spec.isNchw) PadInputFormat.BGR_0_255 else PadInputFormat.RGB_0_1,
                        cropScale = if (spec.isNchw) 2.7f else 1.2f,
                        outputClasses = spec.outputClasses,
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
            legacyMeta.delete()
        }
    }

    fun loadCustomCatalog(): List<AntiSpoofCatalogEntry> {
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
                    val isNchw = obj.optBoolean("isNchw", false)
                    val defaultFormat = if (isNchw) PadInputFormat.BGR_0_255 else PadInputFormat.RGB_0_1
                    val format = runCatching {
                        PadInputFormat.valueOf(obj.optString("inputFormat", defaultFormat.name))
                    }.getOrDefault(defaultFormat)
                    add(
                        AntiSpoofCatalogEntry(
                            key = key,
                            displayName = obj.optString("displayName", "Custom PAD Model"),
                            fileName = obj.optString("fileName", stored),
                            storedFileName = stored,
                            isBuiltIn = false,
                            inputWidth = obj.optInt("inputWidth", 0),
                            inputHeight = obj.optInt("inputHeight", 0),
                            isNchw = isNchw,
                            inputFormat = format,
                            cropScale = obj.optDouble("cropScale", 2.7).toFloat().coerceIn(1.0f, 3.5f),
                            outputClasses = obj.optInt("outputClasses", 3).coerceIn(1, 3),
                            sha256 = obj.optString("sha256", ""),
                            fileSizeBytes = obj.optLong("fileSizeBytes", 0L),
                            importedAtUtcMs = obj.optLong("importedAtUtcMs", 0L).takeIf { it > 0L }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveCustomCatalog(entries: List<AntiSpoofCatalogEntry>) {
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
                    put("isNchw", entry.isNchw)
                    put("inputFormat", entry.inputFormat.name)
                    put("cropScale", entry.cropScale.toDouble())
                    put("outputClasses", entry.outputClasses)
                    put("sha256", entry.sha256)
                    put("fileSizeBytes", entry.fileSizeBytes)
                    put("importedAtUtcMs", entry.importedAtUtcMs ?: System.currentTimeMillis())
                }
            )
        }
        registryFile().writeText(arr.toString())
    }

    fun ensureBundledEntry(): AntiSpoofCatalogEntry? {
        bundledEntryCache?.let { return it }
        return runCatching {
            val (sha, size) = computeAssetHashAndSize(BUNDLED_ASSET_PATH)
            val buffer = openAssetByteBuffer(BUNDLED_ASSET_PATH)
            val spec = probeByteBuffer(buffer)
            AntiSpoofCatalogEntry(
                key = BUNDLED_MODEL_KEY,
                displayName = BUNDLED_DISPLAY_NAME,
                fileName = BUNDLED_FILE_NAME,
                storedFileName = BUNDLED_ASSET_PATH,
                isBuiltIn = true,
                inputWidth = spec.inputWidth,
                inputHeight = spec.inputHeight,
                isNchw = spec.isNchw,
                inputFormat = PadInputFormat.BGR_0_255,
                cropScale = BUNDLED_CROP_SCALE,
                outputClasses = spec.outputClasses,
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
                readBounded(stream, MAX_MODEL_BYTES)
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

    fun streamToTempFileAndValidate(
        input: InputStream,
        destTempFile: File,
        minBytes: Long = MIN_MODEL_BYTES,
        maxBytes: Long = MAX_MODEL_BYTES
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
                        "Anti-spoof model exceeds maximum allowed size (50 MB)."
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
                "Anti-spoof model size invalid ($total bytes). Expected 50 KB – 50 MB."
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

    fun probeModelFile(file: File): ProbedPadTensorSpec {
        val buffer = FileInputStream(file).channel.use { channel ->
            channel.map(FileChannel.MapMode.READ_ONLY, 0, file.length())
        }
        return probeByteBuffer(buffer)
    }

    fun probeByteBuffer(buffer: ByteBuffer): ProbedPadTensorSpec {
        val options = Interpreter.Options().apply { setNumThreads(1) }
        val probe = Interpreter(buffer, options)
        return try {
            val inShape = probe.getInputTensor(0).shape()
            val outShape = probe.getOutputTensor(0).shape()
            parsePadTensorSpec(inShape, outShape)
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
        val base = cleaned.ifBlank { "custom_pad_model.tflite" }
        return if (base.endsWith(".tflite", ignoreCase = true)) base else "$base.tflite"
    }

    fun sanitizeDisplayName(fileName: String, existing: List<AntiSpoofCatalogEntry>): String {
        val stem = fileName.removeSuffix(".tflite").removeSuffix(".TFLITE")
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(44)
            .ifBlank { "Custom PAD Model" }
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

    fun hasValidTfliteMagic(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        return bytes[4] == 'T'.code.toByte() &&
            bytes[5] == 'F'.code.toByte() &&
            bytes[6] == 'L'.code.toByte() &&
            bytes[7] == '3'.code.toByte()
    }

    private fun readBounded(input: InputStream, maxBytes: Long): ByteArray {
        val out = ByteArrayOutputStream()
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
        const val BUNDLED_ASSET_PATH = "models/anti_spoof_minifasnet.tflite"
        const val BUNDLED_MODEL_KEY = "bundled:minifasnet_v2"
        const val BUNDLED_DISPLAY_NAME = "MiniFASNet V2 (Silent-Face)"
        const val BUNDLED_FILE_NAME = "anti_spoof_minifasnet.tflite"
        const val BUNDLED_CROP_SCALE = 2.7f

        const val MIN_MODEL_BYTES = 50L * 1024L
        const val MAX_MODEL_BYTES = 50L * 1024L * 1024L

        private const val MODELS_DIR = "models/antispoof"
        private const val CUSTOM_MODELS_SUBDIR = "custom"
        private const val REGISTRY_FILE = "registry.json"
        private const val ACTIVE_MODEL_KEY_FILE = "active_model_key.txt"
        private const val LEGACY_MODEL_FILE = "pad_model.tflite"
        private const val LEGACY_META_FILE = "pad_model_name.txt"
        private const val STREAM_BUFFER_BYTES = 64 * 1024

        /**
         * Pure tensor-contract validator supporting both NHWC `[1, H, W, 3]` and NCHW `[1, 3, H, W]`
         * PAD models with output shape `[1, 1..3]`.
         */
        fun parsePadTensorSpec(inShape: IntArray, outShape: IntArray): ProbedPadTensorSpec {
            require(inShape.size == 4 && inShape[0] == 1) {
                "Expected 4D PAD input tensor with batch=1, found ${inShape.contentToString()}."
            }
            val isNhwc = inShape[3] == 3 && inShape[1] >= 32 && inShape[2] >= 32
            val isNchw = inShape[1] == 3 && inShape[2] >= 32 && inShape[3] >= 32
            require(isNhwc || isNchw) {
                "Expected PAD input [1, H, W, 3] or [1, 3, H, W], found ${inShape.contentToString()}."
            }
            val classes = if (outShape.size == 2 && outShape[0] == 1) outShape[1] else -1
            require(classes in 1..3) {
                "Expected PAD output [1, 1..3], found ${outShape.contentToString()}."
            }
            return if (isNchw) {
                ProbedPadTensorSpec(
                    inputHeight = inShape[2],
                    inputWidth = inShape[3],
                    isNchw = true,
                    outputClasses = classes
                )
            } else {
                ProbedPadTensorSpec(
                    inputHeight = inShape[1],
                    inputWidth = inShape[2],
                    isNchw = false,
                    outputClasses = classes
                )
            }
        }
    }
}
