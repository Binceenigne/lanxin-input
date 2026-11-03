package me.djyx.modularime
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.handwriting.InkProvider
import me.djyx.modularime.settings.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import me.djyx.modularime.engine.AssociationEngine

/** Explicit opt-in utility; ordinary offline tests never download a model. */
@RunWith(AndroidJUnit4::class)
class InkModelPreparationTest {
    @Test fun prepareChineseForStylusWithoutOpeningSettings(){
        assumeTrue(InstrumentationRegistry.getArguments().getString("prepareStylusInk")=="true")
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.context.startActivity(Intent().setClassName(instrumentation.context.packageName,"me.djyx.modularime.ImeHostActivity")
            .putExtra("syntheticCorrectionAudit",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val ink=InkProvider();val done=CountDownLatch(1);val available=AtomicBoolean()
        try {
            instrumentation.runOnMainSync {ink.download("zh-Hans",false){available.set(it);done.countDown()}}
            assertTrue("Official ML Kit model download did not finish",done.await(180,TimeUnit.SECONDS))
            assertTrue("Official ML Kit model download failed; no substitute recognizer",available.get())
            instrumentation.runOnMainSync {me.djyx.modularime.settings.ResourcePreparation.checkInk()}
        }finally{instrumentation.runOnMainSync {ink.close()}}
    }
    @Test fun prepareChineseWhenExplicitlyRequested(){
        assumeTrue(InstrumentationRegistry.getArguments().getString("prepareInk")=="true")
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val activity=instrumentation.startActivitySync(Intent(instrumentation.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val ink=InkProvider();val latch=CountDownLatch(1);val success=AtomicBoolean()
        try{
            ink.download("zh-Hans"){success.set(it);latch.countDown()}
            assertTrue("Official model download did not finish",latch.await(180,TimeUnit.SECONDS))
            assertTrue("Official model download failed",success.get())
            instrumentation.runOnMainSync {ink.prewarm("zh-Hans")}
            // Two real pen strokes for 十; output comes from the downloaded recognizer.
            val recognized=CountDownLatch(1);val words=AtomicReference<List<String>>(emptyList())
            instrumentation.runOnMainSync {ink.recognize(listOf(
                listOf(InkProvider.Point(40f,100f,0),InkProvider.Point(120f,100f,100),InkProvider.Point(200f,100f,200)),
                listOf(InkProvider.Point(120f,20f,400),InkProvider.Point(120f,100f,500),InkProvider.Point(120f,200f,600))
            ),"zh-Hans"){candidates,_->words.set(candidates);recognized.countDown()}}
            assertTrue("Actual ink recognition timed out",recognized.await(30,TimeUnit.SECONDS))
            assertTrue("Actual ink did not recognize 十",words.get().contains("十"))
            val associations=AssociationEngine(instrumentation.targetContext)
            try{
                val predicted=CountDownLatch(1);val matches=AtomicBoolean()
                associations.suggest("十"){matches.set(it.getOrDefault(emptyList()).isNotEmpty());predicted.countDown()}
                assertTrue(predicted.await(30,TimeUnit.SECONDS));assertTrue("Bundled dictionary has no continuation",matches.get())
            }finally{associations.close()}
        }finally{ink.close();instrumentation.runOnMainSync {activity.finish()}}
    }
}
