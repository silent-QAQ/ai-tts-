package com.qwen.tts.android

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val sampleLimitSeconds = 30

private class VoicePcm(format: MediaFormat) {
    val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    private val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    private val encoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
    private val stride = channels * when (encoding) {
        AudioFormat.ENCODING_PCM_8BIT -> 1
        AudioFormat.ENCODING_PCM_16BIT -> 2
        AudioFormat.ENCODING_PCM_FLOAT -> 4
        else -> error("不支持此音频的采样格式，请转换为 MP3 或 16 位 WAV")
    }
    private val mono = ByteArrayOutputStream()
    private var frames = 0
    val full get() = frames >= rate * sampleLimitSeconds

    init {
        require(rate in 8_000..192_000 && channels in 1..8) { "不支持此音频的采样率或声道数" }
    }

    fun append(buffer: ByteBuffer) {
        buffer.order(ByteOrder.nativeOrder())
        while (!full && buffer.remaining() >= stride) {
            var sum = 0.0
            repeat(channels) {
                sum += when (encoding) {
                    AudioFormat.ENCODING_PCM_8BIT -> ((buffer.get().toInt() and 255) - 128) / 128.0
                    AudioFormat.ENCODING_PCM_FLOAT -> buffer.float.toDouble().takeIf { it.isFinite() } ?: 0.0
                    else -> buffer.short / 32768.0
                }
            }
            val value = (sum / channels * 32768).toInt().coerceIn(-32768, 32767)
            mono.write(value and 255)
            mono.write((value shr 8) and 255)
            frames++
        }
    }

    fun save(target: File): Long {
        require(frames > 0) { "没有读到可用的音频样本" }
        target.outputStream().use {
            it.write(wavHeader(mono.size(), rate))
            mono.writeTo(it)
        }
        return frames.toLong() * 1000 / rate
    }
}

internal fun importVoiceSample(context: Context, uri: Uri, target: File): Long {
    val source = MediaExtractor()
    try {
        source.setDataSource(context, uri, null)
        val index = (0 until source.trackCount).firstOrNull {
            source.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: error("文件里没有可用的音轨")
        source.selectTrack(index)
        val format = source.getTrackFormat(index)
        val mime = checkNotNull(format.getString(MediaFormat.KEY_MIME))
        val pcm = if (mime == "audio/raw") {
            val raw = VoicePcm(format)
            val data = ByteBuffer.allocate(1024 * 1024)
            while (!raw.full) {
                data.clear()
                val size = source.readSampleData(data, 0)
                if (size < 0) break
                data.position(0).limit(size)
                raw.append(data)
                if (!source.advance()) break
            }
            raw
        } else {
            decodeVoiceSample(source, format, mime)
        }
        return pcm.save(target)
    } finally {
        source.release()
    }
}

private fun decodeVoiceSample(source: MediaExtractor, format: MediaFormat, mime: String): VoicePcm {
    val decoder = MediaCodec.createDecoderByType(mime)
    try {
        decoder.configure(format, null, null, 0)
        decoder.start()
        val info = MediaCodec.BufferInfo()
        val deadline = SystemClock.elapsedRealtime() + 30_000
        var inputDone = false
        var pcm: VoicePcm? = null
        while (pcm?.full != true) {
            check(SystemClock.elapsedRealtime() < deadline) { "读取音频超时，请换用较短的本地文件" }
            if (!inputDone) {
                val index = decoder.dequeueInputBuffer(10_000)
                if (index >= 0) {
                    val input = checkNotNull(decoder.getInputBuffer(index)).apply { clear() }
                    val size = source.readSampleData(input, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        decoder.queueInputBuffer(index, 0, size, source.sampleTime, 0)
                        source.advance()
                    }
                }
            }
            val index = decoder.dequeueOutputBuffer(info, 10_000)
            if (index >= 0) {
                val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                try {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val output = checkNotNull(decoder.getOutputBuffer(index))
                        output.position(info.offset).limit(info.offset + info.size)
                        val samples = pcm ?: VoicePcm(decoder.outputFormat).also { pcm = it }
                        samples.append(output)
                    }
                } finally {
                    decoder.releaseOutputBuffer(index, false)
                }
                if (end) break
            } else if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && pcm != null) {
                error("音频中途改变了采样格式，请转码后重试")
            }
        }
        return pcm ?: error("没有读到可用的音频样本")
    } finally {
        decoder.release()
    }
}
