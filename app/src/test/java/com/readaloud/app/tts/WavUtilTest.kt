package com.readaloud.app.tts

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class WavUtilTest {

    @Test
    fun `readPcm16 returns the audio written by toWavBytes`() {
        val pcm = byteArrayOf(0, 1, 2, 3, -1, -2, -3, -4)
        val original = TtsAudio(pcm16 = pcm, sampleRate = 16_000, channels = 1)
        val file = File.createTempFile("wav-roundtrip", ".wav")

        try {
            file.writeBytes(WavUtil.toWavBytes(original))
            val decoded = WavUtil.readPcm16(file)

            assertEquals(16_000, decoded.sampleRate)
            assertEquals(1, decoded.channels)
            assertArrayEquals(pcm, decoded.pcm16)
        } finally {
            file.delete()
        }
    }

    @Test
    fun `readPcm16 rejects malformed chunk size instead of looping forever`() {
        val bytes = WavUtil.toWavBytes(TtsAudio(byteArrayOf(0, 0), 16_000))
        // 把 data 块的 size 改成 -8（0xF8 FF FF FF），旧实现会停在同一个 pos 死循环。
        bytes[40] = 0xF8.toByte()
        bytes[41] = 0xFF.toByte()
        bytes[42] = 0xFF.toByte()
        bytes[43] = 0xFF.toByte()
        val file = File.createTempFile("wav-malformed", ".wav")

        try {
            file.writeBytes(bytes)
            try {
                WavUtil.readPcm16(file)
                fail("畸形 chunk size 应被拒绝")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        } finally {
            file.delete()
        }
    }
}
