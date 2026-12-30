package com.qwen.tts.android

import android.os.SystemClock
import android.util.Log
import com.qwen.tts.android.data.db.GenerationEntity
import com.qwen.tts.android.data.db.QwenDatabase
import kotlinx.coroutines.runBlocking
import java.io.Closeable
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile

/** Spool PCM as it is generated so a long streaming request doesn't accumulate in RAM. */
internal class ApiSpeechHistory(
    private val app: FeiyuApplication,
    private val text: String,
    private val preset: VoiceSelection,
) : Closeable {
    private val started = SystemClock.elapsedRealtime()
    private var file: File? = null
    private var output: OutputStream? = null
    private var bytes = 0
    private var failed = false
    private var saved = false

    fun append(pcm: ByteArray) {
        if (failed || pcm.isEmpty()) return
        try {
            val writer = output ?: run {
                val dir = File(app.filesDir, "generations").apply { mkdirs() }
                val target = File.createTempFile("api-generation-", ".wav", dir)
                file = target
                target.outputStream().buffered().also { output = it; it.write(wavHeader(0)) }
            }
            writer.write(pcm)
            bytes += pcm.size
        } catch (e: Exception) {
            failed = true
            Log.w("FeiyuApi", "Could not write speech history", e)
            close()
        }
    }

    fun finish() {
        val target = file ?: return
        if (failed || bytes == 0) return
        try {
            output?.close()
            output = null
            RandomAccessFile(target, "rw").use { it.write(wavHeader(bytes)) }
            runBlocking {
                QwenDatabase.getDatabase(app).qwenDao().insertGeneration(
                    GenerationEntity(
                        text = text,
                        voiceId = preset.id,
                        voiceName = "${preset.name} · API 调用",
                        wavPath = target.absolutePath,
                        sampleRate = 24_000,
                        sampleCount = bytes / 2,
                        synthesisMillis = SystemClock.elapsedRealtime() - started,
                    )
                )
            }
            saved = true
        } catch (e: Exception) {
            Log.w("FeiyuApi", "Could not save speech history", e)
        }
    }

    override fun close() {
        runCatching { output?.close() }
        output = null
        if (!saved) runCatching { file?.delete() }
    }
}
