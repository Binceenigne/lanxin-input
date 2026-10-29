package me.djyx.modularime

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.settings.PhraseEditorActivity
import me.djyx.modularime.speech.OfflineSpeech
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Real AudioRecord lifetime only. Does not inject, store, or log audio/transcripts. */
@RunWith(AndroidJUnit4::class)
class HoldVoiceCaptureTest {
    @Test fun heldCaptureSurvivesThirtySecondsAndOnlyFinishesOnRelease() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("holdVoiceCapture")=="true")
        val inst=InstrumentationRegistry.getInstrumentation();val context=inst.targetContext
        assertEquals("Grant RECORD_AUDIO to this test emulator before opting in",PackageManager.PERMISSION_GRANTED,context.checkSelfPermission(Manifest.permission.RECORD_AUDIO))
        val prefs=AppPrefs(context)
        val flags=listOf("aiConsent","aiInputMode","aiInline","aiProofread","aiWake","learning","clipboardHistory","haptic","sound")
        val before=flags.associateWith {prefs.raw.all[it]}
        val speech=OfflineSpeech(context)
        var scenario:ActivityScenario<PhraseEditorActivity>?=null
        try {
            inst.runOnMainSync {val edit=prefs.raw.edit();flags.forEach {edit.putBoolean(it,false)};check(edit.commit())}
            scenario=ActivityScenario.launch(PhraseEditorActivity::class.java)
            val listening=CountDownLatch(1);val ended=CountDownLatch(1)
            val finalCount=AtomicInteger();val endedCount=AtomicInteger();val failed=AtomicBoolean()
            inst.runOnMainSync {
                speech.start(result={_,final->if(final)finalCount.incrementAndGet()},status={value->
                    if(value.startsWith("正在聆听"))listening.countDown()
                    if(value.contains("失败")||value.contains("无法启动")||value.contains("占用"))failed.set(true)
                },level={},ended={endedCount.incrementAndGet();ended.countDown()},holdToTalk=true)
            }
            assertTrue("Actual recorder did not start with the verified local model",listening.await(40,TimeUnit.SECONDS))
            val until=SystemClock.elapsedRealtime()+35000
            while(SystemClock.elapsedRealtime()<until){
                assertEquals("Held recording ended before release",0,endedCount.get())
                assertEquals("Held recording finalized before release",0,finalCount.get())
                assertFalse("Actual capture reported a failure",failed.get())
                SystemClock.sleep(250)
            }
            inst.runOnMainSync {speech.stop()}
            assertTrue("Release did not finish pending recognition",ended.await(40,TimeUnit.SECONDS))
            assertEquals(1,finalCount.get());assertEquals(1,endedCount.get());assertFalse(failed.get())

            // A cancelled second run cannot finalize later into a newly focused editor.
            val secondListening=CountDownLatch(1);val stale=AtomicInteger()
            inst.runOnMainSync {speech.start(result={_,_->stale.incrementAndGet()},status={if(it.startsWith("正在聆听"))secondListening.countDown()},level={},ended={stale.incrementAndGet()},holdToTalk=true)}
            assertTrue("Second actual recorder did not start",secondListening.await(20,TimeUnit.SECONDS))
            inst.runOnMainSync {speech.close()}
            SystemClock.sleep(600);inst.waitForIdleSync()
            assertEquals("Cancelled recording published a late result",0,stale.get())
        } finally {
            inst.runOnMainSync {speech.dispose()};scenario?.close()
            inst.runOnMainSync {
                val edit=prefs.raw.edit()
                before.forEach {(key,value)->if(value is Boolean)edit.putBoolean(key,value)else edit.remove(key)}
                check(edit.commit())
            }
        }
    }
}
