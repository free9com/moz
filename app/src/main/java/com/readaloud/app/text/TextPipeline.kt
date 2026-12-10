package com.readaloud.app.text

/**
 * 引擎无关的文本处理纯函数 —— `assets/text_pipeline.py` 的 Kotlin 逐函数移植。
 *
 * 保持以下不变量，否则端侧与 PC 端（CosyVoice2）产物无法互相对齐：
 * 1. 段落是**最小朗读单位**，manifest 精确到段落（ADR-0004）。
 * 2. `charStart` / `charEnd` 是**全书连续字符偏移**，切分与聚合不改动原文顺序。
 * 3. manifest 的 `start` / `duration` 单位为秒、保留 3 位小数。
 *
 * 说明：Python 的 str 索引按 Unicode 码点计数，这里按 UTF-16 code unit 计数。
 * 中文小说正文几乎全部落在 BMP（每个汉字 1 个 code unit），两者一致；
 * 若正文含补充平面字符（如部分生僻字/emoji），偏移会与 PC 端不同。见 README「已知限制」。
 */
object TextPipeline {

    const val MAX_SEGMENT_CHARS: Int = 180

    /** 单个段落落库前的字符上限，避免 Room CursorWindow 读不出行（约 2MB 限制）。 */
    const val MAX_PARAGRAPH_CHARS: Int = 50_000

    /** 句末标点，与 Python 版 `(?<=[。！？!?；;])` 保持一致。 */
    private val SENTENCE_END = charArrayOf('。', '！', '？', '!', '?', '；', ';')

    /**
     * 段落边界：空行，或「换行 + 段首缩进」。
     *
     * 中文小说 TXT 常以段首全角缩进、段间单换行排版（段间无空行）；
     * 只认空行会把整章切成一段，阅读页便无法单段选定。
     * 显式列出空白字符而非用 \s，确保与 Python 快照的口径一致。
     */
    private val PARAGRAPH_BREAK = Regex("\n[ \\t\\r]*\n|\n(?=[　\\t]| {2,})")

    data class Paragraph(
        val text: String,
        val charStart: Int,
        val charEnd: Int,
    )

    /** 一个合成片段：≤180 字的文本 + 它覆盖的段落 id（已去重）。 */
    data class Piece(
        val text: String,
        val paragraphIds: List<String>,
    )

    /** manifest 条目，严格三字段。 */
    data class ManifestEntry(
        val paragraphId: String,
        val start: Double,
        val duration: Double,
    )

    /**
     * 按空行或段首缩进行切分段落，并记录全书连续字符偏移。对应 Python `split_paragraphs`。
     */
    fun splitParagraphs(
        text: String,
        baseOffset: Int = 0,
        maxChars: Int = MAX_PARAGRAPH_CHARS,
    ): List<Paragraph> {
        require(maxChars > 0) { "maxChars 必须为正数" }
        val result = ArrayList<Paragraph>()
        var pos = 0
        for (match in PARAGRAPH_BREAK.findAll(text)) {
            appendParagraph(result, text.substring(pos, match.range.first), baseOffset + pos, maxChars)
            pos = match.range.last + 1
        }
        appendParagraph(result, text.substring(pos), baseOffset + pos, maxChars)
        return result
    }

    private fun appendParagraph(
        result: MutableList<Paragraph>,
        block: String,
        blockStart: Int,
        maxChars: Int,
    ) {
        if (block.isBlank()) return
        val lead = block.indexOfFirst { !it.isWhitespace() }
        val last = block.indexOfLast { !it.isWhitespace() }
        val content = block.substring(lead, last + 1)
        val contentStart = blockStart + lead
        var offset = 0
        while (offset < content.length) {
            val end = minOf(offset + maxChars, content.length)
            result.add(Paragraph(content.substring(offset, end), contentStart + offset, contentStart + end))
            offset = end
        }
    }

    /**
     * 按发音词典替换文本，长 surface 优先替换，避免短词先吃掉长词。
     * 对应 Python `apply_pronunciations`。
     */
    fun applyPronunciations(text: String, dictionary: Map<String, String>): String {
        if (dictionary.isEmpty()) return text
        var out = text
        val ordered = dictionary.entries.sortedByDescending { it.key.length }
        for ((surface, reading) in ordered) {
            if (surface.isNotEmpty()) {
                out = out.replace(surface, reading)
            }
        }
        return out
    }

