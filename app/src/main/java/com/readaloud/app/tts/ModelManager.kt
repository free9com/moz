package com.readaloud.app.tts

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

/** 单个可下载模型文件（归档或单文件）。sizeBytes / sha256 为空表示未校验。 */
data class ModelSpec(
    val id: String,
    val displayName: String,
    val fileName: String,
    val url: String,
    val sha256: String,
    val sizeBytes: Long,
    val license: String,
)

data class ModelDownloadState(
    val modelId: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val done: Boolean = false,
    val message: String? = null,
    val error: String? = null,
)

/**
 * 模型分发：放 app 私有目录，首次使用下载 + 完整性校验 + 断点续传 + 失败重试（P4 / R3 / R11）。
 * 模型不进 APK。
 */
class ModelManager(private val context: Context) {

    companion object {
        /** 防止 bootstrap 与引擎加载并发解压同一批模型。 */
        private val INSTALL_LOCK = Any()
    }

    val modelsDir: File
        get() = File(context.filesDir, "models").apply { mkdirs() }

    fun fileFor(spec: ModelSpec): File = File(modelsDir, spec.fileName)

    fun isFileReady(spec: ModelSpec): Boolean {
        val file = fileFor(spec)
        if (!file.isFile || file.length() <= 0L) return false
        return spec.sizeBytes <= 0L || file.length() == spec.sizeBytes
    }

    fun isDirectoryReady(dir: File, requiredFiles: List<String>): Boolean {
        if (!dir.isDirectory) return false
        return requiredFiles.all {
            val entry = File(dir, it)
            entry.isFile || entry.isDirectory
        }
    }

    fun isPackReady(pack: ModelPack): Boolean =
        isDirectoryReady(File(modelsDir, pack.id), pack.requiredFiles)

    suspend fun verifyChecksum(spec: ModelSpec): Boolean = withContext(Dispatchers.IO) {
        val file = fileFor(spec)
        if (!file.isFile) return@withContext false
        if (spec.sha256.isBlank()) return@withContext true
        sha256(file).equals(spec.sha256, ignoreCase = true)
    }

    /**
     * 下载（断点续传 + 最多 3 次重试 + 校验后原子改名）。
     * 进度通过 Flow 回传，完成后 `done = true`。
     */
    fun download(spec: ModelSpec): Flow<ModelDownloadState> = flow {
        require(spec.url.isNotBlank()) { "模型 ${spec.id} 未配置下载地址" }
        val target = fileFor(spec)
        val part = File(modelsDir, spec.fileName + ".part")

        var attempt = 0
        while (true) {
            try {
                downloadOnce(spec, part) { downloaded, total ->
                    emit(
                        ModelDownloadState(
                            modelId = spec.id,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                        )
                    )
                }
                if (spec.sha256.isNotBlank() && !sha256(part).equals(spec.sha256, true)) {
                    throw IOException("SHA-256 校验失败")
                }
                if (target.exists() && !target.delete()) throw IOException("无法覆盖旧文件")
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                emit(
                    ModelDownloadState(
                        modelId = spec.id,
                        downloadedBytes = target.length(),
                        totalBytes = target.length(),
                        done = true,
                        message = "下载完成",
                    )
                )
                return@flow
            } catch (e: Exception) {
                attempt++
                if (attempt >= 3) {
                    emit(
                        ModelDownloadState(
                            modelId = spec.id,
                            downloadedBytes = if (part.exists()) part.length() else 0L,
                            totalBytes = spec.sizeBytes,
                            error = e.message ?: "下载失败",
                        )
                    )
                    return@flow
                }
                emit(
                    ModelDownloadState(
                        modelId = spec.id,
                        downloadedBytes = if (part.exists()) part.length() else 0L,
                        totalBytes = spec.sizeBytes,
                        message = "第 $attempt 次失败，重试中…",
                    )
                )
            }
        }
    }.flowOn(Dispatchers.IO)

