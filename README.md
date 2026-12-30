# AI TTS · 安卓离线语音合成

在 Android 手机上运行 Qwen3-TTS 0.6B Base Q4_K_M。可以直接输入中文、录制自己的参考音色、边生成边播放，也可以让同一台手机上的其他应用通过 OpenAI 兼容接口调用。权重随 APK 打包，合成时无需联网。

在 realme RMX3800（骁龙 8 Gen 3）上，同一句中文、同一肥鱼可爱音色，旧版应用耗时 **173.9 秒**，优化版耗时 **7.2 秒**。这次任务完成时间缩短约 **96%**，约为原来的 **1/24.2**。以下保留音频长度，方便判断实际吞吐量。

## 速度与首音延迟

测试文本：「你好，这是在安卓设备本地运行的语音合成测试。」以下是项目开发期间的历史实测。RTF = 合成耗时 ÷ 音频时长，越低越好；RTF 小于 1 才代表这一轮生成快于播放。

| 测试场景 | 合成耗时 | 输出音频 | RTF |
| --- | ---: | ---: | ---: |
| 旧版 App，肥鱼可爱 | 173.9 s | 4.08 s | 42.62 |
| 0.3.0 优化 CPU，肥鱼可爱 | 7.2 s | 3.44 s | 2.09 |
| 0.3.0 优化 CPU，肥鱼温柔 | 11.5 s | 4.56 s | 2.52 |
| 0.4.0 App，混合解码，肥鱼可爱 | 6.2 s | 3.70 s | 1.68 |

前两行采用随机采样，输出长度不同。按每秒音频所需的计算时间折算，吞吐量约提升 **20.4 倍**。这是单台设备的样本，无法据此保证稳定 30 倍。连续合成时观察到手机进入热状态 3，耗时随之上升。

0.5.0 的一次流式 PCM 请求在 **4.18 秒**收到首块，**10.44 秒**收到末块，生成 5.92 秒音频。客户端比等待完整文件早 6.26 秒拿到可播放数据。另一次应用内播放在点击后 6.12 秒开始，完整播放了 4 秒音频。两组计时来自不同请求。

## 为什么会更快

1. **把 CPU 用在实际计算上。** [原生构建配置](app/src/main/cpp/CMakeLists.txt)让调试 APK 的 C++ 推理代码也以 `-O3` 编译。骁龙专用构建启用 FP16、DotProd、I8MM，让 ggml 可使用半精度、向量点积和整数矩阵乘法内核；OpenMP 把可并行的计算拆给多个 CPU 核心。实测设备默认 6 线程，可在设置中调整。各项优化未做独立消融，不能将总增幅归给单个开关。
2. **减少重复工作。** Q4_K_M 量化降低权重存储和读取开销。应用与本机服务共用一个引擎，71 个固定音色和 7 个自动入口共用同一套权重。每段参考音频首次使用时提取声纹，之后直接读取缓存。切换情绪无需加载另一套 0.6B 模型。
3. **生成与播放重叠。** JNI 分块回传音频，HTTP 客户端收到首块即可解码。应用内默认预缓冲 6 秒，可设为 0 至 60 秒。流式缩短等待首音的时间；生成跟不上播放时仍可能停顿。
4. **限制异常长尾。** 0.7.0 起对简短纯中文按字数设置生成上限，避免漏掉结束标记时一直生成。例如「晚安。」曾生成 40.96 秒，限制后四次输出为 0.56 至 2.56 秒。该上限也可能截断异常缓慢的尾音。

**GPU 是否更快？** 在 Adreno 750 上，全 GPU 量化管线初始化失败。实验模式只将适合的宽通道 FP16 卷积矩阵乘法交给 Vulkan，Talker 和量化计算仍在 CPU。相同贪心采样和相同 3.52 秒输出下，原生纯 CPU 为 3.964、3.967 秒，混合模式为 4.369、4.375 秒，后者约慢 10%。这组基准不含模型加载，不能直接与 App 耗时比较。该机型优先建议 CPU 6 线程。