    /**
     * 按句末标点切句并聚合成 ≤ limit 字的片段；超长单句做硬切（PC 端缺失这一步）。
     * 对应 Python `split_for_synthesis`。
     */
    fun splitForSynthesis(text: String, limit: Int = MAX_SEGMENT_CHARS): List<String> {
        if (text.length <= limit) return listOf(text)

        val sentences = sentenceSplit(text)
        val pieces = ArrayList<String>()
        val current = ArrayList<String>()
        var length = 0

        for (sentence in sentences) {
            if (sentence.isEmpty()) continue
            if (sentence.length > limit) {
                if (current.isNotEmpty()) {
                    pieces.add(current.joinToString(""))
                    current.clear()
                    length = 0
                }
                pieces.addAll(hardSplit(sentence, limit))
                continue
            }
            if (length + sentence.length > limit && current.isNotEmpty()) {
                pieces.add(current.joinToString(""))
                current.clear()
                length = 0
            }
            current.add(sentence)
            length += sentence.length
        }
        if (current.isNotEmpty()) pieces.add(current.joinToString(""))
        return pieces
    }

    /** 等价于 Python `re.split(r'(?<=[...])', text)`：在每个句末标点后切开，标点归前句。 */
    private fun sentenceSplit(text: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (ch in text) {
            sb.append(ch)
            if (SENTENCE_END.contains(ch)) {
                out.add(sb.toString())
                sb.clear()
            }
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }

    /** 无句末标点的超长句按字符硬切，保证不丢字。 */
    fun hardSplit(sentence: String, limit: Int = MAX_SEGMENT_CHARS): List<String> {
        if (limit <= 0) throw IllegalArgumentException("limit 必须为正数")
        val out = ArrayList<String>()
        var i = 0
        while (i < sentence.length) {
            val end = minOf(i + limit, sentence.length)
            out.add(sentence.substring(i, end))
            i = end
        }
        return out
    }

    /**
     * 把有序的 (paragraphId, 原文) 聚合成合成片段。
     * 对应 Python `group_into_pieces`（已修复：片段内 paragraphId 去重）。
     */
    fun groupIntoPieces(
        paragraphs: List<Pair<String, String>>,
        dictionary: Map<String, String> = emptyMap(),
        limit: Int = MAX_SEGMENT_CHARS,
    ): List<Piece> {
        val pieces = ArrayList<Piece>()
        val current = StringBuilder()
        val currentIds = ArrayList<String>()

        for ((paragraphId, rawText) in paragraphs) {
            val text = applyPronunciations(rawText, dictionary)
            for (part in splitForSynthesis(text, limit)) {
                if (current.isNotEmpty() && current.length + part.length > limit) {
                    pieces.add(Piece(current.toString(), currentIds.toList()))
                    current.setLength(0)
                    currentIds.clear()
                }
                current.append(part)
                if (paragraphId !in currentIds) currentIds.add(paragraphId)
            }
        }
        if (current.isNotEmpty()) pieces.add(Piece(current.toString(), currentIds.toList()))
        return pieces
    }

    /**
     * 按各片段实测时长生成段落级 manifest。
     * 对应 Python `build_manifest`（已修复：按 paragraphId 归并，start 取首次出现、duration 求和）。
     *
     * @param durations 第 i 个片段的实测时长（秒），长度必须与 pieces 一致。
     */
    fun buildManifest(pieces: List<Piece>, durations: List<Double>): List<ManifestEntry> {
        require(pieces.size == durations.size) { "pieces 与 durations 数量不一致" }

        val order = ArrayList<String>()
        val merged = LinkedHashMap<String, DoubleArray>() // [start, duration]
        var elapsed = 0.0

        for (i in pieces.indices) {
            val piece = pieces[i]
            require(piece.paragraphIds.isNotEmpty()) { "片段不含任何段落 id" }
            val perParagraph = durations[i] / piece.paragraphIds.size
            for (paragraphId in piece.paragraphIds) {
                val acc = merged[paragraphId]
                if (acc == null) {
                    order.add(paragraphId)
                    merged[paragraphId] = doubleArrayOf(elapsed, 0.0)
                }
                merged.getValue(paragraphId)[1] += perParagraph
                elapsed += perParagraph
            }
        }

        return order.map { id ->
            val acc = merged.getValue(id)
            ManifestEntry(
                paragraphId = id,
                start = roundTo3(acc[0]),
                duration = roundTo3(acc[1]),
            )
        }
    }

    /** 秒保留 3 位小数。用 HALF_EVEN 与 PC 端 Python `round(x, 3)` 的舍入一致。 */
    fun roundTo3(value: Double): Double =
        java.math.BigDecimal.valueOf(value)
            .setScale(3, java.math.RoundingMode.HALF_EVEN)
            .toDouble()
}
