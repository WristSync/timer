package com.dev.wristsynctimer.sound

import com.dev.wristsynctimer.shared.database.CustomSoundEntity
import com.dev.wristsynctimer.shared.sound.SoundFileStore
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SoundPreviewPlayerTest {

    private lateinit var tempDir: File
    private lateinit var soundFileStore: SoundFileStore
    private lateinit var backend: FakeSoundPreviewBackend
    private lateinit var player: SoundPreviewPlayer

    private val bell = CustomSoundEntity(
        soundId = "sound-bell",
        displayName = "Morning Bell",
        localFileName = "sound-bell.mp3",
        sha256 = "aaa",
        updatedAtEpochMs = 1L,
    )
    private val gong = CustomSoundEntity(
        soundId = "sound-gong",
        displayName = "Soft Gong",
        localFileName = "sound-gong.mp3",
        sha256 = "bbb",
        updatedAtEpochMs = 2L,
    )
    private val missing = CustomSoundEntity(
        soundId = "sound-missing",
        displayName = "Missing Clip",
        localFileName = "sound-missing.mp3",
        sha256 = "ccc",
        updatedAtEpochMs = 3L,
    )

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("sound_preview_player_test").toFile()
        soundFileStore = SoundFileStore(tempDir)
        soundFileStore.writeSound(bell.localFileName, ByteArrayInputStream(byteArrayOf(1, 2, 3)))
        soundFileStore.writeSound(gong.localFileName, ByteArrayInputStream(byteArrayOf(4, 5, 6)))
        backend = FakeSoundPreviewBackend()
        player = SoundPreviewPlayer(
            soundFileStore = soundFileStore,
            backend = backend,
        )
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun toggleStartsStopsSwitchesAndReleasesSingleActivePreview() {
        assertNull(player.previewingSoundId.value)

        // Start first sound.
        assertEquals(SoundPreviewToggleResult.STARTED, player.togglePreview(bell))
        assertEquals(bell.soundId, player.previewingSoundId.value)
        assertEquals(listOf(bell.localFileName), backend.startedFileNames)
        assertEquals(1, backend.stopCallCount)

        // Switching to a second sound stops the first and starts the second.
        assertEquals(SoundPreviewToggleResult.STARTED, player.togglePreview(gong))
        assertEquals(gong.soundId, player.previewingSoundId.value)
        assertEquals(listOf(bell.localFileName, gong.localFileName), backend.startedFileNames)
        assertEquals(2, backend.stopCallCount)

        // Toggling the active sound stops it.
        assertEquals(SoundPreviewToggleResult.STOPPED, player.togglePreview(gong))
        assertNull(player.previewingSoundId.value)
        assertEquals(3, backend.stopCallCount)

        // Release stops active playback as well.
        assertEquals(SoundPreviewToggleResult.STARTED, player.togglePreview(bell))
        assertEquals(bell.soundId, player.previewingSoundId.value)
        player.release()
        assertNull(player.previewingSoundId.value)
        assertEquals(5, backend.stopCallCount)
    }

    @Test
    fun stopIfPlayingOnlyStopsMatchingSound() {
        assertEquals(SoundPreviewToggleResult.STARTED, player.togglePreview(bell))

        player.stopIfPlaying(gong.soundId)
        assertEquals(bell.soundId, player.previewingSoundId.value)

        player.stopIfPlaying(bell.soundId)
        assertNull(player.previewingSoundId.value)
    }

    @Test
    fun completionAndErrorClearActivePreviewAndIgnoreStaleCallbacks() {
        // Completion clears active sound.
        assertEquals(SoundPreviewToggleResult.STARTED, player.togglePreview(bell))
        val firstCompletion = backend.lastOnCompletion
        firstCompletion?.invoke()
        assertNull(player.previewingSoundId.value)

        // Restarting same sound ignores stale completion/error from previous playback.
        assertEquals(SoundPreviewToggleResult.STARTED, player.togglePreview(bell))
        val secondCompletion = backend.lastOnCompletion
        val secondError = backend.lastOnError

        player.stop()
        assertEquals(SoundPreviewToggleResult.STARTED, player.togglePreview(bell))
        val stopsAfterRestart = backend.stopCallCount

        secondCompletion?.invoke()
        secondError?.invoke()
        firstCompletion?.invoke()
        assertEquals(bell.soundId, player.previewingSoundId.value)
        assertEquals(stopsAfterRestart, backend.stopCallCount)

        // Current error clears active sound.
        backend.lastOnError?.invoke()
        assertNull(player.previewingSoundId.value)
        assertEquals(stopsAfterRestart + 1, backend.stopCallCount)
    }

    @Test
    fun missingFileOrBackendFailureReturnsFailedAndStopsPreviousPreview() {
        assertEquals(SoundPreviewToggleResult.STARTED, player.togglePreview(bell))
        assertEquals(SoundPreviewToggleResult.FAILED, player.togglePreview(missing))
        assertNull(player.previewingSoundId.value)
        assertTrue(backend.stopCallCount >= 2)

        backend.shouldStartSucceed = false
        assertEquals(SoundPreviewToggleResult.FAILED, player.togglePreview(gong))
        assertNull(player.previewingSoundId.value)
    }

    private class FakeSoundPreviewBackend : SoundPreviewBackend {
        var shouldStartSucceed: Boolean = true
        var stopCallCount: Int = 0
        val startedFileNames = mutableListOf<String>()
        var lastOnCompletion: (() -> Unit)? = null
        var lastOnError: (() -> Unit)? = null

        override fun start(
            file: File,
            onCompletion: () -> Unit,
            onError: () -> Unit,
        ): Boolean {
            startedFileNames.add(file.name)
            lastOnCompletion = onCompletion
            lastOnError = onError
            return shouldStartSucceed
        }

        override fun stopAndRelease() {
            stopCallCount++
        }
    }
}
