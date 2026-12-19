package com.dev.wristsynctimer.sound

/**
 * Pure Kotlin helper that converts a SAF document filename into a friendly sound display name.
 */
object SoundDisplayNameFormatter {
    private val trailingAudioExtensionRegex =
        Regex("\\.(mp3|m4a|wav|ogg|aac|flac)$", RegexOption.IGNORE_CASE)
    private val separatorRegex = Regex("[_\\s]+")

    fun fromFileName(
        rawFileName: String?,
        fallback: String = DEFAULT_SOUND_DISPLAY_NAME,
    ): String {
        val cleaned = rawFileName
            ?.trim()
            ?.replace(trailingAudioExtensionRegex, "")
            ?.replace(separatorRegex, " ")
            ?.trim()
            .orEmpty()
        return cleaned.ifBlank { fallback }
    }

    const val DEFAULT_SOUND_DISPLAY_NAME = "Custom Sound"
}
