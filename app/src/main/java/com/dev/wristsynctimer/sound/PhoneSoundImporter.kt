package com.dev.wristsynctimer.sound

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.dev.wristsynctimer.shared.database.CustomSoundEntity
import com.dev.wristsynctimer.shared.sync.PhonePresetSyncController
import java.io.BufferedInputStream
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface PhoneSoundImporter {
    suspend fun importSound(uri: Uri): Result<CustomSoundEntity>
}

/**
 * Copies user-selected `.mp3` / audio documents from Storage Access Framework into private
 * app storage (`filesDir/sounds/`) via [PhonePresetSyncController] so changes sync to `:wear`.
 */
class ContentResolverSoundImporter(
    context: Context,
    private val presetSyncController: PhonePresetSyncController,
    private val uuidProvider: () -> String = { UUID.randomUUID().toString() },
) : PhoneSoundImporter {
    private val contentResolver = context.applicationContext.contentResolver

    override suspend fun importSound(uri: Uri): Result<CustomSoundEntity> =
        withContext(Dispatchers.IO) {
            try {
                val (displayName, sizeBytes) = queryDocumentMetadata(uri)
                val mimeType = contentResolver.getType(uri)
                val looksLikeAudio = mimeType?.startsWith("audio/", ignoreCase = true) == true ||
                    displayName?.endsWith(".mp3", ignoreCase = true) == true
                require(looksLikeAudio) { "Please select an audio file (.mp3)." }
                if (sizeBytes != null) {
                    require(sizeBytes > 0L) { "Selected audio file is empty." }
                    require(sizeBytes <= MAX_SOUND_SIZE_BYTES) {
                        "Audio file exceeds the 15 MB limit."
                    }
                }

                val rawStream = contentResolver.openInputStream(uri)
                    ?: throw IOException("Unable to open selected audio file.")
                val entity = rawStream.use { stream ->
                    val buffered = BufferedInputStream(stream)
                    buffered.mark(1)
                    val firstByte = buffered.read()
                    if (firstByte == -1) {
                        throw IllegalArgumentException("Selected audio file is empty.")
                    }
                    buffered.reset()

                    presetSyncController.saveCustomSound(
                        soundId = uuidProvider(),
                        displayName = SoundDisplayNameFormatter.fromFileName(displayName),
                        input = buffered,
                    )
                }
                Result.success(entity)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                Result.failure(e)
            } catch (e: SecurityException) {
                Result.failure(e)
            } catch (e: IllegalArgumentException) {
                Result.failure(e)
            }
        }

    private fun queryDocumentMetadata(uri: Uri): Pair<String?, Long?> {
        val projection = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                val name = if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    cursor.getString(nameIndex)
                } else {
                    null
                }
                val size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    cursor.getLong(sizeIndex)
                } else {
                    null
                }
                return name to size
            }
        }
        return null to null
    }

    private companion object {
        const val MAX_SOUND_SIZE_BYTES = 15L * 1024L * 1024L
    }
}