    /**
     * 下载模型归档并解压到 `modelsDir/<pack.id>/`。
     * 完成后用 [isPackReady] 判断所需文件是否齐全；`sha256` 为空时只做尺寸检查。
     */
    fun downloadPack(pack: ModelPack): Flow<ModelDownloadState> = flow {
        val total = pack.archive.sizeBytes
        var failure: String? = null
        download(pack.archive).collect { state ->
            when {
                state.error != null -> failure = state.error
                state.done -> Unit
                else -> emit(
                    state.copy(totalBytes = if (state.totalBytes > 0L) state.totalBytes else total)
                )
            }
        }
        if (failure != null) {
            emit(ModelDownloadState(pack.id, 0L, total, error = failure))
            return@flow
        }
        if (pack.archive.sha256.isNotBlank() && !verifyChecksum(pack.archive)) {
            emit(ModelDownloadState(pack.id, 0L, total, error = "SHA-256 校验失败"))
            return@flow
        }
        val dest = File(modelsDir, pack.id)
        runCatching { unpackArchive(fileFor(pack.archive), dest) }
            .onFailure { e ->
                emit(ModelDownloadState(pack.id, 0L, total, error = e.message ?: "解压失败"))
            }
            .onSuccess {
                if (isPackReady(pack)) {
                    emit(
                        ModelDownloadState(
                            modelId = pack.id,
                            downloadedBytes = total.coerceAtLeast(0L),
                            totalBytes = total,
                            done = true,
                            message = "模型已就绪",
                        )
                    )
                } else {
                    emit(
                        ModelDownloadState(
                            modelId = pack.id,
                            downloadedBytes = 0L,
                            totalBytes = total,
                            error = "解压后缺少必要文件：${pack.requiredFiles.joinToString()}",
                        )
                    )
                }
            }
    }.flowOn(Dispatchers.IO)

    /**
     * 首次启动时把 APK assets 内嵌的模型归档解压到 `modelsDir/<pack.id>/`。
     * 已就绪的 pack 跳过；失败会清理残留目录，下次启动可重试。
     */
    fun installBundledModels(): List<String> = synchronized(INSTALL_LOCK) {
        val installed = mutableListOf<String>()
        val bundled = context.assets.list("models")?.toSet().orEmpty()
        ModelCatalog.all.forEach { pack ->
            // 只处理确实内嵌了归档的模型；未内嵌的（如 Kokoro）交给按需下载，
            // 也不删除用户本地已有的目录。
            if (pack.archive.fileName !in bundled) return@forEach
            if (isPackReady(pack)) return@forEach
            val assetPath = "models/${pack.archive.fileName}"
            val dest = File(modelsDir, pack.id)
            val ok = runCatching {
                context.assets.open(assetPath).use { input ->
                    dest.deleteRecursively()
                    unpackArchive(input, dest)
                }
                isPackReady(pack)
            }.getOrDefault(false)
            if (ok) installed += pack.id else dest.deleteRecursively()
        }
        installed
    }

    /** 解压 tar.bz2 到目标目录，拒绝 `../` 等越界路径。 */
    private fun unpackArchive(archive: File, dest: File) {
        require(archive.isFile) { "模型归档不存在：${archive.name}" }
        archive.inputStream().buffered().use { unpackArchive(it, dest) }
    }

    private fun unpackArchive(input: InputStream, dest: File) {
        val root = dest.canonicalFile
        dest.mkdirs()
        BZip2CompressorInputStream(input.buffered()).use { compressed ->
            TarArchiveInputStream(compressed).use { tar ->
                while (true) {
                    val entry = tar.nextTarEntry ?: break
                    val target = File(root, entry.name).canonicalFile
                    require(target.toPath().startsWith(root.toPath())) {
                        "归档包含越界路径：${entry.name}"
                    }
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else if (entry.isFile) {
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { out -> tar.copyTo(out) }
                    }
                }
            }
        }
    }

