package com.dev.wristsynctimer.shared.sound

import android.content.Context
import com.dev.wristsynctimer.shared.sync.SyncContracts
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest

/**
 * Manages custom `.mp3` alert files inside private app storage (`filesDir/sounds/`).
 */
class SoundFileStore(private val soundsDir: File) {

    constructor(context: Context) : this(
        File(context.applicationContext.filesDir, SyncContracts.SOUNDS_DIR_NAME),
    )

    data class WriteResult(
        val file: File,
        val sha256: String,
        val sizeBytes: Long,
    )

    fun ensureDirectory(): File {
        if (!soundsDir.exists() && !soundsDir.mkdirs() && !soundsDir.isDirectory) {
            throw IOException("Failed to create sounds directory: ${soundsDir.absolutePath}")
        }
        return soundsDir
    }

    fun defaultFileName(soundId: String): String {
        validateSegment(soundId, "soundId")
        return "$soundId.mp3"
    }

    fun fileFor(localFileName: String): File {
        validateSegment(localFileName, "localFileName")
        val baseDir = soundsDir.canonicalFile
        val candidate = File(baseDir, localFileName).canonicalFile
        require(candidate.parentFile == baseDir) {
            "Resolved sound path escapes sounds directory: $localFileName"
        }
        return candidate
    }

    fun resolveExistingFile(localFileName: String?): File? {
        if (localFileName.isNullOrBlank()) return null
        val file = try {
            fileFor(localFileName)
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: IOException) {
            return null
        }
        return file.takeIf { it.exists() && it.isFile && it.length() > 0L }
    }

    fun resolveExistingFileForSoundId(soundId: String?): File? {
        if (soundId.isNullOrBlank()) return null
        val fileName = try {
            defaultFileName(soundId)
        } catch (_: IllegalArgumentException) {
            return null
        }
        return resolveExistingFile(fileName)
    }

    fun writeSound(localFileName: String, input: InputStream): WriteResult {
        ensureDirectory()
        val targetFile = fileFor(localFileName)
        val tempFile = File(soundsDir.canonicalFile, "$localFileName.tmp")
        val digest = MessageDigest.getInstance(SHA_256_ALGORITHM)
        var totalBytes = 0L

        try {
            FileOutputStream(tempFile).use { output ->
                val buffer = ByteArray(COPY_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                    totalBytes += read
                }
                output.fd.sync()
            }

            if (targetFile.exists() && !targetFile.delete()) {
                throw IOException("Failed to replace existing sound file: ${targetFile.absolutePath}")
            }
            if (!tempFile.renameTo(targetFile)) {
                throw IOException(
                    "Failed to move temporary sound file ${tempFile.name} to ${targetFile.name}",
                )
            }

            return WriteResult(
                file = targetFile,
                sha256 = digest.digest().toLowerHex(),
                sizeBytes = totalBytes,
            )
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    fun deleteSound(localFileName: String): Boolean {
        val file = fileFor(localFileName)
        return if (file.exists()) file.delete() else false
    }

    fun listSoundFiles(): List<File> {
        val children = soundsDir.listFiles() ?: return emptyList()
        return children.filter { it.isFile && !it.name.endsWith(".tmp") }
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance(SHA_256_ALGORITHM)
        FileInputStream(file).use { fileInput ->
            DigestInputStream(fileInput, digest).use { digestInput ->
                val buffer = ByteArray(COPY_BUFFER_SIZE)
                while (digestInput.read(buffer) != -1) {
                    // Consuming stream populates MessageDigest.
                }
            }
        }
        return digest.digest().toLowerHex()
    }

    private fun validateSegment(value: String, fieldName: String) {
        require(value.isNotBlank()) { "$fieldName must not be blank" }
        require(value != "." && value != "..") { "$fieldName must not be '.' or '..'" }
        require(!value.contains('/') && !value.contains('\\')) {
            "$fieldName must not contain path separators: $value"
        }
        require(!value.contains("..")) {
            "$fieldName must not contain path traversal sequences: $value"
        }
    }

    private fun ByteArray.toLowerHex(): String = buildString(size * 2) {
        for (byte in this@toLowerHex) {
            val unsigned = byte.toInt() and 0xFF
            append(HEX_CHARS[unsigned ushr 4])
            append(HEX_CHARS[unsigned and 0x0F])
        }
    }

    private companion object {
        const val SHA_256_ALGORITHM = "SHA-256"
        const val COPY_BUFFER_SIZE = 8 * 1024
        val HEX_CHARS = charArrayOf(
            '0', '1', '2', '3', '4', '5', '6', '7',
            '8', '9', 'a', 'b', 'c', 'd', 'e', 'f',
        )
    }
}
