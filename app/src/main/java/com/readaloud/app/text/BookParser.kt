package com.readaloud.app.text

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** 解析产物：章节正文已经是「规范化后的全文」的切片，charStart/charEnd 是全书连续偏移。 */
data class ParsedChapter(
    val seq: Int,
    val title: String?,
    val text: String,
    val charStart: Int,
    val charEnd: Int,
)

data class ParsedBook(
    val title: String,
    val author: String?,
    val format: String,
    val totalChars: Int,
    val chapters: List<ParsedChapter>,
)

/**
 * 纯文本（TXT）解析：识别中文章节标题 → 切成章 → 记录全书连续字符偏移。
 *
 * 章节标题识别是启发式规则（`第X章/回/节/卷/篇`、`Chapter N`、`序章`、`尾声`），
 * 与 PC 端 `server/parsers/` 的口径保持一致：没有命中任何标题时整本书当一章。
 */
object PlainTextBookParser {

    private const val MAX_HEADING_TAIL = 40
    private val NUMERALS = "0123456789零一二三四五六七八九十百千两"
    private val CHAPTER_MARKERS = "章回节卷篇"
    private val LITERAL_HEADINGS = listOf("序章", "楔子", "尾声", "后记")

    private data class HeadingMatch(val start: Int, val end: Int)

    /** 线性扫描行首标题，避免在大文本上跑整本正则。范围与原正则保持一致。 */
    private fun findHeadings(text: String): List<HeadingMatch> {
        val result = ArrayList<HeadingMatch>()
        var lineStart = 0
        while (lineStart <= text.length) {
            val newline = text.indexOf('\n', lineStart)
            val lineEnd = if (newline < 0) text.length else newline
            var start = lineStart
            while (start < lineEnd && (text[start] == ' ' || text[start] == '\t')) start++
            var end = lineEnd
            while (end > start && (text[end - 1] == ' ' || text[end - 1] == '\t')) end--
            if (isHeading(text, start, end)) result.add(HeadingMatch(start, end))
            if (newline < 0) break
            lineStart = newline + 1
        }
        return result
    }

    private fun isHeading(text: String, start: Int, end: Int): Boolean {
        if (start >= end) return false
        if (text[start] == '第') {
            var i = start + 1
            while (i < end && text[i] in NUMERALS) i++
            if (i > start + 1 && i < end && text[i] in CHAPTER_MARKERS) {
                return end - (i + 1) <= MAX_HEADING_TAIL
            }
        }
        if (end - start >= 7 && text.startsWith("Chapter", start)) {
            var i = start + 7
            while (i < end && (text[i] == ' ' || text[i] == '\t')) i++
            if (i > start + 7) {
                val digitsStart = i
                while (i < end && text[i] in '0'..'9') i++
                if (i > digitsStart && end - i <= MAX_HEADING_TAIL) return true
            }
        }
        for (prefix in LITERAL_HEADINGS) {
            if (end - start >= prefix.length &&
                text.startsWith(prefix, start) &&
                end - (start + prefix.length) <= MAX_HEADING_TAIL
            ) return true
        }
        return false
    }

    fun parse(bytes: ByteArray, fileName: String): ParsedBook {
        val title = fileName.substringBeforeLast('.').ifBlank { "未命名" }
        return parseText(decode(bytes), title, null, "txt")
    }

    fun parseText(fullText: String, title: String, author: String?, format: String): ParsedBook {
        var text = if (fullText.startsWith("\uFEFF")) fullText.substring(1) else fullText
        if (text.indexOf('\r') >= 0) {
            text = text.replace("\r\n", "\n").replace('\r', '\n')
        }

        val matches = findHeadings(text)
        if (matches.isEmpty()) {
            val chapter = ParsedChapter(0, title, text, 0, text.length)
            return ParsedBook(title, author, format, text.length, listOf(chapter))
        }

        val chapters = ArrayList<ParsedChapter>()
        var seq = 0

        // 第一个标题之前的内容作为「前言」保留，避免丢字。
        val firstHeadingStart = matches.first().start
        if (firstHeadingStart > 0) {
            val preface = text.substring(0, firstHeadingStart)
            if (preface.isNotBlank()) {
                chapters.add(ParsedChapter(seq++, "前言", preface, 0, firstHeadingStart))
            }
        }

        for (i in matches.indices) {
            val heading = matches[i]
            val headingLineEnd = heading.end
            var bodyStart = headingLineEnd
            if (bodyStart < text.length && text[bodyStart] == '\n') bodyStart++

            val bodyEnd = if (i + 1 < matches.size) matches[i + 1].start else text.length
            if (bodyStart > bodyEnd) bodyStart = bodyEnd

            chapters.add(
                ParsedChapter(
                    seq = seq++,
                    title = text.substring(heading.start, heading.end).trim().ifBlank { null },
                    text = text.substring(bodyStart, bodyEnd),
                    charStart = bodyStart,
                    charEnd = bodyEnd,
                )
            )
        }

        return ParsedBook(title, author, format, text.length, chapters)
    }

    /** UTF-8 优先，失败回退 GB18030（中文 txt 常见编码）。 */
    fun decode(bytes: ByteArray): String {
        decodeOrNull(bytes, Charsets.UTF_8)?.let { return it }
        return String(bytes, Charset.forName("GB18030"))
    }

    private fun decodeOrNull(bytes: ByteArray, charset: Charset): String? = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: CharacterCodingException) {
        null
    }
}