## 从音频文件新建音色

打开「音色 → 新建音色」，填写名称后点「导入音频」。系统文件选择器支持选择 WAV、MP3、M4A 等设备可解码的音频。应用在本机将样本转成单声道 WAV 并提取声纹，创建后自动选中该音色。长文件只使用开头 30 秒，建议先准备一段无配乐的清晰单人说话样本。导入无需麦克风权限，也不会上传文件；也可以继续使用原有录音入口。

## 按需加载与待机

从 0.8.2 起，开启本机服务只监听端口。合成、提取声纹或手动加载时才加载模型。任务结束后计时 60 秒，新任务会取消旧计时。到期后应用销毁原生推理上下文，并通过 Android 的 `mallopt(M_PURGE, 0)` 请求归还空闲内存页。服务仍可接收请求，下次合成需要重新加载权重。应用进程、播放缓冲和系统缓存仍可能占用部分内存。设备深度休眠可能推迟计时器执行。

同机访问 `GET /v1/health` 或 `GET /health` 可查看 `loaded`（模型是否已加载）、`busy`（是否忙）和 `idle_timeout_seconds`。健康检查和列出模型不会加载模型或重置计时，也无需定时轮询。合成结束后，待一分钟再查询，应看到 `loaded: false` 和 `busy: false`。实际内存可在电脑上运行 `adb shell dumpsys meminfo com.qwen.tts.android`，对比合成结束与待机后的 `TOTAL PSS`。

## 本机接口与端口

打开「模型」，输入 `1024` 到 `65535` 的整数并点「应用端口」。默认地址为 `http://127.0.0.1:18765/v1`，改完后复制页面显示的实际地址。服务运行时先绑定新端口，失败则保留旧端口。合成期间请等请求完成再切换。服务关闭时只保存设置，下次启动使用新端口。

服务仅监听手机的 `127.0.0.1`，同机客户端无需密钥，必填可填 `local`。下列命令在手机终端执行，使用自定义端口时替换 `18765`。

```sh
base=http://127.0.0.1:18765/v1
curl "$base/models"
curl "$base/models/gemini-tts-auto"
curl "$base/audio/speech" -H 'Content-Type: application/json' \
  -d '{"model":"gemini-tts-auto","input":"好耶，终于成功了！","response_format":"wav","stream":false}' \
  -o hello.wav
```

`model` 决定音色，兼容客户端传入的 `voice` 会被忽略。`input` 上限 4096 个字符。支持 MP3、WAV、PCM（24 kHz 单声道 16 位小端）。从 0.8.1 起，未指定 `stream` 的 WAV 请求默认返回带准确长度的完整文件；MP3、PCM 默认跟随应用设置。显式传入 `stream: true` 仍可获取分块 WAV，此时文件头长度未知。

从 0.8.4 起，API 合成成功后在「历史」显示「API 调用」，可试听、导出或删除，保存原文及实际生成的 WAV。应用内和 API 合成都自动跳过常见颜文字（如 `(^_^)`、`T_T`、`:)`）和 Emoji（如 `😂`）。纯表情请求不会启动推理。历史仍保留原文，表情也可参与自动音色判断。

大肥鱼之家自动朗读默认请求 WAV，先保存再播放，无需更改格式。引擎忙时允许一个请求等待最多 15 秒，等候超时、录音中或并发争用时可能返回 429 和 `Retry-After: 5`，表示设备忙。未知模型返回 404。长回复的总合成时间仍受客户端超时设置限制。

## 角色与情绪

| 角色 | 自动选择模型 | 固定音色数量 |
| --- | --- | ---: |
| 肥鱼 | `dafeiyu-1.2-tts-auto` | 2 |
| Gemini 娘 | `gemini-tts-auto` | 12 |
| Claude 娘 | `claude-tts-auto` | 11 |
| DeepSeek 娘 | `deepseek-tts-auto` | 10 |
| GPT 娘 | `gpt-tts-auto` | 10 |
| Grok 娘 | `grok-tts-auto` | 14 |
| 千问娘 | `qwen-tts-auto` | 12 |

