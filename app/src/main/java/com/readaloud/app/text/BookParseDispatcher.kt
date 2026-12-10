package com.readaloud.app.text

/** 按扩展名分发到对应解析器。 */
object BookParseDispatcher {

    val supportedExtensions: List<String> = listOf("txt", "epub")

    fun parse(fileName: String, bytes: ByteArray): ParsedBook {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "epub" -> EpubBookParser.parse(bytes, fileName)
            "txt", "" -> PlainTextBookParser.parse(bytes, fileName)
            else -> {
                // 未知扩展名：先按纯文本尝试，失败再抛明确错误
                PlainTextBookParser.parse(bytes, fileName)
            }
        }
    }
}
