package com.dev.wristsynctimer.sound

import org.junit.Assert.assertEquals
import org.junit.Test

class SoundDisplayNameFormatterTest {

    @Test
    fun stripsAudioExtensionAndNormalizesSeparators() {
        assertEquals("Morning Chime", SoundDisplayNameFormatter.fromFileName("Morning_Chime.mp3"))
        assertEquals("Gentle Bell", SoundDisplayNameFormatter.fromFileName("  Gentle__Bell  .MP3 "))
        assertEquals("Soft Gong", SoundDisplayNameFormatter.fromFileName("Soft   Gong.m4a"))
    }

    @Test
    fun returnsFallbackForBlankOrExtensionOnlyNames() {
        assertEquals("Custom Sound", SoundDisplayNameFormatter.fromFileName(null))
        assertEquals("Custom Sound", SoundDisplayNameFormatter.fromFileName("   "))
        assertEquals("Custom Sound", SoundDisplayNameFormatter.fromFileName(".mp3"))
        assertEquals("Alert", SoundDisplayNameFormatter.fromFileName("", fallback = "Alert"))
    }
}
