package me.djyx.modularime.core

import java.util.Locale

/** A deliberately small data reader for standalone Rime dictionaries, never a YAML interpreter. */
object ExternalLexiconParser {
    const val MAX_BYTES = 32 * 1024 * 1024
    const val MAX_ROWS = 200_000
    const val MAX_LINE_CHARS = 4096
    const val MAX_WORD_POINTS = 100
    const val MAX_CODE_CHARS = 200
    data class Entry(val word: String, val code: String, val frequency: Int)
    data class Parsed(val name: String?, val format: String, val entries: List<Entry>, val duplicateRows: Int)
    private val encoding = Regex("[A-Za-z0-9' -]{1,$MAX_CODE_CHARS}")
    private fun fail(line: Int, message: String): Nothing = throw IllegalArgumentException("第${line}行：$message")
    fun validateEntry(entry: Entry) {
        requireValidUnicode(entry.word); requireValidUnicode(entry.code)
        require(entry.word.isNotBlank() && entry.word.codePointCount(0, entry.word.length) <= MAX_WORD_POINTS && entry.word.none { it.isISOControl() }) { "词语须为1至100字且不含控制字符" }
        require(encoding.matches(entry.code)) { "编码须为1至200个拼音字母、数字、空格、单引号或连字符" }
        require(entry.frequency in 0..1_000_000_000) { "词频须为0至1000000000的整数" }
    }
    fun parse(text: String): Parsed {
        require(text.length <= MAX_BYTES && text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "外部词库最多32MiB" }
        requireValidUnicode(text)
        val rows = linkedMapOf<Pair<String, String>, Entry>()
        var duplicates = 0; var dataRows = 0; var number = 0; var headerLines = 0
        var yaml = false; var inHeader = false; var seenContent = false; var headerClosed = false
        var name: String? = null; var columns: List<String>? = null; var blockColumns = false; var imports = false
        for (original in text.lineSequence()) {
            number++
            val line = if (number == 1) original.removePrefix("\ufeff").trimEnd('\r') else original.trimEnd('\r')
            if (line.length > MAX_LINE_CHARS) fail(number, "行过长，最多4096字符")
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith('#')) continue
            if (!seenContent) {
                seenContent = true
                if (trimmed == "---") { yaml = true; inHeader = true; continue }
            }
            if (inHeader) {
                if (++headerLines > 256) fail(number, "Rime头部最多256个非空行")
                if (trimmed == "...") { inHeader = false; headerClosed = true; continue }
                if (trimmed == "---") fail(number, "不支持多个YAML文档")
                if (blockColumns && trimmed.startsWith("- ")) {
                    val value = scalar(trimmed.substring(2), number)
                    columns = columns.orEmpty() + value; continue
                }
                blockColumns = false
                if (imports && trimmed.startsWith('-')) fail(number, "词库依赖其他表，请导入包含完整词条的独立词库")
                if (trimmed.startsWith("import_tables:")) {
                    val value = trimmed.substringAfter(':').trim().substringBefore('#').trim()
                    if (value !in setOf("", "[]", "null", "~")) fail(number, "不支持导入其他表")
                    imports = value.isEmpty(); continue
                }
                if (line.firstOrNull()?.isWhitespace() == false) imports = false
                if (trimmed.startsWith("name:")) name = scalar(trimmed.substringAfter(':'), number).also { if (it.length > 120) fail(number, "词库名称过长") }
                if (trimmed.startsWith("columns:")) {
                    if (columns != null) fail(number, "columns重复")
                    val value = trimmed.substringAfter(':').trim().substringBefore('#').trim()
                    if (value.isEmpty()) { columns = emptyList(); blockColumns = true }
                    else {
                        if (!value.startsWith('[') || !value.endsWith(']')) fail(number, "columns须为text、code和可选weight列")
                        columns = value.substring(1, value.length - 1).split(',').map { scalar(it, number) }
                    }
                }
                // Other metadata is inert text; tags, anchors and scripts are never evaluated.
                continue
            }
            if (yaml && !headerClosed) fail(number, "缺少Rime头部结束标记")
            val fields = line.split('\t')
            if (!yaml && dataRows == 0 && fields.map { it.trim().lowercase(Locale.ROOT) } in listOf(listOf("text", "code", "weight"), listOf("word", "code", "frequency"))) continue
            val order = columns ?: listOf("text", "code", "weight")
            if (order.size !in 2..3 || order.toSet().size != order.size || "text" !in order || "code" !in order || order.any { it !in setOf("text", "code", "weight") })
                fail(number, "仅支持text、code和可选weight列")
            if (fields.size != order.size && !(yaml && columns == null && fields.size == 2)) fail(number, if (yaml) "词条列数与columns不一致" else "TSV每行须为词语、拼音、词频三列")
            if (++dataRows > MAX_ROWS) fail(number, "每个外部词库最多200000行")
            val word = fields[order.indexOf("text")].trim()
            val code = fields[order.indexOf("code")].trim().lowercase(Locale.ROOT)
            if (word.isBlank() || word.codePointCount(0, word.length) > MAX_WORD_POINTS || word.any { it.isISOControl() }) fail(number, "词语须为1至100字且不含控制字符")
            if (!encoding.matches(code)) fail(number, "编码须为1至200个拼音字母、数字、空格、单引号或连字符")
            val weightIndex = order.indexOf("weight")
            val frequency = if (weightIndex < 0 || weightIndex >= fields.size) 1 else fields[weightIndex].trim().toLongOrNull()?.takeIf { it in 0..1_000_000_000 }?.toInt()
                ?: fail(number, "词频须为0至1000000000的整数")
            val key = word to code
            val previous = rows[key]
            if (previous != null) { duplicates++; if (frequency > previous.frequency) rows[key] = Entry(word, code, frequency) }
            else rows[key] = Entry(word, code, frequency)
        }
        require(!inHeader) { "Rime头部没有以...结束" }
        require(rows.isNotEmpty()) { "文件中没有可导入的真实词条" }
        return Parsed(name, if (yaml) "rime" else "tsv", rows.values.toList(), duplicates)
    }
    private fun scalar(value: String, line: Int): String {
        val trimmed = value.trim()
        val result = if ((trimmed.startsWith('"') && trimmed.endsWith('"')) || (trimmed.startsWith('\'') && trimmed.endsWith('\''))) trimmed.substring(1, trimmed.length - 1)
            else trimmed.substringBefore('#').trim()
        if (result.any { it.isISOControl() } || result.length > MAX_LINE_CHARS) fail(line, "头部字段无效")
        return result
    }
    internal fun requireValidUnicode(value: String) {
        var index = 0
        while (index < value.length) {
            val char = value[index++]
            if (char.isHighSurrogate()) { require(index < value.length && value[index].isLowSurrogate()) { "词库包含无效Unicode字符" }; index++ }
            else require(!char.isLowSurrogate()) { "词库包含无效Unicode字符" }
        }
    }
}
