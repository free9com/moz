package com.readaloud.app.text

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1 判据：端侧文本管线与 PC 端（assets/text_pipeline.py）逐段一致。
 *
 * golden 由 tools/verify/generate_golden.py 用 PC 端权威实现生成，
 * 覆盖段落 offsets、合成片段（含 paragraph_id 去重）、片段时长、manifest（含按 id 归并）。
 */
class TextPipelineTest {

    private val gson = Gson()

    data class GoldenParagraph(
        val index: Int,
        val text: String,
        @SerializedName("char_start") val charStart: Int,
        @SerializedName("char_end") val charEnd: Int,
    )

    data class GoldenPiece(
        val text: String,
        @SerializedName("paragraph_ids") val paragraphIds: List<String>,
    )

    data class GoldenManifest(
        @SerializedName("paragraph_id") val paragraphId: String,
        val start: Double,
        val duration: Double,
    )

    data class Golden(
        val fixture: String,
        val dictionary: Map<String, String>,
        val paragraphs: List<GoldenParagraph>,
        val pieces: List<GoldenPiece>,
        val durations: List<Double>,
        val manifest: List<GoldenManifest>,
    )

    private fun resource(path: String): String =
        javaClass.getResourceAsStream(path)!!.use { it.readBytes().toString(Charsets.UTF_8) }

    private fun golden(name: String): Golden =
        gson.fromJson(resource("/golden/$name.json"), Golden::class.java)

    private fun verifyParity(name: String) {
        val fixture = resource("/fixtures/$name")
        val expected = golden(name)

        val paragraphs = TextPipeline.splitParagraphs(fixture, 0)
        assertEquals("段落数", expected.paragraphs.size, paragraphs.size)
        expected.paragraphs.forEachIndexed { i, exp ->
            assertEquals("段落[$i].text", exp.text, paragraphs[i].text)
            assertEquals("段落[$i].charStart", exp.charStart, paragraphs[i].charStart)
            assertEquals("段落[$i].charEnd", exp.charEnd, paragraphs[i].charEnd)
        }

        val pairs = paragraphs.mapIndexed { i, p -> "p$i" to p.text }
        val pieces = TextPipeline.groupIntoPieces(pairs, expected.dictionary)
        assertEquals("片段数", expected.pieces.size, pieces.size)
        expected.pieces.forEachIndexed { i, exp ->
            assertEquals("片段[$i].text", exp.text, pieces[i].text)
            assertEquals("片段[$i].paragraphIds", exp.paragraphIds, pieces[i].paragraphIds)
        }

        assertEquals("durations 数量", expected.durations.size, pieces.size)
        val manifest = TextPipeline.buildManifest(pieces, expected.durations)
        assertEquals("manifest 条数", expected.manifest.size, manifest.size)
        expected.manifest.forEachIndexed { i, exp ->
            assertEquals("manifest[$i].paragraphId", exp.paragraphId, manifest[i].paragraphId)
            assertEquals("manifest[$i].start", exp.start, manifest[i].start, 1e-9)
            assertEquals("manifest[$i].duration", exp.duration, manifest[i].duration, 1e-9)
        }

        // 修复项：同一 paragraph_id 在 manifest 中不得重复
        assertEquals(
            "manifest 存在重复 paragraph_id",
            manifest.size,
            manifest.map { it.paragraphId }.distinct().size,
        )
    }

    @Test
    fun matchesGoldenBasic() = verifyParity("sample_basic.txt")

    @Test
    fun matchesGoldenLongSentence() = verifyParity("sample_long_sentence.txt")

    @Test
    fun matchesGoldenDictionary() = verifyParity("sample_dict.txt")

    @Test
    fun hardSplitKeepsAllCharacters() {
        val text = "甲".repeat(500)
        val pieces = TextPipeline.splitForSynthesis(text)
        assertTrue(pieces.isNotEmpty())
        assertTrue(pieces.all { it.length <= TextPipeline.MAX_SEGMENT_CHARS })
        assertEquals(text, pieces.joinToString(""))
    }

    @Test
    fun longParagraphMergesToSingleManifestEntry() {
        val text = "乙".repeat(400)
        val pieces = TextPipeline.groupIntoPieces(listOf("p-0" to text), emptyMap())
        assertTrue("超长段落应拆成多个片段", pieces.size >= 2)

        val durations = pieces.map { 2.0 }
        val manifest = TextPipeline.buildManifest(pieces, durations)
        assertEquals(1, manifest.size)
        assertEquals("p-0", manifest[0].paragraphId)
        assertEquals(0.0, manifest[0].start, 1e-9)
        assertEquals(2.0 * pieces.size, manifest[0].duration, 1e-9)
    }

    @Test
    fun dictionaryLongestSurfaceWins() {
        val dictionary = mapOf("重楼" to "CHONGLOU", "重楼阁" to "CHONGLOUGE")
        val result = TextPipeline.applyPronunciations("重楼阁前", dictionary)
        assertEquals("CHONGLOUGE前", result)
    }

    @Test
    fun pronunciationTraceIsReviewable() {
        val dictionary = mapOf("李璘" to "李林")
        val trace = PronunciationDictionary.trace("李璘来了，李璘走了。", dictionary)
        assertEquals("李林来了，李林走了。", trace.result)
        assertEquals(1, trace.steps.size)
        assertEquals(2, trace.steps[0].replacedCount)
    }

    @Test
    fun splitParagraphsCapsOversizedBlocks() {
        val text = "甲".repeat(20)
        val paragraphs = TextPipeline.splitParagraphs(text, 100, 8)

        assertEquals(3, paragraphs.size)
        assertEquals(100, paragraphs[0].charStart)
        assertEquals(108, paragraphs[0].charEnd)
        assertEquals(108, paragraphs[1].charStart)
        assertEquals(116, paragraphs[1].charEnd)
        assertEquals(116, paragraphs[2].charStart)
        assertEquals(120, paragraphs[2].charEnd)
        assertEquals(text, paragraphs.joinToString("") { it.text })
    }

    @Test
    fun singleNewlineIndentedParagraphsAreSplit() {
        // 中文小说常见排版：段首全角缩进、段间单换行、无空行（截图中的「大唐辟珠记」即此类）。
        // 期望每段独立成段，否则阅读页整章只有一段，无法单段选定。
        val text = "　　万寿公主将随身钗环全部交于韦训。\n" +
            "　　公主本以为自己主意不错，谁知才开头就碰了壁。\n" +
            "　　十三郎好心提醒她：得把首饰熔化成金饼。"

        val paragraphs = TextPipeline.splitParagraphs(text)

        assertEquals(3, paragraphs.size)
    }

    @Test
    fun fixturesAreBmpOnly() {
        listOf(
            "sample_basic.txt",
            "sample_long_sentence.txt",
            "sample_dict.txt",
        ).forEach { name ->
            val text = resource("/fixtures/$name")
            assertTrue(
                "$name 含补充平面字符（UTF-16 偏移会与 Python 码点偏移不一致）",
                text.codePoints().allMatch { codePoint -> codePoint <= 0xFFFF },
            )
        }
    }
}
