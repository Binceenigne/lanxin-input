package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ai.ScreenCaptureBroker
import me.djyx.modularime.ai.ScreenCaptureException
import me.djyx.modularime.ai.ScreenCaptureImage
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ScreenCaptureTest {
    @Test fun permissionPromptCannotStartASecondCollapseBeforeItReturnsFocus() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val token=ScreenCaptureBroker.begin(NoActivityContext(instrumentation.targetContext),allowAccessibility=false){}
            try {
                assertFalse(ScreenCaptureBroker.readyForLayout(token))
                ScreenCaptureBroker.attachService(token,{},{})
                assertFalse(ScreenCaptureBroker.readyForLayout(token))
                ScreenCaptureBroker.permissionGranted(token)
                assertFalse("The consent Activity still owns focus",ScreenCaptureBroker.readyForLayout(token))
                ScreenCaptureBroker.activityFinished(token)
                assertTrue(ScreenCaptureBroker.readyForLayout(token))
                ScreenCaptureBroker.cancel()
                assertFalse(ScreenCaptureBroker.readyForLayout(token))
            }finally{ScreenCaptureBroker.cancel()}
        }
    }

    @Test fun permissionCompletionResumesAnExistingImeWithoutWindowRestart() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val resumed=CountDownLatch(1)
        val captured=CountDownLatch(1)
        var token=-1L
        var starts=0
        instrumentation.runOnMainSync {
            token=ScreenCaptureBroker.begin(NoActivityContext(instrumentation.targetContext),allowAccessibility=false,onReady={
                resumed.countDown()
                val revision=ScreenCaptureBroker.beginLayout(token)
                if(revision!=null){
                    assertTrue(ScreenCaptureBroker.layoutReady(token,revision,42))
                    assertTrue(ScreenCaptureBroker.consumeWhenReady(token))
                }
            }){}
            ScreenCaptureBroker.attachService(token,{starts++;captured.countDown()},{})
            ScreenCaptureBroker.permissionGranted(token)
            assertEquals(1L,resumed.count)
            ScreenCaptureBroker.activityFinished(token)
        }
        try {
            assertTrue(resumed.await(2,TimeUnit.SECONDS))
            assertTrue(captured.await(2,TimeUnit.SECONDS))
            instrumentation.runOnMainSync {assertEquals(1,starts)}
        }finally{instrumentation.runOnMainSync {ScreenCaptureBroker.cancel()}}
    }

    @Test fun cancelledPermissionResumeCannotWakeAnotherEditor() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        var resumes=0
        instrumentation.runOnMainSync {
            val token=ScreenCaptureBroker.begin(NoActivityContext(instrumentation.targetContext),allowAccessibility=false,onReady={resumes++}){}
            ScreenCaptureBroker.permissionGranted(token)
            ScreenCaptureBroker.activityFinished(token)
            ScreenCaptureBroker.cancel()
        }
        instrumentation.waitForIdleSync()
        assertEquals(0,resumes)
    }

    @Test fun cropExcludesKeyboardAndJpegRespectsBounds() {
        val source = Bitmap.createBitmap(1440, 3200, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.WHITE)
        Canvas(source).drawRect(0f, 2400f, 1440f, 3200f, Paint().apply { color = Color.MAGENTA })
        try {
            val jpeg = ScreenCaptureImage.jpeg(source, 800)
            try {
                assertTrue(jpeg.size <= ScreenCaptureImage.MAX_BYTES)
                assertEquals(0xff, jpeg[0].toInt() and 0xff)
                assertEquals(0xd8, jpeg[1].toInt() and 0xff)
                val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
                try {
                    assertEquals(960, decoded.width)
                    assertEquals(1600, decoded.height)
                    val bottom = decoded.getPixel(decoded.width / 2, decoded.height - 2)
                    assertTrue("keyboard pixels must be absent", Color.green(bottom) > 235)
                } finally { decoded.recycle() }
            } finally { jpeg.fill(0) }
            assertFalse("processor must not recycle the caller's bitmap", source.isRecycled)
        } finally { source.eraseColor(Color.TRANSPARENT); source.recycle() }
    }

    @Test fun secureBlackWindowFailsEvenWithBrightSystemBars() {
        val source = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.BLACK)
        val canvas = Canvas(source)
        val white = Paint().apply { color = Color.WHITE }
        canvas.drawRect(0f, 0f, 720f, 60f, white)
        canvas.drawRect(0f, 1240f, 720f, 1280f, white)
        try {
            try { ScreenCaptureImage.jpeg(source, 0); fail("Black content must not produce an upload") }
            catch (_: IllegalStateException) { /* Honest failure, no fabricated image. */ }
        } finally { source.recycle() }
    }

    @Test fun highDetailImageStillFitsUploadLimit() {
        val source = Bitmap.createBitmap(1280, 1600, Bitmap.Config.ARGB_8888)
        val random = java.util.Random(42)
        val pixels = IntArray(source.width * source.height) { 0xff000000.toInt() or random.nextInt(0x1000000) }
        source.setPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        pixels.fill(0)
        try {
            val jpeg = ScreenCaptureImage.jpeg(source, 0)
            assertTrue(jpeg.size <= ScreenCaptureImage.MAX_BYTES)
            val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
            try { assertTrue(decoded.width <= 1280); assertTrue(decoded.height <= 1600) }
            finally { decoded.recycle(); jpeg.fill(0) }
        } finally { source.eraseColor(Color.TRANSPARENT); source.recycle() }
    }

    @Test fun cancelAndReplacementDropLateFramesAndCallbacks() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val delivered = mutableListOf<String>()
        val late = byteArrayOf(3, 7, 9)
        val queued = byteArrayOf(4, 8, 12)
        instrumentation.runOnMainSync {
            val context = NoActivityContext(instrumentation.targetContext)
            try {
                val old = ScreenCaptureBroker.begin(context, allowAccessibility = false) { delivered.add("old") }
                val current = ScreenCaptureBroker.begin(context, allowAccessibility = false) { delivered.add("current") }
                assertFalse(ScreenCaptureBroker.isPending(old))
                assertTrue(ScreenCaptureBroker.isPending(current))
                ScreenCaptureBroker.complete(old, Result.success(late))
                assertArrayEquals(ByteArray(3), late)
                ScreenCaptureBroker.permissionGranted(current)
                ScreenCaptureBroker.activityFinished(current)
                val layout = ScreenCaptureBroker.beginLayout(current)!!
                assertTrue(ScreenCaptureBroker.layoutReady(current, layout, 0))
                assertTrue(ScreenCaptureBroker.consumeWhenReady(current))
                ScreenCaptureBroker.complete(current, Result.success(queued))
                // Even an already queued callback is invalidated before the next main-loop turn.
                ScreenCaptureBroker.cancel()
            } finally { ScreenCaptureBroker.cancel() }
        }
        instrumentation.waitForIdleSync()
        assertTrue(delivered.isEmpty())
        assertArrayEquals(ByteArray(3), queued)
    }

    @Test fun failuresDoNotWaitForEditorConsumeAndCaptureRequiresBothGates() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val failure = CountDownLatch(1)
        var starts = 0
        var stops = 0
        instrumentation.runOnMainSync {
            val context = NoActivityContext(instrumentation.targetContext)
            val token = ScreenCaptureBroker.begin(context, allowAccessibility = false) { result ->
                if (result.isFailure) failure.countDown()
            }
            assertFalse(ScreenCaptureBroker.consumeWhenReady(token))
            ScreenCaptureBroker.attachService(token, { starts++ }, { stops++ })
            ScreenCaptureBroker.permissionGranted(token)
            ScreenCaptureBroker.activityFinished(token)
            val layout = ScreenCaptureBroker.beginLayout(token)!!
            assertTrue(ScreenCaptureBroker.layoutReady(token, layout, 42))
            // The original editor has not returned: no capture is authorized.
        }
        Thread.sleep(450)
        instrumentation.runOnMainSync {
            assertEquals(0, starts)
            // Replacing this request must stop its service, and permission denial delivers now.
            val token = ScreenCaptureBroker.begin(NoActivityContext(instrumentation.targetContext), allowAccessibility = false) { result ->
                if (result.isFailure) failure.countDown()
            }
            ScreenCaptureBroker.complete(token, Result.failure(ScreenCaptureException("Cancelled")))
        }
        assertTrue(failure.await(2, TimeUnit.SECONDS))
        assertEquals(1, stops)
        instrumentation.runOnMainSync { ScreenCaptureBroker.cancel() }
    }

    @Test fun captureStartsExactlyOnceAfterConsentWindowClosesAndEditorReturns() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val started = CountDownLatch(1)
        var starts = 0
        var stops = 0
        var token = -1L
        instrumentation.runOnMainSync {
            token = ScreenCaptureBroker.begin(NoActivityContext(instrumentation.targetContext), allowAccessibility = false) {}
            ScreenCaptureBroker.attachService(token, { starts++; started.countDown() }, { stops++ })
            val layout = ScreenCaptureBroker.beginLayout(token)!!
            ScreenCaptureBroker.permissionGranted(token)
            assertTrue(ScreenCaptureBroker.consumeWhenReady(token))
            assertFalse(ScreenCaptureBroker.layoutReady(token, layout, 42))
            assertEquals("the permission window is still present", 0, starts)
            ScreenCaptureBroker.activityFinished(token)
            assertTrue(ScreenCaptureBroker.layoutReady(token, layout, 42))
        }
        try {
            assertTrue(started.await(2, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                ScreenCaptureBroker.consumeWhenReady(token)
                assertEquals(1, starts)
                ScreenCaptureBroker.cancel()
                assertEquals(1, stops)
            }
        } finally { instrumentation.runOnMainSync { ScreenCaptureBroker.cancel() } }
    }

    /** Prevents instrumentation tests from authorizing or launching a real capture prompt. */
    private class NoActivityContext(base: Context) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this
        override fun startActivity(intent: Intent) = Unit
    }
}
