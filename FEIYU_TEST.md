# 肥鱼本地语音测试版

## 分角色注册模型（0.7.0）

APK：`build-output/feiyu-local-tts-roles-sm8650-v0.7.0-debug.apk`。[模型对照表](docs/voice-models.csv)列出 71 个固定音色模型和 7 个自动模型。模型共用一套本地推理权重。打开「模型 → 角色」可按角色复制和修改名称，修改后点击「保存配置」。最新名称以 `GET /v1/models` 为准。

自动模型为 `dafeiyu-1.2-tts-auto`、`gemini-tts-auto`、`claude-tts-auto`、`deepseek-tts-auto`、`gpt-tts-auto`、`grok-tts-auto` 和 `qwen-tts-auto`。调用时只需 `model` 和 `input`。省略 `emotion` 时根据整段文本选择同角色的一种情绪。仍可通过 `emotion` 手动指定。固定模型锁定预设，冲突的 `emotion` 返回 400。模型列表里 `emotion` 为 `auto` 的条目表示自动选择，其余为固定情绪 ID。

```json
{"model":"gemini-tts-auto","input":"好耶！","response_format":"pcm","stream":true}
```

例如 `gemini-tts-bright-happy` 固定为惊喜欢呼。肥鱼固定模型仍为 `dafeiyu-1.2-tts-lively` 和 `dafeiyu-1.2-tts`。其余角色沿用默认自动模型名时，也兼容 0.6.0 的无 `-auto` 后缀名称，兼容别名不重复列出。

RMX3800 本地签名校验、ADB 覆盖安装通过。已核对 78 个模型详情，抽测了自动切换、固定音色、旧名称和情绪冲突。为控制短句异常延长，简短纯中文输入按字数限制生成帧数；「晚安。」四次复测音频长 0.56 至 2.56 秒。未逐个试听所有预设，未运行 GitHub Actions。

## 本地智能情绪（0.6.0）

安装包：`build-output/feiyu-local-tts-emotion-sm8650-v0.6.0-debug.apk`。保留原有两种肥鱼音色、模型改名、流式播放和 GPU 设置。新增六个角色共 69 个预设，使用 62 段不同的参考录音。打开「合成 → 当前音色」选择新角色，「音色情绪」默认随输入更新，也可手动选择。切换角色恢复智能选择，历史记录显示实际使用的情绪。

| 角色 | 默认模型名 | 预设数 |
| --- | --- | ---: |
| Gemini 娘 | `gemini-tts` | 12 |
| Claude 娘 | `claude-tts` | 11 |
| DeepSeek 娘 | `deepseek-tts` | 10 |
| GPT 娘 | `gpt-tts` | 10 |
| Grok 娘 | `grok-tts` | 14 |
| 千问娘 | `qwen-tts` | 12 |

在手机上请求 `GET /v1/models/{模型名}` 可查询 `emotions` 中的 `id` 和 `label`。`POST /v1/audio/speech` 省略 `emotion` 或设为 `auto` 时自动选择；也可传该角色的预设 ID 或中文标签，例如 `bright_happy` 或 `惊喜欢呼`。不支持的情绪返回 400。成功响应头 `X-Feiyu-Emotion` 表示最终使用的预设 ID。

```sh
curl http://127.0.0.1:18765/v1/audio/speech \
  -H 'Content-Type: application/json' \
  -d '{"model":"gemini-tts","input":"太棒了！","emotion":"auto","response_format":"wav","stream":false}' \
  -o happy.wav
```

每次合成按整段文本选择一个主情绪。判断基于本机中文关键词、否定、转折和语气符号，未命中时使用角色默认预设。每个预设使用对应的参考录音提取声纹，并应用采样参数；共用录音的预设听感可能接近。引擎仍为 Qwen3-TTS 0.6B Base，未运行音色包的完整桌面推理流程。原有两种肥鱼音色各自固定。

音色资源已内置；需要从原包重新导入时，在独立应用目录执行 `node tools/import-voices.mjs ../ai_girls_voice_pack`。导入工具核对每段音频的 SHA-256，并生成 `VoiceCatalog.kt`。

本地签名校验通过，ADB 覆盖安装到 RMX3800。11 次合成测试覆盖全部 8 个音色、流式 PCM 和非流式 WAV，均返回非静音音频。验证了“太棒了！”和“我不开心。”的不同自动选择、中文和英文 ID 手动指定、错误情绪的 400 响应。未逐一试听 69 个预设，未运行 GitHub Actions。

