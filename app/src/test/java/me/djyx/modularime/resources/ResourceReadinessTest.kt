package me.djyx.modularime.resources

import org.junit.Assert.*
import org.junit.Test

class ResourceReadinessTest {
    private val installed=ResourceReadiness(true,false,false,true,true,true,
        mapOf("zh-Hans" to true,"en-US" to true),1000,1000)

    @Test fun coldStartWithAllFileBytesStillWaitsForLocalVerification() {
        val cold=installed.copy(localChecked=false,checking=true,rime=false,grammar=false,speech=false,ink=emptyMap())
        assertEquals(100,cold.downloadPercent)
        assertEquals("checking",cold.progressStage)
        assertEquals(-1,cold.percent)
        assertTrue(cold.indeterminate)
        assertFalse(cold.allRequired)
        assertEquals(100,installed.percent)
        assertTrue(installed.allRequired)
    }

    @Test fun warmRecheckCannotPublishStaleReadyFlagsAsACompletedCheck() {
        val rechecking=installed.copy(checking=true)
        assertFalse(rechecking.allRequired)
        assertEquals("checking",rechecking.progressStage)
        assertEquals(-1,rechecking.percent)
        // The result must belong to the newly completed check, including failures.
        val failed=rechecking.copy(checking=false,grammar=false)
        assertFalse(failed.allRequired)
        assertEquals("preparing",failed.progressStage)
        assertEquals(-1,failed.percent)
    }

    @Test fun lastHandwritingCheckMustFinishEvenWhenCachedModelsWereReady() {
        val localDone=installed.copy(checking=true)
        assertEquals(-1,localDone.percent)
        assertFalse(localDone.allRequired)
        val englishMissing=localDone.copy(checking=false,ink=mapOf("zh-Hans" to true,"en-US" to false))
        assertFalse(englishMissing.allRequired)
        assertEquals("preparing",englishMissing.progressStage)
        assertEquals(-1,englishMissing.percent)
        assertTrue(englishMissing.copy(ink=installed.ink).allRequired)
    }

    @Test fun neitherAnEmptyInkSetNorOneLanguageCanCompleteSetup() {
        for(ink in listOf(emptyMap(),mapOf("zh-Hans" to true),mapOf("en-US" to true))) {
            val incomplete=installed.copy(ink=ink)
            assertFalse(incomplete.allRequired)
            assertEquals(-1,incomplete.percent)
        }
        assertEquals(setOf("zh-Hans","en-US"),ResourceReadiness.REQUIRED_INK)
    }

    @Test fun eachRuntimeGateRemainsRequiredAfterTheLastTransferredByte() {
        val notPrepared=listOf(installed.copy(localChecked=false),installed.copy(rime=false),
            installed.copy(grammar=false),installed.copy(speech=false),installed.copy(running=true))
        for(state in notPrepared) {
            assertFalse(state.allRequired)
            assertEquals(100,state.downloadPercent)
            assertEquals("preparing",state.progressStage)
            assertEquals(-1,state.percent)
            assertTrue(state.indeterminate)
        }
    }

    @Test fun actualPartialBytesReportTheirRatioIncludingANaturalNinetyNine() {
        for((bytes,percent) in listOf(0L to 0,350L to 35,990L to 99,999L to 99)) {
            val transfer=installed.copy(localChecked=false,running=true,rime=false,downloaded=bytes)
            assertEquals(percent,transfer.downloadPercent)
            assertEquals(percent,transfer.percent)
            assertEquals("download",transfer.progressStage)
            assertFalse(transfer.indeterminate)
            assertFalse(transfer.allRequired)
        }
        val lastByte=installed.copy(localChecked=false,running=true,downloaded=1000)
        assertEquals(100,lastByte.downloadPercent)
        assertEquals(-1,lastByte.percent)
        assertEquals("preparing",lastByte.progressStage)
    }

    @Test fun unknownTotalAndOutOfRangeBytesDoNotInventCompletion() {
        val unknown=installed.copy(localChecked=false,downloaded=0,total=0)
        assertEquals(-1,unknown.downloadPercent)
        assertEquals(-1,unknown.percent)
        assertEquals("unknown",unknown.progressStage)
        assertEquals(0,unknown.copy(downloaded=-1,total=1000).downloadPercent)
        val excessive=unknown.copy(downloaded=2000,total=1000)
        assertEquals(100,excessive.downloadPercent)
        assertEquals(-1,excessive.percent)
        assertFalse(excessive.allRequired)
    }
}
