package com.qwen.tts.android

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow

internal const val DEFAULT_PORT = 18765
internal val validPorts = 1024..65535
internal fun apiUrl(port: Int) = "http://127.0.0.1:$port/v1"

internal data class ModelConfig(
    val ids: List<String> = speechModels.map { it.defaultId },
    val streaming: Boolean = true,
    val delaySeconds: Int = 6,
) {
    fun lookup(id: String): SpeechModel? {
        val index = ids.indexOf(id)
        if (index >= 0) return speechModels[index]
        // Old clients may still send the original role name without "-auto".
        val alias = speechModels.indices.find { i ->
            speechModels[i].legacyId == id && ids[i] == speechModels[i].defaultId
        }
        return alias?.let { speechModels[it] }
    }
}

class FeiyuApplication : Application() {
    internal val cpuCheck = java.util.concurrent.CompletableFuture<Result<String>>()
    internal val cpuStatus = MutableStateFlow("正在检测 CPU 内核…")

    override fun onCreate() {
        super.onCreate()
        kotlin.concurrent.thread(name = "feiyu-cpu-check") {
            val result = runCatching {
                com.qwen.tts.studio.engine.CpuKernelProbe.prepare(applicationInfo.nativeLibraryDir)
            }
            cpuStatus.value = result.fold(
                onSuccess = { "CPU 内核：$it" },
                onFailure = {
                    android.util.Log.e("FeiyuTts", "CPU kernel check failed", it)
                    "CPU 内核检测失败"
                }
            )
            cpuCheck.complete(result)
        }
    }

    // The activity and loopback service must never load separate copies of the engine.
    internal val studio by lazy { MainViewModel(this) }
    private val prefs by lazy { getSharedPreferences("model-config", Context.MODE_PRIVATE) }
    internal val config by lazy {
        val migrating = !prefs.getBoolean("roleModels", false)
        val overrides = speechModels.map { model ->
            prefs.getString(model.preference, null)?.takeUnless { migrating && it == model.legacyId }
        }
        val used = overrides.filterNotNull().mapTo(mutableSetOf()) { it.lowercase() }
        val ids = speechModels.mapIndexed { index, model ->
            overrides[index]?.let { return@mapIndexed it }
            val base = model.defaultId
            var id = base
            var suffix = 2
            while (!used.add(id.lowercase())) id = "${base.take(93)}-${suffix++}"
            id
        }
        MutableStateFlow(ModelConfig(
            ids,
            prefs.getBoolean("stream", true), prefs.getInt("delay", 6),
        ))
    }
    internal val running = MutableStateFlow(false)
    internal val port by lazy { MutableStateFlow(prefs.getInt("port", DEFAULT_PORT)) }
    internal val serviceError = MutableStateFlow<String?>(null)
    internal val enabled get() = prefs.getBoolean("enabled", true)

    internal fun applyPort(value: Int) {
        if (value !in validPorts) return
        serviceError.value = null
        if (!enabled) {
            savePort(value)
            return
        }
        runCatching {
            startForegroundService(Intent(this, SpeechService::class.java).putExtra("port", value))
        }.onFailure { serviceError.value = "无法更改端口，请稍后重试" }
    }

    internal fun savePort(value: Int) {
        prefs.edit().putInt("port", value).apply()
        port.value = value
    }

    internal fun save(settings: ModelConfig) {
        val editor = prefs.edit()
        speechModels.forEachIndexed { i, model -> editor.putString(model.preference, settings.ids[i]) }
        editor.putBoolean("roleModels", true).putBoolean("stream", settings.streaming)
            .putInt("delay", settings.delaySeconds).apply()
        config.value = settings
    }

