package com.readaloud.app.tts

import java.io.File
import java.io.OutputStream

/**
 * 最小 WAV（PCM16）写出工具。首版落 WAV（D4），压缩（AAC/Opus）后置。
 * 说明：编码器 pre-skip 会让 start 偏移，压缩后必须重算 manifest（05-risks R9）。
 */
object WavUtil {

    fun toWavBytes(audio: TtsAudio): ByteArray {
        val dataSize = audio.pcm16.size
        val byteRate = audio.sampleRate * audio.channels * 2
        val blockAlign = audio.channels * 2

        val header = ByteArray(44)
        header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte()
        header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
        writeIntLE(header, 4, 36 + dataSize)
        header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte()
        header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()
        header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte()
        header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
        writeIntLE(header, 16, 16)              // fmt chunk size
        writeShortLE(header, 20, 1)            // PCM
        writeShortLE(header, 22, audio.channels)
        writeIntLE(header, 24, audio.sampleRate)
        writeIntLE(header, 28, byteRate)
        writeShortLE(header, 32, blockAlign)
        writeShortLE(header, 34, 16)           // bits per sample
        header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte()
        header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
        writeIntLE(header, 40, dataSize)

        return header + audio.pcm16
    }

    fun writeWav(file: File, audio: TtsAudio) {
        file.parentFile?.mkdirs()
        file.outputStream().buffered().use { writeWav(it, audio) }
    }

    fun writeWav(out: OutputStream, audio: TtsAudio) {
        out.write(toWavBytes(audio))
        out.flush()
    }

    /** 读取 PCM16 WAV（用于把系统 TTS 写出的 wav 转回引擎统一的 TtsAudio）。 */
    fun readPcm16(file: File): TtsAudio {
        val bytes = file.readBytes()
        require(bytes.size >= 44 && ascii(bytes, 0, 4) == "RIFF" && ascii(bytes, 8, 4) == "WAVE") {
            "不是有效的 WAV 文件"
        }

        var format = 1
        var channels = 1
        var sampleRate = 0
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = -1

        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = ascii(bytes, pos, 4)
            val size = readIntLE(bytes, pos + 4)
            val start = pos + 8
            require(size >= 0 && size <= bytes.size - start) { "WAV chunk 长度无效：$id" }

            when (id) {
                "fmt " -> if (size >= 16) {
                    format = readShortLE(bytes, start)
                    channels = readShortLE(bytes, start + 2)
                    sampleRate = readIntLE(bytes, start + 4)
                    bitsPerSample = readShortLE(bytes, start + 14)
                }
                "data" -> {
                    dataOffset = start
                    dataSize = size
                }
            }
            pos = start + size + (size and 1)
        }

        require(dataOffset >= 0 && dataSize >= 0) { "WAV 缺少 data 块" }
        require(format == 1 && bitsPerSample == 16) { "仅支持 PCM16 WAV" }
        require(sampleRate > 0 && channels > 0) { "WAV 采样率或声道数无效" }

        return TtsAudio(
            pcm16 = bytes.copyOfRange(dataOffset, dataOffset + dataSize),
            sampleRate = sampleRate,
            channels = channels,
        )
    }

    private fun ascii(bytes: ByteArray, offset: Int, length: Int): String =
        String(bytes, offset, length, Charsets.US_ASCII)

    private fun readIntLE(buf: ByteArray, offset: Int): Int =
        (buf[offset].toInt() and 0xFF) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8) or
            ((buf[offset + 2].toInt() and 0xFF) shl 16) or
            ((buf[offset + 3].toInt() and 0xFF) shl 24)

    private fun readShortLE(buf: ByteArray, offset: Int): Int =
        (buf[offset].toInt() and 0xFF) or ((buf[offset + 1].toInt() and 0xFF) shl 8)

    private fun writeIntLE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value shr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value shr 16) and 0xFF).toByte()
        buf[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    private fun writeShortLE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }
}
