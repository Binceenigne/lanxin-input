package me.djyx.modularime

import androidx.test.ext.junit.runners.AndroidJUnit4
import me.djyx.modularime.data.*
import me.djyx.modularime.core.VocabularyTerms
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VocabularyInventoryTest {
    @Test fun verifiedBaseExternalPersonalPhraseAndEnglishDictionariesAllExcludeKnownTerms() {
        val context=ResourceTestFixtures.isolatedContext("vocabulary-inventory")
        try {
            val prefs=AppPrefs(context);val inventory=VocabularyInventory(context,prefs)
            assertThrows(IllegalStateException::class.java){inventory.verifyReady()}
            ResourceTestFixtures.seedDictionaries(context);inventory.verifyReady()
            PersonalLexicon(prefs).addWords(listOf("独有个人术语"),"manual",true)
            PhraseStore(context).add("完整片段独有用词")
            ExternalLexiconStore(context).importText("去重测试.tsv","word\tcode\tfrequency\n外部独有术语\twai bu du you shu yu\t100")
            val result=inventory.novelKeys(listOf("中国","hello","Hello","独有个人术语","完整片段独有用词","外部独有术语","蓝心专用拓展测试甲"))
            assertEquals(setOf(VocabularyTerms.key("蓝心专用拓展测试甲")),result)
            assertEquals(setOf("蓝心专用拓展测试甲"),inventory.novelKeys(listOf("蓝心专用拓展测试甲","蓝心专用拓展测试甲")))
        }finally {ResourceTestFixtures.cleanup(context)}
    }
}
