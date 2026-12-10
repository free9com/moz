package com.readaloud.app.text

import java.io.File
import java.net.URLDecoder
import java.util.zip.ZipFile

/**
 * EPUB 解析（最小可用版）：container.xml → OPF → 按 spine 顺序抽取 XHTML 正文 → 去标签。
 *
 * 之后复用 [PlainTextBookParser.parseText] 的章节识别逻辑。
 * 局限：只处理 XHTML/HTML 正文，不解析 CSS、脚注、图片；加密（DRM）EPUB 会直接失败。
 */
object EpubBookParser {

    private val ITEM_TAG = Regex("<item\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val ITEMREF_TAG = Regex("<itemref\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val DC_TITLE = Regex("<dc:title[^>]*>(.*?)</dc:title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val DC_CREATOR = Regex("<dc:creator[^>]*>(.*?)</dc:creator>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    fun parse(bytes: ByteArray, fileName: String): ParsedBook {
        val fallbackTitle = fileName.substringBeforeLast('.').ifBlank { "未命名" }
        val tmp = File.createTempFile("readaloud_epub_", ".epub")
        try {
            tmp.writeBytes(bytes)
            ZipFile(tmp).use { zip ->
                val container = readEntry(zip, "META-INF/container.xml")
                    ?: throw IllegalStateException("EPUB 缺少 META-INF/container.xml")
                val rawOpfPath = attr(container, "full-path")
                    ?: throw IllegalStateException("EPUB container.xml 中找不到 OPF 路径")
                val opfPath = resolve("", rawOpfPath)
                val opf = readEntry(zip, opfPath)
                    ?: throw IllegalStateException("EPUB 缺少 OPF：$opfPath")
                val opfDir = opfPath.substringBeforeLast('/', "")

                val title = DC_TITLE.find(opf)?.groupValues?.get(1)
                    ?.let { HtmlTextExtractor.extractInline(it) }?.trim()
                    ?.ifBlank { null } ?: fallbackTitle
                val author = DC_CREATOR.find(opf)?.groupValues?.get(1)
                    ?.let { HtmlTextExtractor.extractInline(it) }?.trim()
                    ?.ifBlank { null }

                val idToHref = LinkedHashMap<String, String>()
                for (tag in ITEM_TAG.findAll(opf)) {
                    val id = attr(tag.value, "id") ?: continue
                    val href = attr(tag.value, "href") ?: continue
                    idToHref[id] = href
                }

                val spineHrefs = ITEMREF_TAG.findAll(opf)
                    .mapNotNull { attr(it.value, "idref") }
                    .mapNotNull { idToHref[it] }
                    .toList()

                val body = StringBuilder()
                for (href in spineHrefs) {
                    val name = resolve(opfDir, href)
                    val html = readEntry(zip, name) ?: continue
                    body.append(HtmlTextExtractor.extract(html)).append("\n\n")
                }

                val fullText = body.toString().trim()
                if (fullText.isEmpty()) throw IllegalStateException("EPUB 中未抽取到正文")

                return PlainTextBookParser.parseText(fullText, title, author, "epub")
            }
        } finally {
            tmp.delete()
        }
    }

    private fun readEntry(zip: ZipFile, name: String): String? {
        val entry = zip.getEntry(name)
            ?: zip.getEntry(name.replace("%20", " "))
            ?: return null
        return zip.getInputStream(entry).use { PlainTextBookParser.decode(it.readBytes()) }
    }

    private fun attr(tag: String, name: String): String? {
        val doubleQuoted = Regex("\\b$name\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE)
            .find(tag)?.groupValues?.get(1)
        if (doubleQuoted != null) return doubleQuoted
        return Regex("\\b$name\\s*=\\s*'([^']*)'", RegexOption.IGNORE_CASE)
            .find(tag)?.groupValues?.get(1)
    }

    /** 把 OPF 目录 + 相对 href 规范化成 zip 内的条目名（处理 ./ ../ 与 URL 编码）。 */
    private fun resolve(baseDir: String, href: String): String {
        val raw = URLDecoder.decode(href.substringBefore('#'), "UTF-8")
        val parts = ArrayList<String>()
        if (baseDir.isNotBlank()) parts.addAll(baseDir.split('/'))
        parts.addAll(raw.split('/'))
        val stack = ArrayDeque<String>()
        for (part in parts) {
            when (part) {
                "", "." -> Unit
                ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(part)
            }
        }
        return stack.joinToString("/")
    }
}

/** 轻量 HTML → 纯文本。只做阅读所需的最小处理，不追求完整 HTML 语义。 */
object HtmlTextExtractor {

    private val SCRIPT = Regex("(?is)<script\\b[^>]*>.*?</script>")
    private val STYLE = Regex("(?is)<style\\b[^>]*>.*?</style>")
    private val COMMENT = Regex("(?s)<!--.*?-->")
    private val BLOCK_BREAK = Regex("(?i)</(p|div|h[1-6]|li|tr|blockquote|section|article|br)\\s*>|<br\\s*/?>")
    private val TAG = Regex("<[^>]+>")
    private val MULTI_NEWLINE = Regex("\n{3,}")
    private val SPACES = Regex("[\\t\\x0B\\f ]{2,}")

    fun extract(html: String): String {
        var text = html
        text = SCRIPT.replace(text, "")
        text = STYLE.replace(text, "")
        text = COMMENT.replace(text, "")
        text = BLOCK_BREAK.replace(text, "\n")
        text = TAG.replace(text, "")
        text = decodeEntities(text)
        text = text.replace('\u00A0', ' ')
        text = SPACES.replace(text, " ")
        text = text.lines().joinToString("\n") { it.trim() }
        text = text.replace(Regex("\n[ \\t]+"), "\n")
        text = MULTI_NEWLINE.replace(text, "\n\n")
        return text.trim()
    }

    fun extractInline(html: String): String = decodeEntities(TAG.replace(html, "")).trim()

    private fun decodeEntities(input: String): String {
        var text = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
        text = Regex("&#x([0-9a-fA-F]+);").replace(text) {
            val code = it.groupValues[1].toIntOrNull(16)
            if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else it.value
        }
        text = Regex("&#(\\d+);").replace(text) {
            val code = it.groupValues[1].toIntOrNull()
            if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else it.value
        }
        return text
    }
}
