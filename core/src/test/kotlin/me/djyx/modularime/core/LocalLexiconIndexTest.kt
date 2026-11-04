package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class LocalLexiconIndexTest {
    @Test fun wholeCodeEvidenceDistinguishesCustomMappingsFromPrefixCompletions() {
        val custom=LocalLexiconIndex.Record("custom","会议专词","ni hao","zh",5)
        val index=LocalLexiconIndex(listOf(custom))
        for(raw in listOf("ni'hao","nihao","nh")){
            assertEquals(listOf(custom),index.suggest(raw,"zh",prefix=true))
            assertTrue(LocalLexiconIndex.matchesWholeCode(raw,custom.code))
        }
        for(raw in listOf("n","ni","niha")){
            assertEquals(listOf(custom),index.suggest(raw,"zh",prefix=true))
            assertFalse(LocalLexiconIndex.matchesWholeCode(raw,custom.code))
        }
        assertFalse(LocalLexiconIndex.matchesWholeCode("",custom.code))
    }
    @Test fun fullAndInitialQueriesKeepRealEntriesAndRanking() {
        val index = LocalLexiconIndex(listOf(
            LocalLexiconIndex.Record("a", "蓝心", "lan xin", "zh", 8),
            LocalLexiconIndex.Record("b", "兰心", "lan xin", "zh", 3),
            LocalLexiconIndex.Record("c", "没有读音", "", "zh", 100),
            LocalLexiconIndex.Record("d", "hello", "", "en", 7),
            LocalLexiconIndex.Record("e", "help", "help", "en", 9)
        ))
        assertEquals(listOf("a", "b"), index.suggest("lan'xin", "zh").map { it.id })
        assertEquals(listOf("a", "b"), index.suggest("lx", "zh").map { it.id })
        assertTrue(index.suggest("lan", "zh").isEmpty())
        assertEquals(listOf("e", "d"), index.suggest("hel", "en").map { it.id })
        assertTrue(index.suggest("没有读音", "zh").isEmpty())
    }
    @Test fun broadPrefixesMatchAnIndependentRankingOracleAtFiftyThousandEntries() {
        val random = Random(20261101)
        val rows = (0 until 50_000).map { index ->
            LocalLexiconIndex.Record("id_$index", "word_$index", "a${('a'..'z').random(random)}${index.toString().padStart(5, '0')}", "en", random.nextInt(10_000))
        }
        val index = LocalLexiconIndex(rows)
        for (query in listOf("a", "aa", "az", "ab0", "az499", "none")) {
            val expected = rows.filter { it.code.startsWith(query) }.sortedWith(compareByDescending<LocalLexiconIndex.Record> { it.frequency }.thenBy { it.word }.thenBy { it.id }).take(100)
            assertEquals(query, expected, index.suggest(query, "en", 100))
        }
    }
    @Test fun multipleAliasesNeverRepeatOneEntryAndLongFragmentsNeverBecomeCandidates() {
        val index = LocalLexiconIndex(listOf(
            LocalLexiconIndex.Record("a", "啊啊", "a a", "zh", 8),
            LocalLexiconIndex.Record("b", "长".repeat(101), "aa", "zh", 100)
        ))
        assertEquals(listOf("a"), index.suggest("a", "zh", 16, prefix = true).map { it.id })
        assertTrue(index.suggest(" ", "zh").isEmpty())
        assertTrue(index.suggest("a".repeat(2049), "zh").isEmpty())
    }
    @Test fun alternativeReadingsMatchBothFormsWithoutChangingOrDuplicatingTheSavedEntry() {
        val unresolved = LocalLexiconIndex.Record("pending", "重庆", "", "zh", 10)
        val index = LocalLexiconIndex(listOf(unresolved), mapOf("pending" to listOf("chong qing", "zhong qing")))
        for (query in listOf("chongqing", "zhongqing", "cq", "zq")) {
            assertEquals(query, listOf(unresolved), index.suggest(query, "zh"))
            assertEquals("", index.suggest(query, "zh").single().code)
        }
        assertEquals(listOf(unresolved), index.suggest("c", "zh", prefix = true))
        val confirmed = unresolved.copy(code = "chong qing")
        assertTrue(LocalLexiconIndex(listOf(confirmed), mapOf("pending" to listOf("zhong qing"))).suggest("zhongqing", "zh").isEmpty())
    }
}
