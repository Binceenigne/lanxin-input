package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class ExternalLexiconParserTest {
    @Test fun standardRimeHeaderIsInertAndDuplicateRowsMergeByMaximumWeight() {
        val parsed = ExternalLexiconParser.parse("# Rime dictionary\n---\nname: 'project'\nversion: 1\nsort: by_weight\n...\n蓝心\tlan xin\t3\n蓝心\tlan xin\t7\n兰心\tlan xin\t2\n")
        assertEquals("rime", parsed.format); assertEquals("project", parsed.name)
        assertEquals(1, parsed.duplicateRows); assertEquals(2, parsed.entries.size)
        assertEquals(7, parsed.entries.first().frequency)
    }
    @Test fun explicitlyReorderedAndTwoColumnRimeDataAreSupported() {
        val reordered = ExternalLexiconParser.parse("---\ncolumns: [code, text, weight]\n...\nlan xin\t蓝心\t0")
        assertEquals(ExternalLexiconParser.Entry("蓝心", "lan xin", 0), reordered.entries.single())
        val block = ExternalLexiconParser.parse("---\ncolumns:\n  - text\n  - code\n...\n蓝心\tlan xin")
        assertEquals(1, block.entries.single().frequency)
        assertEquals(1, ExternalLexiconParser.parse("---\nname: a\n...\n蓝心\tlan xin").entries.single().frequency)
    }
    @Test fun threeColumnTsvSupportsBomCrLfAndAnOptionalRealHeader() {
        val result = ExternalLexiconParser.parse("\ufefftext\tcode\tweight\r\n蓝心\tlan xin\t5\r\n")
        assertEquals("tsv", result.format); assertEquals("蓝心", result.entries.single().word)
    }
    @Test fun partialInvalidImportsAndExternalDependenciesFailAsOneBatch() {
        val invalid = listOf(
            "蓝心\tlan xin\t5\n坏行",
            "蓝心\tlan xin\t-1",
            "蓝心\tlan xin\t99999999999999",
            "蓝心\tlan xin\t5.5",
            "蓝心\tlan/xin\t5",
            "---\nname: missing_end\n蓝心\tlan xin\t5",
            "---\nimport_tables:\n - other\n...\n蓝心\tlan xin\t5",
            "---\ncolumns: [text, text, weight]\n...\n蓝心\tlan xin\t5",
            "---\ncolumns: [text, code, comment]\n...\n蓝心\tlan xin\t5",
            "蓝心\tlan xin",
            "\ud800\tlan\t1",
            "蓝".repeat(101) + "\tlan\t1",
            "蓝\t" + "a".repeat(201) + "\t1",
            "#" + "x".repeat(4096)
        )
        invalid.forEach { text -> assertThrows(text.take(80), IllegalArgumentException::class.java) { ExternalLexiconParser.parse(text) } }
    }
    @Test fun declaredLimitsApplyToRawRowsBeforeDeduplication() {
        val repeated = "蓝心\tlan xin\t1\n".repeat(ExternalLexiconParser.MAX_ROWS + 1)
        assertThrows(IllegalArgumentException::class.java) { ExternalLexiconParser.parse(repeated) }
        assertThrows(IllegalArgumentException::class.java) { ExternalLexiconParser.parse(" ".repeat(ExternalLexiconParser.MAX_BYTES + 1)) }
    }
}
