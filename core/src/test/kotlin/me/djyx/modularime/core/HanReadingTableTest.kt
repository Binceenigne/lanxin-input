package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class HanReadingTableTest {
    private val table = HanReadingTable(mapOf("蓝" to listOf("lan2"), "心" to listOf("xīn"), "重" to listOf("chong2", "zhong4"), "庆" to listOf("qing4"), "女" to listOf("nǚ"), "略" to listOf("lüè"), "𠮷" to listOf("ji2")))
    @Test fun uniqueReadingsAreGeneratedOnlyFromEvidence() {
        assertEquals("lan xin", table.resolve("蓝心").code)
        assertEquals("nv lve", table.resolve("女略").code)
        assertEquals("ji", table.resolve("𠮷").code)
        assertNull(table.resolve("未知").code)
        assertEquals(listOf("未", "知"), table.resolve("未知").unknown)
        assertNull(table.resolve("蓝x").code)
    }
    @Test fun polyphonesNeedAUniqueConfirmedSpellingAndKeepHardBoundaries() {
        assertNull(table.resolve("重庆").code)
        assertEquals(listOf("重"), table.resolve("重庆").ambiguous)
        assertEquals("chong qing", table.resolve("重庆", "chongqing").code)
        assertEquals("chong qing", table.resolve("重庆", "cq").code)
        assertEquals("zhong qing", table.resolve("重庆", "zhong'q").code)
        assertNull(table.resolve("重庆", "c'hongqing").code)
        assertNull(table.resolve("重庆", "wrong").code)
    }
    @Test fun indistinguishableInitialsStayUnresolved() {
        val ambiguous = HanReadingTable(mapOf("行" to listOf("hang", "heng", "xing"), "心" to listOf("xin")))
        assertNull(ambiguous.resolve("行心", "hx").code)
        assertEquals("hang xin", ambiguous.resolve("行心", "hangx").code)
        assertNull(table.resolve("蓝".repeat(101)).code)
    }
    @Test fun tableParserRejectsMalformedAndDuplicateRows() {
        assertEquals("lan xin", HanReadingTable.parse("蓝\tlan\n心\txin\n").resolve("蓝心").code)
        assertThrows(IllegalArgumentException::class.java) { HanReadingTable.parse("蓝\tlan\n蓝\tlan\n") }
        assertThrows(IllegalArgumentException::class.java) { HanReadingTable.parse("蓝\tlan\textra") }
    }
    @Test fun boundedIndexCombinationsKeepAllLicensedReadingsWithoutDeclaringOne() {
        assertEquals(listOf("chong qing", "zhong qing"), table.indexCodes("重庆"))
        assertNull(table.resolve("重庆").code)
        assertTrue(table.indexCodes("重".repeat(4)).isEmpty()) // 16 combinations exceed the default eight.
        assertTrue(table.indexCodes("蓝".repeat(13)).isEmpty())
        assertTrue(table.indexCodes("未知").isEmpty())
    }
}
