package me.djyx.modularime

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ai.ScreenCaptureBroker
import me.djyx.modularime.ai.ScreenCaptureException
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Broker scheduling only: no activity launch, service connection, screen permission, or screenshot. */
@RunWith(AndroidJUnit4::class)
class ScreenCaptureLayoutTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private val context get()=NoActivityContext(instrumentation.targetContext)
    private fun onMain(block:()->Unit)=instrumentation.runOnMainSync {block()}

    @After fun cancelPendingRequest()=onMain {ScreenCaptureBroker.cancel()}

    @Test fun fullLayoutCaptureUsesZeroCropAfterPermissionAndLayoutValidation(){
        val started=CountDownLatch(1);val crop=AtomicInteger(-1)
        onMain {
            val token=ScreenCaptureBroker.begin(context,0,allowAccessibility=false){}
            ScreenCaptureBroker.attachService(token,{crop.set(it);started.countDown()},{})
            ScreenCaptureBroker.permissionGranted(token);ScreenCaptureBroker.activityFinished(token)
            val revision=ScreenCaptureBroker.beginLayout(token)!!;assertTrue(ScreenCaptureBroker.layoutReady(token,revision,0));assertTrue(ScreenCaptureBroker.consumeWhenReady(token))
        }
        assertTrue(started.await(2,TimeUnit.SECONDS));assertEquals(0,crop.get())
    }

    @Test fun consentAndEditorCannotStartBeforeCollapsedLayoutIsConfirmed() {
        val started=CountDownLatch(1);val crop=AtomicInteger(-1);var token=-1L
        onMain {
            token=ScreenCaptureBroker.begin(context,900,allowAccessibility=false) {}
            assertTrue(ScreenCaptureBroker.attachService(token,{crop.set(it);started.countDown()},{}))
            ScreenCaptureBroker.permissionGranted(token)
            ScreenCaptureBroker.activityFinished(token)
            assertTrue(ScreenCaptureBroker.consumeWhenReady(token))
        }
        assertFalse("Editor consent cannot bypass an unfinished animation",started.await(450,TimeUnit.MILLISECONDS))
        onMain {
            val revision=ScreenCaptureBroker.beginLayout(token)!!
            assertTrue(ScreenCaptureBroker.layoutReady(token,revision,84))
            assertFalse(ScreenCaptureBroker.isCapturing(token))
        }
        assertFalse("A new layout requires the original editor to be checked again",started.await(80,TimeUnit.MILLISECONDS))
        onMain {assertTrue(ScreenCaptureBroker.consumeWhenReady(token))}
        assertTrue(started.await(2,TimeUnit.SECONDS))
        assertEquals(84,crop.get())
    }

    @Test fun permissionRoundTripRejectsOldAnimationCompletion() {
        val started=CountDownLatch(1);var token=-1L;var beforePermission=-1L
        onMain {
            token=ScreenCaptureBroker.begin(context,900,allowAccessibility=false) {}
            ScreenCaptureBroker.attachService(token,{started.countDown()},{})
            beforePermission=ScreenCaptureBroker.beginLayout(token)!!
            assertTrue(ScreenCaptureBroker.activityStarted(token,NoWindowActivity()))
            ScreenCaptureBroker.permissionGranted(token)
            ScreenCaptureBroker.activityFinished(token)
            assertFalse("Pre-permission animation results are stale",ScreenCaptureBroker.layoutReady(token,beforePermission,84))
            assertTrue(ScreenCaptureBroker.consumeWhenReady(token))
        }
        assertFalse(started.await(450,TimeUnit.MILLISECONDS))
        onMain {
            val afterPermission=ScreenCaptureBroker.beginLayout(token)!!
            assertTrue(afterPermission>beforePermission)
            assertTrue(ScreenCaptureBroker.layoutReady(token,afterPermission,84))
            assertTrue(ScreenCaptureBroker.consumeWhenReady(token))
        }
        assertTrue(started.await(2,TimeUnit.SECONDS))
    }

    @Test fun supersededLayoutCancelsScheduledCaptureAndFinalCropIsFrozenAtStart() {
        val started=CountDownLatch(1);val crop=AtomicInteger(-1);val stops=AtomicInteger(0)
        var token=-1L;var finalRevision=-1L
        onMain {
            token=ScreenCaptureBroker.begin(context,900,allowAccessibility=false) {}
            ScreenCaptureBroker.attachService(token,{crop.set(it);started.countDown()},{stops.incrementAndGet()})
            ScreenCaptureBroker.permissionGranted(token)
            ScreenCaptureBroker.activityFinished(token)
            val first=ScreenCaptureBroker.beginLayout(token)!!
            assertTrue(ScreenCaptureBroker.layoutReady(token,first,900))
            assertTrue(ScreenCaptureBroker.consumeWhenReady(token))
            finalRevision=ScreenCaptureBroker.beginLayout(token)!!
            assertFalse(ScreenCaptureBroker.layoutReady(token,first,42))
        }
        assertFalse("Superseded settling callback must not start capture",started.await(450,TimeUnit.MILLISECONDS))
        onMain {
            assertTrue(ScreenCaptureBroker.layoutReady(token,finalRevision,120))
            assertTrue(ScreenCaptureBroker.consumeWhenReady(token))
            // The service attached with 900px. The last measured toolbar/inset crop must win.
            assertTrue(ScreenCaptureBroker.layoutReady(token,finalRevision,84))
        }
        assertTrue(started.await(2,TimeUnit.SECONDS))
        assertEquals(84,crop.get())
        onMain {
            assertTrue(ScreenCaptureBroker.isCapturing(token))
            assertNull("A running one-shot cannot begin another layout",ScreenCaptureBroker.beginLayout(token))
            assertFalse(ScreenCaptureBroker.layoutReady(token,finalRevision,0))
            assertEquals("Layout calls must not cancel an already started capture",0,stops.get())
            ScreenCaptureBroker.cancel()
            assertEquals(1,stops.get())
        }
    }

    @Test fun cancellationRejectsLateLayoutAndFailureDoesNotWaitForLayout() {
        val failure=CountDownLatch(1);val starts=AtomicInteger(0);val stops=AtomicInteger(0)
        onMain {
            val old=ScreenCaptureBroker.begin(context,allowAccessibility=false) {}
            ScreenCaptureBroker.attachService(old,{starts.incrementAndGet()},{stops.incrementAndGet()})
            val revision=ScreenCaptureBroker.beginLayout(old)!!
            ScreenCaptureBroker.cancel()
            assertFalse(ScreenCaptureBroker.layoutReady(old,revision,84))
            assertFalse(ScreenCaptureBroker.consumeWhenReady(old))
            assertFalse(ScreenCaptureBroker.isCapturing(old))
            assertEquals(0,starts.get());assertEquals(1,stops.get())
            val current=ScreenCaptureBroker.begin(context,allowAccessibility=false) {result->
                if(result.isFailure)failure.countDown()
            }
            ScreenCaptureBroker.complete(current,Result.failure(ScreenCaptureException("Cancelled")))
            assertFalse(ScreenCaptureBroker.isPending(current))
        }
        assertTrue("Denial must restore the parent flow without a layout confirmation",failure.await(2,TimeUnit.SECONDS))
    }

    private class NoActivityContext(base:Context):ContextWrapper(base) {
        override fun getApplicationContext():Context=this
        override fun startActivity(intent:Intent)=Unit
    }
    private class NoWindowActivity:Activity() {
        override fun finish()=Unit
    }
}