    internal fun setService(on: Boolean) {
        prefs.edit().putBoolean("enabled", on).apply()
        serviceError.value = null
        val intent = Intent(this, SpeechService::class.java)
        runCatching { if (on) startForegroundService(intent) else stopService(intent) }
            .onFailure { serviceError.value = "本机服务启动失败，请重试" }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun ModelScreen() {
    val app = LocalContext.current.applicationContext as FeiyuApplication
    val saved by app.config.collectAsState()
    val running by app.running.collectAsState()
    val cpuStatus by app.cpuStatus.collectAsState()
    val error by app.serviceError.collectAsState()
    val port by app.port.collectAsState()
    var portText by rememberSaveable(port) { mutableStateOf(port.toString()) }
    val proposed = portText.toIntOrNull()?.takeIf { it in validPorts }
    var ids by rememberSaveable { mutableStateOf(ArrayList(saved.ids)) }
    var roleId by rememberSaveable { mutableStateOf(roles.first().id) }
    val role = roles.first { it.id == roleId }
    var expanded by remember { mutableStateOf(false) }
    var delay by rememberSaveable { mutableStateOf(saved.delaySeconds.toString()) }
    var streaming by rememberSaveable { mutableStateOf(saved.streaming) }
    val valid = remember { Regex("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,95}") }
    val counts = ids.groupingBy { it.lowercase() }.eachCount()
    val invalid = ids.indices.find { !valid.matches(ids[it]) || counts[ids[it].lowercase()] != 1 }
    val issue = when {
        invalid != null -> {
            val model = speechModels[invalid]
            "${model.role.name} · ${model.label}：" + if (!valid.matches(ids[invalid]))
                "名称以字母或数字开头，可含 . _ -，最多 96 个字符" else "模型名称重复"
        }
        (delay.toIntOrNull() ?: -1) !in 0..60 -> "起播延时范围为 0 到 60 秒"
        else -> null
    }
    val edited = ModelConfig(ids, streaming, delay.toIntOrNull() ?: 6)
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("模型配置", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("本机 OpenAI 兼容服务", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(running, app::setService)
        }
        Text("模型按需加载，空闲 1 分钟后自动释放。查询模型和心跳不会唤醒模型。",
            style = MaterialTheme.typography.bodySmall)
        Text(cpuStatus, style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(apiUrl(port), Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
            IconButton(onClick = {
                app.getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("Base URL", apiUrl(port)))
            }) { Icon(Icons.Default.ContentCopy, "复制接口地址") }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(portText, { portText = it }, Modifier.weight(1f), singleLine = true,
                label = { Text("本机端口") }, isError = proposed == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedButton(onClick = { proposed?.let(app::applyPort) },
                enabled = proposed != null && proposed != port) { Text("应用端口") }
        }
        if (proposed == null) Text("端口须为 1024 至 65535 的整数", color = MaterialTheme.colorScheme.error)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("流式合成", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(streaming, { streaming = it })
        }
        OutlinedTextField(delay, { delay = it }, Modifier.fillMaxWidth(), singleLine = true,
            enabled = streaming, label = { Text("本机起播延时（秒）") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        HorizontalDivider()
        Text("角色模型 · 共 ${ids.size} 个", style = MaterialTheme.typography.titleMedium)
        ExposedDropdownMenuBox(expanded, { expanded = it }) {
            OutlinedTextField("${role.name} · ${role.moods.size + 1} 个模型", {}, readOnly = true,
                modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                label = { Text("角色") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) })
            ExposedDropdownMenu(expanded, { expanded = false }) {
                roles.forEach { item ->
                    DropdownMenuItem(text = { Text("${item.name} · ${item.moods.size + 1} 个模型") },
                        onClick = { roleId = item.id; expanded = false })
                }
            }
        }
        speechModels.forEachIndexed { i, model ->
            if (model.role !== role) return@forEachIndexed
            OutlinedTextField(ids[i], { value -> ids = ArrayList(ids).apply { set(i, value.trim()) } },
                Modifier.fillMaxWidth(), singleLine = true, label = { Text(model.label) },
                trailingIcon = {
                    IconButton(onClick = {
                        app.getSystemService(android.content.ClipboardManager::class.java)
                            .setPrimaryClip(android.content.ClipData.newPlainText(model.label, ids[i]))
                    }) { Icon(Icons.Default.ContentCopy, "复制${model.label}模型名") }
                },
                isError = !valid.matches(ids[i]) || counts[ids[i].lowercase()] != 1)
        }
        issue?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = {
                val defaults = ModelConfig()
                ids = ArrayList(defaults.ids)
                streaming = defaults.streaming
                delay = defaults.delaySeconds.toString()
            }) { Text("恢复默认") }
            Button(onClick = { app.save(edited) }, enabled = issue == null && saved != edited,
                modifier = Modifier.weight(1f)) { Text(if (saved == edited && issue == null) "已保存" else "保存配置") }
        }
    }
}
