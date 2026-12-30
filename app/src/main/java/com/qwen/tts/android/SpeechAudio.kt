package com.qwen.tts.android

import de.sciss.jump3r.mp3.*
import de.sciss.jump3r.mpg.Common
import de.sciss.jump3r.mpg.Interface
import de.sciss.jump3r.mpg.MPGLib
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal fun pcm(samples: FloatArray): ByteArray {
    val bytes = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
    for (sample in samples) bytes.putShort((sample.coerceIn(-1f, 1f) * 32767).toInt().toShort())
    return bytes.array()
}

internal fun wavHeader(size: Int, sampleRate: Int = 24_000): ByteArray =
    ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(if (size < 0) -1 else size + 36)
        .put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        .putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        .put("data".toByteArray()).putInt(size).array()

// Wire the encoder directly: Jump3r's desktop facade depends on javax.sound.
internal class SpeechMp3 : AutoCloseable {
    private val lame = Lame()
    private val flags: LameGlobalFlags

    init {
        val gain = GainAnalysis()
        val bits = BitStream()
        val presets = Presets()
        val pvt = QuantizePVT()
        val quant = Quantize()
        val tag = VBRTag()
        val version = Version()
        val id3 = ID3Tag()
        val reservoir = Reservoir()
        val takehiro = Takehiro()
        val mpg = MPGLib()
        val bridge = Interface()
        val common = Common()
        lame.setModules(gain, bits, presets, pvt, quant, tag, version, id3, mpg)
        bits.setModules(gain, mpg, version, tag)
        id3.setModules(bits, version)
        presets.setModules(lame)
        quant.setModules(bits, reservoir, pvt, takehiro)
        pvt.setModules(takehiro, reservoir, lame.enc.psy)
        reservoir.setModules(bits)
        takehiro.setModules(pvt)
        tag.setModules(lame, bits, version)
        mpg.setModules(bridge, common)
        bridge.setModules(tag, common)
        flags = lame.lame_init().apply {
            num_channels = 1
            in_samplerate = 24000
            out_samplerate = 24000
            mode = MPEGMode.MONO
            brate = 96
            quality = 4
            bWriteVbrTag = false
            write_id3tag_automatic = false
        }
        check(lame.lame_init_params(flags) == 0)
    }

    fun encode(samples: FloatArray): ByteArray {
        val input = IntArray(samples.size) { (samples[it].coerceIn(-1f, 1f) * Int.MAX_VALUE).toInt() }
        val bytes = ByteArray(input.size * 2 + 8192)
        val n = lame.lame_encode_buffer_int(flags, input, input, input.size, bytes, 0, bytes.size)
        check(n >= 0)
        return bytes.copyOf(n)
    }

    fun finish(): ByteArray {
        val bytes = ByteArray(8192)
        return bytes.copyOf(lame.lame_encode_flush(flags, bytes, 0, bytes.size))
    }

    override fun close() { lame.lame_close(flags) }
}