## 本机 OpenAI 兼容语音服务（0.5.0）

本地调试 APK：`build-output/feiyu-local-tts-openai-sm8650-v0.5.0-debug.apk`，已校验签名并通过 ADB 覆盖安装至 RMX3800。未执行 GitHub Actions。

打开应用的「模型」页可启停前台服务、复制地址、修改模型名、切换流式合成和调整本机起播延时。更名后点「保存配置」，下一个请求使用新名称。默认可爱为 `dafeiyu-1.2-tts-lively`，温柔为 `dafeiyu-1.2-tts`。起播延时默认 6 秒，允许 0 至 60 整秒，从点击合成时计时，音频未就绪则等待首块。延时只作用于本应用播放，不延迟 HTTP 返回。流式生成比播放慢时，长句可能有停顿。

服务只监听手机回环地址 `http://127.0.0.1:18765/v1`，同机客户端无需鉴权，必填密钥时可填 `local`。模型列表 `GET /v1/models`，单个模型 `GET /v1/models/{id}`。以下示例在手机终端运行：

```sh
curl http://127.0.0.1:18765/v1/audio/speech \
  -H 'Content-Type: application/json' \
  -d '{"model":"dafeiyu-1.2-tts-lively","voice":"alloy","input":"你好，今天过得怎么样？","response_format":"wav","stream":false}' \
  -o example.wav
```

音色由 `model` 决定，忽略 `voice`。`input` 最多 4096 个字符。支持 `mp3`（默认）、`wav` 和 `pcm`（24 kHz 单声道有符号 16 位小端）。省略 `stream` 跟随模型页设置，显式 `true` 返回 HTTP 分块音频；流式 WAV 长度字段为未知值，保存为普通 WAV 文件建议 `false`。仅支持标准语速、音频字节流。引擎忙时返回 429，模型不存在返回 404。

真机验证：可爱音色 PCM 首块 4.18 秒，末块 10.44 秒，音频长 5.92 秒；温柔音色 MP3 与非流式 WAV 正常返回。应用默认延时实测 6.12 秒起播，4 秒音频播放完整。改名和自定义延时未在真机保存复测。

## Vulkan 混合解码（0.4.0）

RMX3800 专用测试包：`build-output/feiyu-local-tts-vulkan-sm8650-v0.4.0-debug.apk`。已本地构建、校验调试签名并通过 ADB 覆盖安装。未运行 GitHub Actions。两种内置音色共用 Qwen3-TTS 0.6B Base Q4_K_M。

在「设置 → 性能设置 → GPU 加速（实验性）」切换。首次安装默认关闭，本次真机测试已打开，应用会记住选择。切换后下次合成重新加载模型。加载后显示 `CPU + Vulkan0` 表示混合模式；关掉开关使用 CPU。建议速度优先时使用 CPU 6 线程。

Adreno 750 在全 GPU 路径创建量化计算管线时失败，因此 Talker 和量化运算留在 CPU，Vulkan 仅执行符合条件的宽通道 FP16 卷积矩阵乘法。本次固定文本触发一次 GPU 矩阵计算。

| RMX3800，6 线程 | 合成耗时 | 音频时长 |
| --- | ---: | ---: |
| 肥鱼可爱，App 混合模式 | 6.2 秒 | 3.7 秒 |
| 肥鱼可爱，原生贪心采样，混合模式 | 4.369、4.375 秒 | 3.52 秒 |
| 肥鱼可爱，原生贪心采样，纯 CPU | 3.964、3.967 秒 | 3.52 秒 |
| 肥鱼温柔，原生随机采样，混合模式 | 5.217 秒 | 4.00 秒 |

原生基准不含模型加载。固定文本为「你好，这是在安卓设备本地运行的语音合成测试。」肥鱼可爱两组原生输出均为 84,480 个采样点，首轮波形余弦相似度 0.99989，混合模式耗时多约 10%。肥鱼温柔首次贪心测试未完成，改用与应用相同的采样温度 0.9 完成，未在 App 界面复测。应用尚未稳定达到 5.8 秒目标。

构建需初始化原生引擎及其 ggml 子模块，在 Windows 上准备好宿主编译器、`glslc`，并将 `VULKAN_SDK` 指向包含 Vulkan 和 SPIR-V 头文件及 SPIRV-Headers CMake 配置的目录。此次使用 `C:\orca-feiyu-tts-test` 构建副本，在项目目录执行：

