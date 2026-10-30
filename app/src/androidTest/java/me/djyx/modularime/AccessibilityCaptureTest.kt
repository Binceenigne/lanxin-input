package me.djyx.modularime

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ai.AccessibilityCaptureService
import me.djyx.modularime.ai.ScreenCaptureBroker
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Optional real screenshot tests require an explicitly enabled service on the isolated emulator. */
@RunWith(AndroidJUnit4::class)
class AccessibilityCaptureTest {
    @Test fun serviceRequestsOnlyScreenshotCapability() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val component = ComponentName(context, AccessibilityCaptureService::class.java)
        @Suppress("DEPRECATION")
        val info = context.packageManager.getServiceInfo(component, PackageManager.GET_META_DATA)
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE", info.permission)
        assertEquals(context.packageName+":capture",info.processName)
        @Suppress("DEPRECATION")
        val relay=context.packageManager.getServiceInfo(ComponentName(context,me.djyx.modularime.ai.AccessibilityCaptureRelayService::class.java),0)
        assertFalse(relay.exported);assertEquals(info.processName,relay.processName)
        val capability = context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
            .installedAccessibilityServiceList.single { it.resolveInfo.serviceInfo.name == component.className }
        assertEquals(AccessibilityServiceInfo.CAPABILITY_CAN_TAKE_SCREENSHOT, capability.capabilities)
        assertEquals(0, capability.eventTypes)
        assertEquals(0, capability.flags)
    }

    private fun requireEnabledService() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("accessibilityCapture") == "true")
        // UiAutomation otherwise suppresses the real service that this test needs to exercise.
        checkNotNull(InstrumentationRegistry.getInstrumentation()
            .getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES))
        InstrumentationRegistry.getInstrumentation().runOnMainSync {AccessibilityCaptureService.initialize(InstrumentationRegistry.getInstrumentation().targetContext)}
        val until = SystemClock.uptimeMillis() + 8_000
        while (!AccessibilityCaptureService.ready() && SystemClock.uptimeMillis() < until) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {AccessibilityCaptureService.initialize(InstrumentationRegistry.getInstrumentation().targetContext)}
            SystemClock.sleep(100)
        }
        assertTrue("Enable the screenshot service explicitly before running this test", AccessibilityCaptureService.ready())
    }

    @Test fun repeatedRealCapturesNeedNoConsentActivityAndStayBounded() {
        requireEnabledService()
        val inst = InstrumentationRegistry.getInstrumentation()
        val process=inst.targetContext.getSystemService(android.app.ActivityManager::class.java).runningAppProcesses
            .single {it.processName==inst.targetContext.packageName+":capture"}
        assertNotEquals("Screenshot service shares the IME/WebView process",android.os.Process.myPid(),process.pid)
        var launches = 0
        val context = object : ContextWrapper(inst.targetContext) {
            override fun getApplicationContext(): Context = this
            override fun startActivity(intent: Intent) { launches++ }
        }
        repeat(2) {
            val done = CountDownLatch(1)
            var result: Result<ByteArray>? = null
            inst.runOnMainSync {
                val token = ScreenCaptureBroker.begin(context, 0) { result = it; done.countDown() }
                val layout = ScreenCaptureBroker.beginLayout(token)!!
                assertTrue(ScreenCaptureBroker.layoutReady(token, layout, 0))
                assertTrue("Enabled accessibility must not wait for a projection permission", ScreenCaptureBroker.consumeWhenReady(token))
            }
            try {
                assertTrue("Actual screenshot timed out", done.await(10, TimeUnit.SECONDS))
                val jpeg = result!!.getOrThrow()
                try {
                    assertTrue(jpeg.size in 4..700*1024)
                    val bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
                    try { assertTrue(bitmap.width in 1..1280); assertTrue(bitmap.height in 1..1600) }
                    finally { bitmap.recycle() }
                } finally { jpeg.fill(0) }
                assertEquals("Repeated screenshots launched a projection confirmation", 0, launches)
            } finally { inst.runOnMainSync { ScreenCaptureBroker.cancel() } }
            SystemClock.sleep(700)
        }
    }

    @Test fun cancellationBeforeEditorGateNeverLaunchesOrDelivers() {
        requireEnabledService()
        val inst = InstrumentationRegistry.getInstrumentation()
        var launches = 0
        val delivered = CountDownLatch(1)
        val context = object : ContextWrapper(inst.targetContext) {
            override fun getApplicationContext(): Context = this
            override fun startActivity(intent: Intent) { launches++ }
        }
        inst.runOnMainSync {
            val token = ScreenCaptureBroker.begin(context) { it.getOrNull()?.fill(0); delivered.countDown() }
            ScreenCaptureBroker.cancel()
            assertFalse(ScreenCaptureBroker.consumeWhenReady(token))
        }
        assertFalse(delivered.await(600, TimeUnit.MILLISECONDS))
        assertEquals(0, launches)
    }
}
