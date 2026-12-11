package com.readaloud.app.sherpa

import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.readaloud.app.data.model.VoiceMode
import com.readaloud.app.tts.ModelCatalog
import com.readaloud.app.tts.ModelKind
import com.readaloud.app.tts.ModelManager
import com.readaloud.app.tts.TtsAudio
import com.readaloud.app.tts.TtsEngine
import com.readaloud.app.tts.TtsVoiceRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min

/**
 * sherpa-onnx 端侧引擎适配（可选源码集，默认不编译）。
 *
 * 仅在 `-PenableSherpa=true` 且 `app/libs/sherpa-onnx.aar` 存在时参与构建。
 * 通过 [com.readaloud.app.tts.TtsEngineFactory] 反射实例化，主源码集不感知本类。
 *
 * 每个模型目录对应一个 OfflineTts 实例，按 voice.modelId 切换；同一模型的多个
 * 说话人只切换 sid，不重建引擎。模型不进 APK，解压到 `filesDir/models/<modelId>/`。
 */
class SherpaOnnxTtsEngine(
    context: android.content.Context,
    modelsDir: File,
) : TtsEngine {

    private val appContext = context.applicationContext

    private val modelsDir: File = modelsDir
    private val lock = Mutex()
    private val engines = ConcurrentHashMap<String, OfflineTts>()

    @Volatile
    private var currentModelId: String = ModelCatalog.LEGACY_DIR

    override val engineId: String = "sherpa-onnx"

    /** 音频缓存记录的模型来源；随当前音色变化。 */
    override val modelId: String get() = currentModelId

    override var sampleRate: Int = 22_050
        private set

    override val isReady: Boolean get() = engines[currentModelId] != null

    override suspend fun load(voice: TtsVoiceRef?) = withContext(Dispatchers.IO) {
        lock.withLock {
            val id = voice?.modelId?.takeIf { it.isNotBlank() } ?: ModelCatalog.LEGACY_DIR
            if (currentModelId == id && engines.containsKey(id)) return@withLock
            val engine = engines.getOrPut(id) { createEngine(id) }
            currentModelId = id
            sampleRate = engine.sampleRate()
        }
    }

    override suspend fun synthesize(text: String, voice: TtsVoiceRef?): TtsAudio {
        load(voice)
        return withContext(Dispatchers.IO) {
            val engine = engines[currentModelId] ?: error("TTS 未加载")
            if (voice?.mode == VoiceMode.REFERENCE_CLONE && voice.referenceAudioPath.isNullOrBlank()) {
                error("reference_clone 模式需要参考音频")
            }
            val audio = engine.generate(text, voice?.speakerId ?: 0, 1.0f)
            TtsAudio(
                pcm16 = toPcm16(audio.samples),
                sampleRate = audio.sampleRate,
                channels = 1,
            )
        }
    }

    override fun release() {
        engines.values.forEach { runCatching { it.release() } }
        engines.clear()
    }

    private fun createEngine(id: String): OfflineTts {
        var dir = File(modelsDir, id)
        if (!dir.isDirectory) {
            // bootstrap 尚未完成时按需解压内嵌模型（installBundledModels 内部有锁，可安全重复调用）。
            ModelManager(appContext).installBundledModels()
            dir = File(modelsDir, id)
        }
        require(dir.isDirectory) { "模型目录不存在：${dir.absolutePath}" }
        val pack = ModelCatalog.byId(id)
        // 不设置 lang：Kokoro v1.1 的 espeak 语音来自模型元数据；传短码（如 "z"）会导致 native SIGABRT。
        val config = when (pack?.kind) {
            ModelKind.KOKORO -> buildKokoroConfig(dir)
            else -> buildVitsConfig(dir)
        }
        return OfflineTts(assetManager = null, config = config)
    }

    private fun buildVitsConfig(dir: File): OfflineTtsConfig {
        val model = required(dir, "model.onnx")
        val tokens = required(dir, "tokens.txt")
        val lexicon = optional(dir, "lexicon.txt")
        // 有 lexicon 时不传 dataDir，否则会走 piper-phonemize/espeak 路径，
        // 它只接受单字符 token，遇到 zh/ch/sh 这类多字符音素会直接退出进程。
        val dataDir = if (lexicon.isEmpty()) optionalDir(dir, "espeak-ng-data") else ""
        val vits = OfflineTtsVitsModelConfig(
            model = model.absolutePath,
            tokens = tokens.absolutePath,
            lexicon = lexicon,
            dataDir = dataDir,
            dictDir = optionalDir(dir, "dict"),
        )
        return OfflineTtsConfig(
            model = OfflineTtsModelConfig(vits = vits, numThreads = 2),
            ruleFsts = ruleFsts(dir),
        )
    }

    private fun buildKokoroConfig(dir: File): OfflineTtsConfig {
        val model = required(dir, "model.onnx")
        val voices = required(dir, "voices.bin")
        val tokens = required(dir, "tokens.txt")
        val lexicon = listOf("lexicon-us-en.txt", "lexicon-zh.txt")
            .map { File(dir, it) }
            .filter { it.isFile }
            .joinToString(",") { it.absolutePath }
        val kokoro = OfflineTtsKokoroModelConfig(
            model = model.absolutePath,
            voices = voices.absolutePath,
            tokens = tokens.absolutePath,
            dataDir = optionalDir(dir, "espeak-ng-data"),
            lexicon = lexicon,
            dictDir = optionalDir(dir, "dict"),
        )
        return OfflineTtsConfig(
            model = OfflineTtsModelConfig(kokoro = kokoro, numThreads = 2),
            ruleFsts = ruleFsts(dir),
        )
    }

    private fun required(dir: File, name: String): File {
        val file = File(dir, name)
        require(file.isFile) { "缺少 $name：${file.absolutePath}" }
        return file
    }

    private fun optional(dir: File, name: String): String =
        File(dir, name).takeIf { it.isFile }?.absolutePath.orEmpty()

    private fun optionalDir(dir: File, name: String): String =
        File(dir, name).takeIf { it.isDirectory }?.absolutePath.orEmpty()

    private fun ruleFsts(dir: File): String = listOf(
        "phone.fst",
        "date.fst",
        "number.fst",
        "new_heteronym.fst",
    ).map { File(dir, it) }
        .filter { it.isFile }
        .joinToString(",") { it.absolutePath }

    private fun toPcm16(samples: FloatArray): ByteArray {
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val clamped = max(-1f, min(1f, samples[i]))
            val value = (clamped * 32767f).toInt()
            out[i * 2] = (value and 0xFF).toByte()
            out[i * 2 + 1] = ((value shr 8) and 0xFF).toByte()
        }
        return out
    }
}