    private suspend fun downloadOnce(
        spec: ModelSpec,
        part: File,
        onProgress: suspend (downloaded: Long, total: Long) -> Unit,
    ) {
        val existing = if (part.isFile) part.length() else 0L
        val connection = (URL(spec.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            if (existing > 0L) setRequestProperty("Range", "bytes=$existing-")
        }

        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            val append = code == HttpURLConnection.HTTP_PARTIAL
            val start = if (append) existing else 0L
            val contentLength = connection.contentLengthLong
            val total = if (spec.sizeBytes > 0L) spec.sizeBytes
            else if (contentLength > 0L) contentLength + start else -1L

            FileOutputStream(part, append).use { out ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var written = start
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        written += read
                        onProgress(written, total)
                    }
                    out.flush()
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/** 模型族：配置块不同但都走 sherpa-onnx 的 OfflineTts。 */
enum class ModelKind {
    VITS,
    KOKORO,
}

data class ModelPack(
    val id: String,
    val displayName: String,
    val sizeLabel: String,
    val kind: ModelKind,
    val archive: ModelSpec,
    val requiredFiles: List<String>,
)

/**
 * 模型目录约定。真实模型由部署时放入（或首次下载后解压到对应目录）。
 * 体积与许可结论见 docs/adr/0006 与 02-engine-selection.md。
 */
object ModelCatalog {

    const val KOKORO_DIR = "kokoro-int8-multi-lang-v1_1"
    const val CHAOWEN_DIR = "vits-piper-zh_CN-chaowen-medium"
    const val MELO_DIR = "vits-melo-tts-zh_en"

    /** 旧版本安装留下的默认模型目录；仅用于兼容已有音频缓存。 */
    const val LEGACY_DIR = "vits-piper-zh_CN-huayan-medium"

    private const val RELEASE_BASE =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models"

    val kokoro = ModelPack(
        id = KOKORO_DIR,
        displayName = "Kokoro 中英双语（int8，103 音色）",
        sizeLabel = "约 140 MB",
        kind = ModelKind.KOKORO,
        archive = ModelSpec(
            id = KOKORO_DIR,
            displayName = "Kokoro 中英双语 int8",
            fileName = "kokoro-int8-multi-lang-v1_1.tar.bz2",
            url = "$RELEASE_BASE/kokoro-int8-multi-lang-v1_1.tar.bz2",
            sha256 = "",
            sizeBytes = 0L,
            license = "Apache-2.0",
        ),
        requiredFiles = listOf(
            "model.onnx",
            "voices.bin",
            "tokens.txt",
            "espeak-ng-data",
            "lexicon-us-en.txt",
            "lexicon-zh.txt",
        ),
    )

    val chaowen = ModelPack(
        id = CHAOWEN_DIR,
        displayName = "Piper 中文男声（超文）",
        sizeLabel = "约 64 MB",
        kind = ModelKind.VITS,
        archive = ModelSpec(
            id = CHAOWEN_DIR,
            displayName = "Piper zh_CN-chaowen-medium",
            fileName = "vits-piper-zh_CN-chaowen-medium.tar.bz2",
            url = "$RELEASE_BASE/vits-piper-zh_CN-chaowen-medium.tar.bz2",
            sha256 = "",
            sizeBytes = 67_255_926L,
            license = "GPL-3.0（Piper1 运行时；voice 需单独核对）",
        ),
        requiredFiles = listOf("model.onnx", "tokens.txt", "lexicon.txt", "espeak-ng-data"),
    )

    val melo = ModelPack(
        id = MELO_DIR,
        displayName = "MeloTTS 中英女声",
        sizeLabel = "约 163 MB",
        kind = ModelKind.VITS,
        archive = ModelSpec(
            id = MELO_DIR,
            displayName = "MeloTTS zh_en",
            fileName = "vits-melo-tts-zh_en.tar.bz2",
            url = "$RELEASE_BASE/vits-melo-tts-zh_en.tar.bz2",
            sha256 = "",
            sizeBytes = 0L,
            license = "MIT",
        ),
        requiredFiles = listOf("model.onnx", "tokens.txt", "lexicon.txt", "dict"),
    )

    val all: List<ModelPack> = listOf(kokoro, chaowen, melo)

    fun byId(id: String?): ModelPack? = all.firstOrNull { it.id == id }

    fun dir(modelsDir: File, pack: ModelPack): File = File(modelsDir, pack.id)
}
