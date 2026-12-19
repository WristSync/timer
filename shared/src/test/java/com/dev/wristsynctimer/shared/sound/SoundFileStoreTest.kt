package com.dev.wristsynctimer.shared.sound

import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SoundFileStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun store(): SoundFileStore =
        SoundFileStore(File(tempFolder.root, "sounds"))

    private fun expectedSha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    @Test
    fun writeSound_storesFileAtomicallyAndReturnsMatchingSha256() {
        val store = store()
        val payload = "sample-mp3-bytes".toByteArray()

        val result = store.writeSound("sound-1.mp3", ByteArrayInputStream(payload))

        assertTrue(result.file.exists())
        assertEquals(payload.size.toLong(), result.sizeBytes)
        assertEquals(expectedSha256(payload), result.sha256)
        assertEquals(result.sha256, store.computeSha256(result.file))
        assertEquals(result.file.canonicalPath, store.resolveExistingFile("sound-1.mp3")?.canonicalPath)
        assertEquals(
            result.file.canonicalPath,
            store.resolveExistingFileForSoundId("sound-1")?.canonicalPath,
        )
        assertEquals(listOf(result.file.name), store.listSoundFiles().map { it.name })
    }

    @Test
    fun writeSound_replacesExistingFileWithoutLeavingTempFiles() {
        val store = store()
        val first = "first-audio".toByteArray()
        val second = "second-longer-audio".toByteArray()

        store.writeSound("sound-1.mp3", ByteArrayInputStream(first))
        val replaced = store.writeSound("sound-1.mp3", ByteArrayInputStream(second))

        assertEquals(expectedSha256(second), replaced.sha256)
        assertEquals(second.size.toLong(), replaced.file.length())
        assertEquals(1, store.listSoundFiles().size)
        val rawFiles = File(tempFolder.root, "sounds").listFiles().orEmpty()
        assertFalse(rawFiles.any { it.name.endsWith(".tmp") })
    }

    @Test
    fun resolveExistingFile_returnsNullForMissingOrEmptyFiles() {
        val store = store()
        assertNull(store.resolveExistingFile(null))
        assertNull(store.resolveExistingFile(""))
        assertNull(store.resolveExistingFile("missing.mp3"))
        assertNull(store.resolveExistingFileForSoundId("missing"))

        val empty = store.writeSound("empty.mp3", ByteArrayInputStream(ByteArray(0)))
        assertTrue(empty.file.exists())
        assertNull(store.resolveExistingFile("empty.mp3"))
    }

    @Test
    fun deleteSound_removesExistingFileAndReturnsFalseWhenMissing() {
        val store = store()
        store.writeSound("clip.mp3", ByteArrayInputStream("data".toByteArray()))

        assertTrue(store.deleteSound("clip.mp3"))
        assertFalse(store.deleteSound("clip.mp3"))
        assertNull(store.resolveExistingFile("clip.mp3"))
    }

    @Test
    fun pathValidation_rejectsBlankSeparatorsAndTraversal() {
        val store = store()
        val invalidInputs = listOf("", "   ", ".", "..", "../evil.mp3", "sub/file.mp3", "sub\\file.mp3", "a..b.mp3")

        for (invalid in invalidInputs) {
            var threwForFileFor = false
            try {
                store.fileFor(invalid)
            } catch (_: IllegalArgumentException) {
                threwForFileFor = true
            }
            assertTrue("Expected IllegalArgumentException for fileFor('$invalid')", threwForFileFor)
            assertNull(store.resolveExistingFile(invalid))
            assertNull(store.resolveExistingFileForSoundId(invalid))
        }
        assertNotNull(store.defaultFileName("sound-abc-123"))
    }
}
