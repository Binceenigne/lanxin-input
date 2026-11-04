package me.djyx.modularime.data

import me.djyx.modularime.data.VocabularyReviewStore.Candidate
import me.djyx.modularime.data.VocabularyReviewStore.Scene
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class VocabularyReviewStoreTest {
    private class Memory : VocabularyReviewStore.Backend {
        @Volatile var text: String? = null
        @Volatile var writes = 0
        @Volatile var fail = false
        override fun read() = text
        override fun write(text: String) { if (fail) error("unavailable"); this.text = text; writes++ }
        override fun delete() { text = null }
    }
    private class Fixture {
        var now = 1_700_000_000_000L
        val memory = Memory()
        val store = VocabularyReviewStore(memory) { now }
        fun snapshot() = store.snapshot(now)
        fun completed() = store.beginReview(snapshot().current.id).let { cp ->
            val scene = Scene("scene_one", "技术沟通", "技术概念与协作术语", listOf(cp.words.first().word), now)
            cp.copy(stage = "expansion", scenes = listOf(scene), completedSceneIds = listOf(scene.id), candidates = listOf(Candidate("需求评审", "zh", scene.id)))
        }
    }

    @Test fun weakDomainRemainsPendingAndQualifiesOnlyAfterMoreRelatedUsage() {
        val f=Fixture();val words=listOf("接口契约","联调观测","边界断言")
        f.store.recordAdded(words,"custom",true);words.forEach {f.store.recordConfirmed(it,"rime",true)}
        val cp=f.store.beginReview(f.snapshot().current.id)
        val scene=Scene("domain_one","接口联调","研发专业词",words,f.now)
        val observed=cp.copy(stage="expansion",scenes=listOf(scene),completedSceneIds=listOf(scene.id))
        f.store.saveCheckpoint(observed);f.store.finishReview(observed,emptyList())
        val saved=VocabularyReviewStore(f.memory){f.now}
        val pending=saved.snapshot(f.now).current.pendingWords
        assertEquals(3,pending.size);assertTrue(pending.all {!it.reviewedNew});assertFalse(VocabularyReviewStore.domainSupport(pending).eligible)
        repeat(5){saved.recordConfirmed(words[it%3],"rime",true)}
        assertTrue(VocabularyReviewStore.domainSupport(saved.beginReview(saved.snapshot(f.now).current.id).words,words).eligible)
        assertTrue(saved.report().getJSONObject("domainSupport").length()==0)
    }
    @Test fun confirmedAggregatesRespectGatesAndBurstWritesDoNotCreateAnEventLog() {
        val f = Fixture()
        repeat(40) { f.store.recordConfirmed("蓝心", "rime", allowed = true) }
        f.store.recordConfirmed("私密词", "rime", allowed = false)
        f.store.recordConfirmed("完整句子。这里不会保存", "rime", allowed = true)
        f.store.recordConfirmed("Hello", "english", allowed = true)
        f.store.recordConfirmed("hello", "english", allowed = true)
        f.store.recordAdded(listOf("自造术语"), "custom", allowed = true)
        val snapshot = f.snapshot()
        assertEquals(3, snapshot.current.words.size)
        assertEquals(40L, snapshot.current.words.single { it.word == "蓝心" }.count)
        assertEquals(2L, snapshot.current.words.single { it.language == "en" }.count)
        assertTrue(snapshot.newWords.single().isNew)
        assertEquals(0L, snapshot.newWords.single().count)
        f.store.flush()
        assertEquals(1, f.memory.writes)
        val document = JSONObject(f.memory.text!!)
        val saved = document.getJSONObject("current").getJSONArray("words")
        assertEquals(3, saved.length())
        assertFalse(f.memory.text!!.contains("私密词"))
        assertFalse(f.memory.text!!.contains("完整句子"))
        assertFalse(saved.getJSONObject(0).has("timestamp"))
        assertFalse(document.has("events"))
    }

    @Test fun periodRolloverAndSnoozeAreLocalReminderStateOnly() {
        val f = Fixture(); f.store.recordConfirmed("归档词", "local", true)
        assertFalse(f.store.due(now = f.now))
        f.now += 7 * VocabularyReviewStore.DAY
        assertTrue(f.store.due(now = f.now))
        val archived = f.snapshot().archives.single()
        assertEquals("归档词", archived.words.single().word)
        assertTrue(f.snapshot().current.words.isEmpty())
        f.store.snooze(f.now)
        assertFalse(f.store.due(now = f.now))
        f.now += VocabularyReviewStore.DAY
        assertTrue(f.store.due(now = f.now))
        assertNull(f.snapshot().checkpoint)
        f.store.setPeriodDays(3)
        assertEquals(3, f.snapshot().periodDays)
    }

    @Test fun completedReviewKeepsLaterCountsAsIncrementalWorkAndRemembersExpansion() {
        val f = Fixture(); f.store.recordConfirmed("蓝心", "local", true)
        val cp = f.completed()
        f.store.saveCheckpoint(cp)
        // A confirmed word arriving during network work must remain pending afterwards.
        f.store.recordConfirmed("蓝心", "local", true)
        val result = f.store.finishReview(cp, listOf("需求评审"))
        assertEquals(2L, result.current.words.single().count)
        assertEquals(1L, result.current.words.single().reviewedCount)
        assertEquals(1, result.current.pendingWords.size)
        assertTrue(result.expanded.single().accepted)
        assertEquals("scene_one", result.scenes.single().id)
        val next = f.store.beginReview(result.current.id)
        assertEquals(2L, next.words.single().count)
        assertEquals(1L, next.words.single().reviewedCount)
    }

    @Test fun pausedCheckpointAndScenarioHistorySurviveAuthenticatedPayloadRoundTrip() {
        val f = Fixture(); f.store.recordConfirmed("蓝心", "local", true)
        val cp = f.completed().copy(stage = "paused")
        f.store.saveCheckpoint(cp)
        val reloaded = VocabularyReviewStore(f.memory) { f.now }.snapshot(f.now)
        assertEquals(cp, reloaded.checkpoint)
        assertEquals("需求评审", reloaded.expanded.single().word)
        assertEquals("技术沟通", reloaded.scenes.single().title)
        val backup = f.store.exportBackup()
        assertFalse(backup.has("apiKey"))
        assertFalse(backup.has("key"))
    }

    @Test fun clearDeletesAllReviewDataAndLateStageCannotReviveIt() {
        val f = Fixture(); f.store.recordConfirmed("蓝心", "local", true)
        val cp = f.completed(); f.store.saveCheckpoint(cp)
        val cleared = f.store.clear()
        assertNull(f.memory.text)
        assertNull(cleared.checkpoint)
        assertTrue(cleared.current.words.isEmpty())
        assertTrue(cleared.expanded.isEmpty())
        assertTrue(cleared.scenes.isEmpty())
        assertThrows(IllegalStateException::class.java) { f.store.saveCheckpoint(cp) }
        f.store.flush()
        assertNull(f.memory.text)
    }

    @Test fun failedSaveRetainsPriorPayloadAndCanBeRetriedWithoutLosingMemory() {
        val f = Fixture(); f.store.recordConfirmed("旧词", "local", true); f.store.flush()
        val old = f.memory.text
        f.memory.fail = true; f.store.recordConfirmed("新词", "local", true)
        assertThrows(IllegalStateException::class.java) { f.store.flush() }
        assertEquals(old, f.memory.text)
        assertTrue(f.snapshot().storageError.isNotBlank())
        f.memory.fail = false; f.store.flush()
        assertEquals(2, VocabularyReviewStore(f.memory) { f.now }.snapshot(f.now).current.words.size)
        assertEquals("", f.snapshot().storageError)
    }

    @Test fun malformedBackupIsRejectedBeforeReplacingGoodStore() {
        val f = Fixture(); f.store.recordConfirmed("有效词", "local", true); f.store.flush()
        val old = f.memory.text
        val invalid = f.store.exportBackup()
        invalid.getJSONObject("current").getJSONArray("words").getJSONObject(0).put("count", -1)
        assertThrows(IllegalArgumentException::class.java) { f.store.restoreBackup(invalid) }
        assertEquals(old, f.memory.text)
        assertEquals("有效词", f.snapshot().current.words.single().word)
        f.memory.text = "broken authenticated content"
        val corrupted = VocabularyReviewStore(f.memory) { f.now }
        assertTrue(corrupted.snapshot(f.now).storageError.isNotBlank())
        corrupted.recordConfirmed("不可覆盖旧文件", "local", true); corrupted.flush()
        assertEquals("broken authenticated content", f.memory.text)
        corrupted.clear()
        assertEquals("", corrupted.snapshot(f.now).storageError)
    }

    @Test fun boundedArchivesKeepPausedSourceAndTerminalCheckpointsAgeOutCleanly() {
        val f = Fixture(); f.store.recordConfirmed("蓝心", "local", true)
        val cp = f.completed().copy(stage = "paused"); f.store.saveCheckpoint(cp)
        repeat(VocabularyReviewStore.MAX_ARCHIVES + 3) {
            f.now += 7 * VocabularyReviewStore.DAY; f.store.recordConfirmed("后续词", "local", true); f.snapshot()
        }
        val snapshot = f.snapshot()
        assertEquals(VocabularyReviewStore.MAX_ARCHIVES, snapshot.archives.size)
        assertTrue(snapshot.archives.any { it.id == cp.periodId })
        f.store.cancelReview()
        f.now += 7 * VocabularyReviewStore.DAY; f.snapshot(); f.store.flush()
        val reloaded = VocabularyReviewStore(f.memory) { f.now }.snapshot(f.now)
        assertEquals("", reloaded.storageError)
        assertNull(reloaded.checkpoint)
    }

    @Test fun settingsProjectionIsBoundedButKeepsRealTotalsAndFullBackup() {
        val f = Fixture()
        val words = (1..1000).map { "word$it" }
        f.store.recordAdded(words, "import", true)
        words.forEach { f.store.recordConfirmed(it, "english", true) }
        val cp = f.store.beginReview(f.snapshot().current.id)
        val scene = Scene("scene_one", "技术沟通", "技术概念与协作术语", listOf(cp.words.first().word), f.now)
        val candidates = (1..300).map { Candidate("expanded$it", "en", scene.id, accepted = it <= 150) }
        f.store.saveCheckpoint(cp.copy(stage = "expansion", scenes = listOf(scene), completedSceneIds = listOf(scene.id), candidates = candidates))
        val ui = f.snapshot().toUiJson()
        assertTrue(ui.getJSONObject("current").getJSONArray("words").length() <= 600)
        assertEquals(1000, ui.getJSONObject("current").getInt("totalWordCount"))
        assertEquals(1000, ui.getJSONObject("current").getInt("totalPendingCount"))
        assertTrue(ui.getJSONObject("current").getBoolean("wordsTruncated"))
        assertEquals(200, ui.getJSONArray("highFrequency").length())
        assertEquals(200, ui.getJSONArray("newWords").length())
        assertEquals(200, ui.getJSONObject("checkpoint").getJSONArray("candidates").length())
        assertEquals(300, ui.getJSONObject("checkpoint").getInt("totalCandidateCount"))
        assertEquals(150, ui.getJSONObject("checkpoint").getInt("acceptedCandidateCount"))
        assertEquals(1000, f.store.exportBackup().getJSONObject("current").getJSONArray("words").length())
        f.now += 7 * VocabularyReviewStore.DAY
        assertEquals(100, f.snapshot().toUiJson().getJSONArray("archives").getJSONObject(0).getJSONArray("words").length())
    }

    @Test fun backupTransactionRollsBackAndAppliesConcurrentConfirmationsAfterwards() {
        val f = Fixture(); f.store.recordConfirmed("原有词", "local", true); f.store.flush()
        val replacement = Fixture(); replacement.store.recordConfirmed("恢复词", "local", true)
        val backup = replacement.store.exportBackup()
        VocabularyReviewStore.validateBackup(backup)
        val previous = f.memory.text
        assertThrows(IllegalStateException::class.java) {
            f.store.replaceForRestore(backup) {
                // Reentrant reads on the serialized transaction thread cannot deadlock.
                assertEquals("恢复词", f.snapshot().current.words.single().word)
                val enqueued = CountDownLatch(1)
                Thread { f.store.recordConfirmed("事务后确认", "local", true); enqueued.countDown() }.start()
                assertTrue(enqueued.await(1, TimeUnit.SECONDS))
                assertEquals(1, f.snapshot().current.words.size)
                error("another selected local group failed")
            }
        }
        assertEquals(previous, f.memory.text)
        assertEquals(setOf("原有词", "事务后确认"), f.snapshot().current.words.map { it.word }.toSet())
        assertEquals("done", f.store.replaceForRestore(backup) { "done" })
        assertEquals("恢复词", f.snapshot().current.words.single().word)
    }

    @Test fun backupSchemaRejectsUnknownCredentialsAndCoercedTypesAtEveryBoundary() {
        val f = Fixture(); f.store.recordConfirmed("有效词", "local", true)
        val original = f.store.exportBackup().toString()
        fun rejected(change: (JSONObject) -> Unit) {
            val json = JSONObject(original); change(json)
            assertThrows(IllegalArgumentException::class.java) { VocabularyReviewStore.validateBackup(json) }
        }
        rejected { it.put("apiKey", "must-never-pass") }
        rejected { it.put("periodDays", "7") }
        rejected { it.put("periodDays", 7.0) }
        rejected { it.getJSONObject("current").put("aiApps", JSONArray()) }
        rejected { it.getJSONObject("current").getJSONArray("words").getJSONObject(0).put("rawText", "not-a-word-log") }
        rejected { it.getJSONObject("current").getJSONArray("words").getJSONObject(0).put("word", 123) }
        rejected { it.getJSONObject("current").getJSONArray("words").getJSONObject(0).put("count", "1") }
        assertEquals(original, f.store.exportBackup().toString())
    }

    @Test fun processReloadAndExplicitRestorePauseOrphanedStagesWithoutChangingLiveMemoryOrRewritingTheScene() {
        for (stage in listOf("analysis", "expansion", "saving")) {
            val f = Fixture(); f.store.recordConfirmed("蓝心", "local", true)
            val active = if (stage == "analysis") f.store.beginReview(f.snapshot().current.id) else f.completed().copy(stage = stage)
            if (stage != "analysis") f.store.saveCheckpoint(active)
            val before = f.memory.text
            assertEquals(stage, f.snapshot().checkpoint!!.stage)
            val reloaded = VocabularyReviewStore(f.memory) { f.now }.snapshot(f.now)
            assertEquals("paused", reloaded.checkpoint!!.stage)
            assertEquals(active.scenes, reloaded.checkpoint!!.scenes)
            assertEquals(active.candidates, reloaded.checkpoint!!.candidates)
            assertEquals(before, f.memory.text) // Loading never erases or rewrites the original evidence.
            assertEquals(stage, f.snapshot().checkpoint!!.stage) // Another reader cannot pause a live shared instance.
            val destination = Fixture()
            assertEquals("paused", destination.store.restoreBackup(f.store.exportBackup()).checkpoint!!.stage)
            destination.store.replaceForRestore(f.store.exportBackup()) { assertEquals("paused", destination.snapshot().checkpoint!!.stage) }
        }
    }

    @Test fun repeatedFinishOfTheSameBatchIsIdempotentAndCannotConsumeLaterConfirmedCounts() {
        val f = Fixture(); f.store.recordConfirmed("蓝心", "local", true)
        val cp = f.completed(); f.store.saveCheckpoint(cp); f.store.finishReview(cp, listOf("需求评审"))
        f.store.recordConfirmed("蓝心", "local", true)
        val repeated = f.store.finishReview(cp, listOf("需求评审"))
        assertEquals(2L, repeated.current.words.single().count)
        assertEquals(1L, repeated.current.words.single().reviewedCount)
        assertEquals(1, repeated.expanded.size)
        assertTrue(repeated.expanded.single().accepted)
        assertThrows(IllegalArgumentException::class.java) { f.store.finishReview(cp.copy(candidates = emptyList())) }
    }
    @Test fun completedReportsSurviveReloadAndExposeBoundedSceneDetails() {
        val f=Fixture();f.store.recordAdded(listOf("新增术语"),"manual",true)
        val cp=f.completed().let {it.copy(candidates=(1..180).map {n->Candidate("拓展词$n","zh","scene_one")})}
        f.store.saveCheckpoint(cp);f.store.finishReview(cp,cp.candidates.map {it.word})
        val reloaded=VocabularyReviewStore(f.memory){f.now}
        assertEquals(1,reloaded.snapshot(f.now).reports.size)
        val page=reloaded.report(cp.runId,"scene_one",80,80)
        assertEquals(180,page.getInt("totalCandidateCount"));assertEquals(80,page.getJSONArray("candidates").length())
        assertEquals(80,page.getInt("offset"));assertTrue(page.getBoolean("hasMore"))
        assertEquals(8,page.getJSONObject("scenePreviews").getJSONArray("scene_one").length())
        assertEquals(180,reloaded.sceneWords("scene_one").getInt("total"))
        assertFalse(reloaded.snapshot(f.now).toJson().getJSONArray("reports").getJSONObject(0).has("words"))
    }
    @Test fun deletionRemovesOnlyDerivedRowsAcrossReportsAndPreservesConfirmedAggregates() {
        val f=Fixture();f.store.recordConfirmed("新增线索","custom",true,isNew=true)
        val cp=f.completed();f.store.saveCheckpoint(cp);f.store.finishReview(cp,listOf("需求评审"))
        val before=f.snapshot().current
        f.store.removeExpanded(listOf("需求评审"))
        val removed=f.snapshot()
        assertEquals(before,removed.current);assertTrue(removed.expanded.isEmpty());assertTrue(removed.reports.single().candidates.isEmpty())
        assertEquals(listOf("需求评审"),removed.dismissed)
        assertEquals(1,removed.scenes.size)
        f.store.removeExpanded(sceneId="scene_one")
        assertTrue(f.snapshot().scenes.isEmpty());assertTrue(f.snapshot().reports.single().scenes.isEmpty())
        assertEquals(before,f.snapshot().current)
        assertEquals(listOf("需求评审"),VocabularyReviewStore(f.memory){f.now}.snapshot(f.now).dismissed)
    }
    @Test fun finalInventoryRecheckCannotLeaveDiscardedProvisionalTermsInSceneIndex() {
        val f=Fixture();f.store.recordAdded(listOf("新增线索"),"manual",true)
        val cp=f.completed();f.store.saveCheckpoint(cp)
        assertEquals(1,f.snapshot().expanded.size)
        f.store.finishReview(cp.copy(candidates=emptyList(),duplicateCount=1))
        assertTrue(f.snapshot().expanded.isEmpty());assertTrue(f.snapshot().reports.single().candidates.isEmpty())
    }
    @Test fun legacyBackupMigratesLocallyAndRetryControlsRoundTripWithoutAutomaticNetwork() {
        val f=Fixture();f.store.recordAdded(listOf("新增线索"),"manual",true)
        val cp=f.store.beginReview(f.snapshot().current.id).copy(stage="paused",parallelism=5,retryAttempt=3,retryAt=f.now+20000,rateLimitCount=2,duplicateCount=12,rejectedCount=3)
        f.store.saveCheckpoint(cp)
        val saved=f.store.exportBackup();assertEquals(2,saved.getInt("version"))
        val restored=Fixture();restored.store.restoreBackup(saved)
        assertEquals(cp,restored.snapshot().checkpoint)
        val legacy=JSONObject(saved.toString()).put("version",1);legacy.remove("reports");legacy.remove("dismissed")
        val oldCp=legacy.getJSONObject("checkpoint")
        for(key in listOf("parallelism","retryAttempt","retryAt","rateLimitCount","duplicateCount","rejectedCount"))oldCp.remove(key)
        val upgraded=Fixture();upgraded.store.restoreBackup(legacy)
        assertEquals(10,upgraded.snapshot().checkpoint!!.parallelism)
        assertTrue(upgraded.snapshot().reports.isEmpty());assertEquals(2,upgraded.store.exportBackup().getInt("version"))
        val invalid=JSONObject(saved.toString());invalid.getJSONObject("checkpoint").put("parallelism",11)
        assertThrows(IllegalArgumentException::class.java){VocabularyReviewStore.validateBackup(invalid)}
    }

}
