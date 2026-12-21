package com.example.feature.reports

import android.content.Context
import android.net.Uri
import android.util.Base64
import java.io.File

/**
 * Handles Android file-system and SAF URI I/O for encrypted `.agmaster` Master Backups,
 * including app-private employee avatar assets and share-sheet staging.
 */
class MasterBackupManager(private val context: Context) {
    private val appContext = context.applicationContext

    private fun backupsDir(): File = File(appContext.filesDir, "backups").apply { if (!exists()) mkdirs() }
    private fun restoredPhotosDir(): File = File(appContext.filesDir, "employee_photos").apply { if (!exists()) mkdirs() }

    fun suggestedMasterFileName(terminalId: String, timestampMs: Long = System.currentTimeMillis()): String {
        val safeId = terminalId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(36).ifBlank { "terminal" }
        return "attendgate_master_${safeId}_$timestampMs.agmaster"
    }

    fun writeMasterBackupFile(fileName: String, encryptedBytes: ByteArray): File {
        val cleaned = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(80)
        val file = File(backupsDir(), cleaned)
        file.writeBytes(encryptedBytes)
        return file
    }

    fun writeBytesToUri(uri: Uri, bytes: ByteArray) {
        appContext.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: error("Unable to open destination file for Master Backup.")
    }

    fun readBytesFromUri(uri: Uri): ByteArray {
        return appContext.contentResolver.openInputStream(uri)?.use { stream ->
            val bytes = readStreamBounded(stream, MAX_BACKUP_FILE_BYTES, "Master Backup file exceeds 64 MB limit.")
            require(bytes.isNotEmpty()) { "Selected Master Backup file is empty." }
            bytes
        } ?: error("Unable to open selected Master Backup file.")
    }

    /**
     * Captures employee profile photos that reside inside app-private filesDir so they migrate
     * cleanly across devices inside the encrypted Master Backup.
     */
    fun collectInternalPhotoAssets(photoUrisByEmployeeId: Map<String, String?>): List<MasterEmployeePhotoAsset> {
        val appFilesRoot = runCatching { appContext.filesDir.canonicalPath }.getOrNull() ?: return emptyList()
        val assets = mutableListOf<MasterEmployeePhotoAsset>()
        for ((empId, uriStr) in photoUrisByEmployeeId) {
            if (uriStr.isNullOrBlank()) continue
            val candidateFile = runCatching {
                val parsed = Uri.parse(uriStr)
                when (parsed.scheme) {
                    "file", null -> parsed.path?.let { File(it) }
                    else -> null
                }
            }.getOrNull() ?: continue

            val canonical = runCatching { candidateFile.canonicalPath }.getOrNull() ?: continue
            if (!canonical.startsWith(appFilesRoot + File.separator)) continue
            if (!candidateFile.exists() || !candidateFile.isFile) continue
            val bytes = runCatching { candidateFile.readBytes() }.getOrNull() ?: continue
            if (bytes.size > 4 * 1024 * 1024) continue
            assets += MasterEmployeePhotoAsset(
                employeeId = empId,
                fileName = candidateFile.name,
                bytesBase64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            )
        }
        return assets
    }

    /**
     * Restores bundled employee avatars into `files/employee_photos/` and returns a map of
     * `employeeId -> file://...` URI strings.
     */
    fun restoreInternalPhotoAssets(
        assets: List<MasterEmployeePhotoAsset>,
        clearExisting: Boolean
    ): Map<String, String> {
        val dir = restoredPhotosDir()
        if (clearExisting) {
            dir.listFiles()?.forEach { it.delete() }
        }
        val restored = mutableMapOf<String, String>()
        val rootCanonical = dir.canonicalPath
        for (asset in assets) {
            val bytes = runCatching { Base64.decode(asset.bytesBase64, Base64.NO_WRAP) }.getOrNull() ?: continue
            val safeName = asset.employeeId.replace(Regex("[^a-zA-Z0-9_-]"), "_") + "_" +
                asset.fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(40)
            val dest = File(dir, safeName)
            if (!dest.canonicalPath.startsWith(rootCanonical + File.separator)) continue
            runCatching {
                dest.writeBytes(bytes)
                restored[asset.employeeId] = Uri.fromFile(dest).toString()
            }
        }
        return restored
    }

    /**
     * Copies and downscales a picked gallery/photo URI into app-private `files/employee_photos/`
     * so URI permissions never expire and photos are included automatically in `.agmaster` backups.
     */
    fun importEmployeePhoto(sourceUri: Uri): String? {
        val dir = restoredPhotosDir()
        val dest = File(dir, "avatar_${java.util.UUID.randomUUID()}.jpg")
        val decodedBytes = runCatching {
            appContext.contentResolver.openInputStream(sourceUri)?.use { stream ->
                val raw = readStreamBounded(stream, MAX_PHOTO_INPUT_BYTES, "Image exceeds 12 MB limit.")
                if (raw.isEmpty()) return@use null
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    var sampleSize = 1
                    val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
                    while (maxDim / sampleSize > 512) {
                        sampleSize *= 2
                    }
                    val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sampleSize }
                    val bmp = android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size, opts)
                    if (bmp != null) {
                        val out = java.io.ByteArrayOutputStream()
                        bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
                        bmp.recycle()
                        return@use out.toByteArray()
                    }
                }
                raw.takeIf { it.size <= 2 * 1024 * 1024 }
            }
        }.getOrNull() ?: return null

        return runCatching {
            dest.writeBytes(decodedBytes)
            Uri.fromFile(dest).toString()
        }.getOrNull()
    }

    fun deleteInternalPhotoIfOwned(uriStr: String?) {
        if (uriStr.isNullOrBlank()) return
        runCatching {
            val parsed = Uri.parse(uriStr)
            if (parsed.scheme != "file" && parsed.scheme != null) return
            val path = parsed.path ?: return
            val candidate = File(path)
            val ownedRoot = restoredPhotosDir().canonicalPath + File.separator
            if (candidate.canonicalPath.startsWith(ownedRoot) && candidate.exists()) {
                candidate.delete()
            }
        }
    }

    companion object {
        private const val MAX_BACKUP_FILE_BYTES = 64 * 1024 * 1024
        private const val MAX_PHOTO_INPUT_BYTES = 12 * 1024 * 1024

        internal fun readStreamBounded(
            stream: java.io.InputStream,
            maxBytes: Int,
            limitMessage: String
        ): ByteArray {
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    throw IllegalArgumentException(limitMessage)
                }
                output.write(buffer, 0, read)
            }
            return output.toByteArray()
        }
    }
}