[全部 78 个默认模型名](docs/voice-models.csv)可在「模型 → 角色」修改。自动模型根据整段文本的关键词、语气符号、否定与转折选择同角色的预设；没有明显线索时使用角色默认值。固定模型如 `gemini-tts-bright-happy` 始终使用指定预设。响应头 `X-Feiyu-Emotion` 返回实际情绪 ID。可用 `emotion` 指定该角色已有的情绪 ID 或中文标签，与固定预设冲突时返回 400。

## 通用版与处理器适配

通用 APK 支持 Android 12 及以上的 `arm64-v8a` 和 `x86_64` 设备，两种架构共用同一套模型权重。从 0.8.6 起，TTS 在进程启动时就后台选择 CPU 内核：全新安装后第一次打开即检查；覆盖升级时收到系统的更新通知也会检查。「模型」页可以在首次合成前查看内核。检查只加载原生运行库，不读取模型权重；合成仍按需加载。

| 架构 | 内核选择优先级 |
| --- | --- |
| ARM64（骁龙、天玑、Exynos、Tensor、麒麟等） | FP16 + DotProd + I8MM → FP16 + DotProd → DotProd → 基础 NEON |
| x86_64（部分安卓设备、模拟器） | AVX2 → AVX → SSE4.2 → 基础内核 |

通用版使用 CPU，不依赖 GPU 驱动。不支持 32 位 Android 或 RISC-V。手机在「设置」中可查看当前推理后端，实际速度取决于内核、空闲内存和设备温度。

## 从源码构建

需要 JDK 21、Android SDK 36、NDK 28.2.13676358、CMake 3.22.1、PowerShell 7。Windows 建议使用不含中文的短路径。源码包含参考音频，两个 GGUF 权重在构建前下载并校验 SHA-256。首次加载还需约 844 MiB 存储用于解包权重。

```powershell
git clone --recurse-submodules https://github.com/silent-QAQ/ai-tts-.git
cd ai-tts-
pwsh -File tools/fetch-models.ps1
.\gradlew.bat :app:assembleDebug '-Pqwen.openmp=true'
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

追加 `-Pqwen.armArch=armv8.2-a+fp16+dotprod+i8mm` 会改为仅支持该指令组合的 ARM64 专用包。`-Pqwen.vulkan=true` 切换为带实验 GPU 的 ARM64 构建，需要宿主编译器、`glslc` 和包含 Vulkan、SPIR-V 头文件及 SPIRV-Headers CMake 配置的 `VULKAN_SDK`。保留默认选项即可生成通用 CPU 版。

## 来源

应用基于 [Danmoreng/qwen3-tts-android](https://github.com/Danmoreng/qwen3-tts-android)，原生代码基于 [qwen3-tts.cpp](https://github.com/Danmoreng/qwen3-tts.cpp/tree/4562731dc612cb87b4cd1eedac275a17d1078773) 并包含本项目的 JNI、流式合成和混合解码修改。源码许可见 [LICENSE](LICENSE) 和 [原生引擎许可](external/qwen3-tts.cpp/LICENSE)。

权重来自 [Serveurperso/Qwen3-TTS-GGUF](https://huggingface.co/Serveurperso/Qwen3-TTS-GGUF)。肥鱼参考录音来自 [FeiyuVoice-CosyVoice3](https://modelscope.cn/models/Esmerubphire/FeiyuVoice-CosyVoice3)，另外六个角色来自 `ai_girls_voice_pack`。音色、模型权重的授权独立于代码许可。69 个情绪预设使用 62 段参考音频，部分预设共享录音；本地声纹克隆与原始模型的听感可能不同。
