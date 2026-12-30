package com.qwen.tts.android

import android.app.*
import android.content.Intent
import android.os.IBinder
import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.Response.Status
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

internal class EngineBusy : Exception()

class SpeechService : Service() {
    private val app get() = application as FeiyuApplication
    private var server: SpeechServer? = null
    override fun onBind(intent: Intent?): IBinder? = null

    private fun showAddress(port: Int) {
        val channel = "local-speech"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, "本机语音服务", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        startForeground(12, Notification.Builder(this, channel).setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("本机语音服务").setContentText(apiUrl(port)).setContentIntent(open).setOngoing(true).build())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val previous = server
        val current = app.port.value
        val requested = intent?.getIntExtra("port", current)?.takeIf { it in validPorts } ?: current
        if (previous == null) showAddress(current)
        if (previous != null && requested == current) return START_STICKY
        if (previous != null && app.studio.uiState.value.busy) {
            app.serviceError.value = "正在合成，请在结束后更改端口"
            return START_STICKY
        }
        val candidate = SpeechServer(app, requested)
        try {
            candidate.start(10000, true)
        } catch (_: Exception) {
            runCatching { candidate.stop() }
            app.serviceError.value = "端口 $requested 不可用，请更换端口" +
                if (previous != null) "。仍在使用 $current" else ""
            if (previous == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        server = candidate
        app.savePort(requested)
        app.running.value = true
        app.serviceError.value = null
        showAddress(requested)
        previous?.stop()
        return START_STICKY
    }

    override fun onDestroy() {
        app.running.value = false
        server?.stop()
        super.onDestroy()
    }
}

private class SpeechServer(private val app: FeiyuApplication, port: Int) : NanoHTTPD("127.0.0.1", port) {
    private val waiting = AtomicBoolean()
    private fun json(data: JSONObject, status: Status = Status.OK) =
        newFixedLengthResponse(status, "application/json; charset=utf-8", data.toString())

    private fun failure(message: String, status: Status = Status.BAD_REQUEST) =
        json(JSONObject().put("error", JSONObject().put("message", message)
            .put("type", if (status == Status.INTERNAL_ERROR) "server_error" else "invalid_request_error")
            .put("code", status.requestStatus)), status)

    override fun serve(session: IHTTPSession): Response {
        val reply = try { route(session) } catch (_: Exception) { failure("请求格式错误") }
        reply.closeConnection(true)
        reply.addHeader("Cache-Control", "no-store")
        return reply
    }

    private fun route(s: IHTTPSession): Response {
        val settings = app.config.value
        val path = s.uri.trimEnd('/')
        if (s.headers["origin"] != null) return failure("仅支持本机客户端", Status.FORBIDDEN)
        if (s.method == Method.GET && (path == "/health" || path == "/v1/health")) {
            val state = app.studio.uiState.value
            return json(JSONObject().put("status", "ok").put("loaded", state.loaded)
                .put("busy", state.busy).put("idle_timeout_seconds", 60))
        }
        fun model(id: String, entry: SpeechModel) = JSONObject().put("id", id).put("object", "model")
            .put("owned_by", "feiyu-local").put("created", 0)
            .put("voice_name", entry.role.name).put("role", entry.role.id)
            .put("emotion", entry.fixed?.id ?: "auto").put("emotion_label", entry.label)
        if (s.method == Method.GET && path == "/v1/models") {
            return json(JSONObject().put("object", "list").put("data", JSONArray(
                settings.ids.mapIndexed { i, id -> model(id, speechModels[i]) })))
        }
        if (s.method == Method.GET && path.startsWith("/v1/models/")) {
            val id = path.removePrefix("/v1/models/")
            val entry = settings.lookup(id) ?: return failure("模型不存在", Status.NOT_FOUND)
            return json(model(id, entry).put("default_emotion", entry.fixed?.id ?: entry.role.baseline)
                .put("emotions", JSONArray(entry.moods.map {
                    JSONObject().put("id", it.id).put("label", it.label)
                })))
        }
        if (s.method != Method.POST || path != "/v1/audio/speech") return failure("接口不存在", Status.NOT_FOUND)
        val size = s.headers["content-length"]?.toIntOrNull() ?: return failure("需要 Content-Length")
        if (size !in 1..65536) return failure("请求体过大或为空")
        val raw = ByteArray(size)
        java.io.DataInputStream(s.inputStream).readFully(raw)
        val request = JSONObject(String(raw, Charsets.UTF_8))
        val entry = settings.lookup(request.optString("model")) ?: return failure("模型不存在", Status.NOT_FOUND)
        val text = (request.opt("input") as? String)?.trim().orEmpty()
        if (text.length !in 1..4096) return failure("input 须为 1 至 4096 个字符")
        val spoken = spokenText(text)
        if (spoken.isEmpty()) return failure("跳过表情后，没有可朗读的文字")
        val format = request.optString("response_format", "mp3")
        val mime = when (format) {
            "pcm" -> "audio/pcm"
            "wav" -> "audio/wav"
            "mp3" -> "audio/mpeg"
            else -> return failure("支持 mp3、wav 或 pcm")
        }
        if (request.optString("stream_format", "audio") != "audio") return failure("仅支持音频字节流")
        if (request.optDouble("speed", 1.0) != 1.0) return failure("目前仅支持标准语速")
        // File players need a finalized RIFF length unless streaming was requested explicitly.
        val stream = request.optBoolean("stream", format != "wav" && settings.streaming)
        val emotion = if (request.has("emotion")) request.optString("emotion", "") else "auto"
        val preset = entry.select(text, emotion)
            ?: return failure("该音色不支持此情绪，请使用 auto 或查询模型详情中的 emotions")
        return speech(preset, text, spoken, format, mime, stream).apply {
            if (status == Status.OK) addHeader("X-Feiyu-Emotion", preset.mood.id)
        }
    }

    private fun speech(preset: VoiceSelection, text: String, spoken: String, format: String, mime: String, stream: Boolean): Response {
        val ready = CompletableFuture<Response>()
        val pipe = if (stream) PipedInputStream(256 * 1024) else null
        val buffer = if (stream) null else ByteArrayOutputStream()
        thread(name = "feiyu-speech") {
            try {
                if (app.studio.uiState.value.busy) {
                    if (!waiting.compareAndSet(false, true)) throw EngineBusy()
                    try {
                        runBlocking {
                            withTimeoutOrNull(15_000) { app.studio.uiState.first { !it.busy } }
                        } ?: throw EngineBusy()
                    } finally {
                        waiting.set(false)
                    }
                }
                val out = if (pipe != null) PipedOutputStream(pipe) else checkNotNull(buffer)
                ApiSpeechHistory(app, text, preset).use { history ->
                  out.use {
                    (if (format == "mp3") SpeechMp3() else null).use { mp3 ->
                        var deliveryFailed = false
                        app.studio.apiSpeech(preset, spoken, stream) { samples ->
                            if (deliveryFailed) return@apiSpeech false
                            runCatching {
                                val raw = pcm(samples)
                                val bytes = mp3?.encode(samples) ?: raw
                                if (pipe != null && !ready.isDone && bytes.isNotEmpty()) {
                                    if (format == "wav") out.write(wavHeader(-1))
                                    ready.complete(newChunkedResponse(Status.OK, mime, pipe))
                                }
                                out.write(bytes)
                                out.flush()
                                history.append(raw)
                            }.onFailure { deliveryFailed = true }.isSuccess
                        }
                        check(!deliveryFailed) { "音频传输已中断" }
                        if (mp3 != null) {
                            val tail = mp3.finish()
                            if (pipe != null && !ready.isDone && tail.isNotEmpty()) {
                                ready.complete(newChunkedResponse(Status.OK, mime, pipe))
                            }
                            out.write(tail)
                        }
                    }
                  }
                    history.finish()
                    if (buffer != null) {
                        val bytes = if (format == "wav") wavHeader(buffer.size()) + buffer.toByteArray()
                            else buffer.toByteArray()
                        ready.complete(newFixedLengthResponse(Status.OK, mime, ByteArrayInputStream(bytes), bytes.size.toLong()))
                    }
                }
            } catch (_: EngineBusy) {
                ready.complete(failure("模型忙，请稍后再试", Status.TOO_MANY_REQUESTS).apply {
                    addHeader("Retry-After", "5")
                })
            } catch (e: Throwable) {
                android.util.Log.e("FeiyuApi", "Synthesis failed", e)
                ready.complete(failure("本地语音合成失败", Status.INTERNAL_ERROR))
            } finally {
                if (!ready.isDone) ready.complete(failure("未生成音频", Status.INTERNAL_ERROR))
            }
        }
        return ready.get()
    }
}
