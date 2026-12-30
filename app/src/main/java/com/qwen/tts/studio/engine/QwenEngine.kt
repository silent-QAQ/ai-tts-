package com.qwen.tts.studio.engine

internal object CpuKernelProbe {
    fun prepare(nativeLibraryDir: String): String {
        System.loadLibrary("qwen3_tts_jni")
        return checkNotNull(nativePrepare(nativeLibraryDir)) { "无法为此设备初始化 CPU 推理内核" }
    }

    private external fun nativePrepare(nativeLibraryDir: String): String?
}

class QwenEngine internal constructor() : AutoCloseable {
    private var nativePtr: Long = 0

    companion object {
        const val BACKEND_AUTO: Int = 0
        const val BACKEND_CPU: Int = 1
        const val BACKEND_VULKAN_DECODER: Int = 3
    }

    class NativeParams(
        val languageId: Int = 2050,
        val instruction: String? = null,
        val speaker: String? = null,
        val maxAudioTokens: Int = 512,
        val recipeTemperature: Float = 0f,
    )

    class NativeResult(
        val audio: FloatArray?,
        val sampleRate: Int,
        val success: Boolean,
        val errorMsg: String?,
        val timeMs: Long,
    ) {
        val tokenizeMs: Long = 0L
        val encodeMs: Long = 0L
        val generateMs: Long = 0L
        val decodeMs: Long = 0L
        val decodeFrames: Int = 0
        val decodeSamples: Long = 0L
        val decodeGraphComputeMs: Long = 0L
    }

    class NativeCapabilities(
        val loaded: Boolean,
        val supportsCloning: Boolean,
        val supportsNamedSpeakers: Boolean,
        val supportsInstruction: Boolean,
        val speakerEmbeddingDim: Int,
        val modelKind: Int,
        val speakerCount: Int,
    )

    fun interface ProgressCallback {
        fun onProgress(tokensGenerated: Int, maxTokens: Int)
    }

    fun interface AudioCallback {
        fun onAudioChunk(samples: FloatArray, rate: Int, start: Long, end: Long,
                         frameStart: Int, frameEnd: Int, textStart: Int, textEnd: Int,
                         alignment: Int, confidence: Float): Boolean
    }

    fun stream(text: String, embedding: String?, params: NativeParams, collect: Boolean,
               emit: (FloatArray) -> Boolean): NativeResult =
        nativeSynthesizeStreaming(nativePtr, text, null, embedding, params, 1.6f, 0.48f, collect) {
            samples, rate, _, _, _, _, _, _, _, _ -> rate == 24000 && emit(samples)
        }

    private external fun nativeSynthesizeStreaming(
        ptr: Long, text: String, reference: String?, embedding: String?, params: NativeParams,
        chunkSeconds: Float, contextSeconds: Float, collect: Boolean, callback: AudioCallback,
    ): NativeResult

    init {
        nativePtr = nativeInit()
        check(nativePtr != 0L) { "无法初始化语音推理引擎" }
    }

    fun loadModels(modelDir: String, modelName: String? = null): Boolean =
        nativeLoadModels(nativePtr, modelDir, modelName)

    fun synthesize(
        text: String,
        referenceWav: String? = null,
        speakerEmbeddingPath: String? = null,
        params: NativeParams = NativeParams(),
    ): NativeResult =
        nativeSynthesize(nativePtr, text, referenceWav, speakerEmbeddingPath, params)

    fun getLastError(): String? = nativeGetLastError(nativePtr)

    fun getActiveBackendName(): String? = nativeGetActiveBackendName()

    fun setBackendPreference(preference: Int): Boolean = nativeSetBackendPreference(preference)

    fun getCompiledBackendMask(): Int = nativeGetCompiledBackendMask()

    fun setCpuThreads(nThreads: Int): Boolean = nativeSetCpuThreads(nThreads)

    fun getCpuThreads(): Int = nativeGetCpuThreads()

    fun setProgressCallback(callback: ProgressCallback?): Boolean =
        nativeSetProgressCallback(nativePtr, callback)

    fun getModelCapabilities(): NativeCapabilities? =
        nativeGetModelCapabilities(nativePtr)

    fun extractSpeakerEmbedding(referenceWav: String, outputPath: String): Boolean =
        nativeExtractSpeakerEmbedding(nativePtr, referenceWav, outputPath)

    fun getAvailableSpeakers(): List<String> {
        val raw = nativeGetAvailableSpeakers(nativePtr).orEmpty()
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
    }

    override fun close() {
        if (nativePtr != 0L) {
            nativeFree(nativePtr)
            nativePtr = 0
        }
    }

    private external fun nativeInit(): Long
    private external fun nativeFree(ptr: Long)
    private external fun nativeSetBackendPreference(preference: Int): Boolean
    private external fun nativeGetCompiledBackendMask(): Int
    private external fun nativeSetCpuThreads(nThreads: Int): Boolean
    private external fun nativeGetCpuThreads(): Int
    private external fun nativeSetProgressCallback(ptr: Long, callback: ProgressCallback?): Boolean
    private external fun nativeGetActiveBackendName(): String?
    private external fun nativeLoadModels(ptr: Long, modelDir: String, modelName: String?): Boolean
    private external fun nativeSynthesize(
        ptr: Long,
        text: String,
        referenceWav: String?,
        speakerEmbeddingPath: String?,
        params: NativeParams?,
    ): NativeResult
    private external fun nativeGetLastError(ptr: Long): String?
    private external fun nativeGetModelCapabilities(ptr: Long): NativeCapabilities?
    private external fun nativeExtractSpeakerEmbedding(ptr: Long, referenceWav: String, outputPath: String): Boolean
    private external fun nativeGetAvailableSpeakers(ptr: Long): String?
}