```powershell
.\gradlew.bat :app:assembleDebug '-Pqwen.armArch=armv8.2-a+fp16+dotprod+i8mm' '-Pqwen.openmp=true' '-Pqwen.vulkan=true'
```

## 早期离线版本

独立 Android 应用，包名 `com.qwen.tts.android`。中文版 APK 位于 `build-output/feiyu-local-tts-offline-zh-debug.apk`。需要 Android 12 或更新版本、arm64 设备。安装包约 910 MiB，首次加载另需约 844 MiB 存储用于解包模型。

1. 用 `adb install -r build-output/feiyu-local-tts-offline-zh-debug.apk` 安装。
2. 打开「肥鱼本地语音测试」。在「合成」页点「当前音色」，选择「肥鱼可爱」或「肥鱼温柔」。
3. 输入中文，点「开始合成」。首次使用会自动解包模型；每个内置音色首次使用时提取说话人特征。生成结果会自动播放，也可以从「历史」播放或导出 WAV。

两条声线共用内置的 Qwen3-TTS 0.6B Base Q4_K_M 推理模型。声音来自各自参考音频的本地克隆，与原插件的 CosyVoice3 专用权重效果可能不同。应用不需要网络权限，也无需首次下载。

- 推理权重：[`Serveurperso/Qwen3-TTS-GGUF`](https://huggingface.co/Serveurperso/Qwen3-TTS-GGUF)，包含 Talker 与 12 Hz 音频 tokenizer。
- 参考音频：[`Esmerubphire/FeiyuVoice-CosyVoice3`](https://modelscope.cn/models/Esmerubphire/FeiyuVoice-CosyVoice3) 的 `cute_N01.wav` 和 `gentle_N10.wav`。来源与授权见原项目的 `COPYRIGHT.md`，本 APK 用于本地测试。
- 应用与引擎：MIT 许可的 [`Danmoreng/qwen3-tts-android`](https://github.com/Danmoreng/qwen3-tts-android) 与它的原生引擎子模块。

## 骁龙 8 Gen 3 加速测试（0.3.0）

APK：`build-output/feiyu-local-tts-cpu-sm8650-debug.apk`。原生代码使用 `-O3`、OpenMP 和该设备支持的 ARM FP16 / DotProd / I8MM 指令；默认使用 6 个线程。此专用 APK 需要处理器支持这些指令。两条音色及内置模型保持一致。

```powershell
.\gradlew.bat :app:assembleDebug '-Pqwen.armArch=armv8.2-a+fp16+dotprod+i8mm' '-Pqwen.openmp=true'
```

realme RMX3800 同一句 22 字中文，旧版 App 的肥鱼可爱耗时 173.9 秒（音频 4.08 秒），新版 App 的肥鱼可爱耗时 7.2 秒（音频 3.44 秒）、肥鱼温柔耗时 11.5 秒（音频 4.56 秒）。这是已完成的实际合成，包含了采样后时长不同的输出。原生基准使用贪心采样且不计模型加载，最快 4.8–5.2 秒；连续复测期间观察到 Android 热状态 3，耗时显著上升。30 倍尚未在 App 中稳定复现。Adreno OpenCL 子路径未达到可交付状态。

## 线程选项与 GPU 复测（0.3.1）

本地签名调试 APK：`build-output/feiyu-local-tts-cpu-sm8650-v0.3.1-debug.apk`。已通过 ADB 覆盖安装到 RMX3800。「设置 → 性能设置」在系统向应用提供至少 8 个 CPU 核心时显示「8 线程」，默认仍为 6。真机选中 8 线程后用肥鱼可爱成功合成，界面显示音频 3.8 秒、耗时 10.3 秒，测试后恢复 6 线程。

同一句文本、同一说话人特征、贪心采样的原生对照不计加载，四次均生成 84,480 个采样点。依次为：6 线程 4.55 秒、8 线程 8.80 秒、8 线程 24.03 秒、6 线程 12.20 秒。各次开始前热状态为 1、1、1、2，结束后达到 3；这组对照未显示 8 线程有收益。

Adreno 750 的 OpenCL 实验将声码器码本改为通过后端接口读写，绕过了原先的加载崩溃，成功加载 Talker 和声码器（约 17.7 秒）。但进程在 80 秒时限内没有输出音频，超时退出。因此测试 APK 只启用 CPU，Vulkan 未完成真机性能验证。
