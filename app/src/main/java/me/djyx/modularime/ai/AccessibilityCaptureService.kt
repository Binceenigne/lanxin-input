package me.djyx.modularime.ai

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Messenger
import android.os.Message
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import androidx.annotation.RequiresApi
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** User-enabled screenshot capability. No node/event/key retrieval, gestures, or network. */
class AccessibilityCaptureService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private class Shot(val callback: (Result<ByteArray>) -> Unit, val orientation: Int) {
        val cancelled = AtomicBoolean(false)
        var timeout: Runnable? = null
    }
    private var pending: Shot? = null

    override fun onServiceConnected() {
        // Screenshot-only services need no accessibility events or interaction flags.
        serviceInfo = serviceInfo.apply { eventTypes = 0; flags = 0 }
        CaptureProcessBridge.service=this;CaptureProcessBridge.publish()
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() { pending?.let { finish(it, Result.failure(ScreenCaptureException("截图已被系统中断，请重试"))) } }
    override fun onUnbind(intent: android.content.Intent?): Boolean {
        disconnect();return super.onUnbind(intent)
    }
    override fun onDestroy() { disconnect(); super.onDestroy() }

    private fun disconnect() {
        if(CaptureProcessBridge.service===this){CaptureProcessBridge.service=null;CaptureProcessBridge.publish()}
        pending?.let { finish(it, Result.failure(ScreenCaptureException("无障碍截图已断开，请在系统设置重新开启"))) }
    }

    @RequiresApi(30)
    internal fun capture(excludeBottomPx: Int, callback: (Result<ByteArray>) -> Unit): () -> Unit {
        check(Looper.myLooper() == Looper.getMainLooper())
        check(Build.VERSION.SDK_INT >= 30)
        pending?.let { finish(it, Result.failure(ScreenCaptureException("上一次截图已取消"))) }
        val shot = Shot(callback, resources.configuration.orientation)
        pending = shot
        shot.timeout = Runnable { finish(shot, Result.failure(ScreenCaptureException("无障碍截图超时，请重试"))) }
            .also { main.postDelayed(it, 5_000) }
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, encoder, object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    var software: Bitmap? = null
                    val encoded = runCatching {
                        result.hardwareBuffer.use { buffer ->
                            check(!shot.cancelled.get())
                            check(resources.configuration.orientation == shot.orientation)
                            val hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                                ?: throw ScreenCaptureException("无法读取截图")
                            try { software = hardware.copy(Bitmap.Config.ARGB_8888, true) }
                            finally { hardware.recycle() }
                        }
                        check(!shot.cancelled.get())
                        ScreenCaptureImage.jpeg(software ?: error("No screenshot"), excludeBottomPx)
                    }.recoverCatching { throw ScreenCaptureException("画面不可用或受系统保护，未上传截图") }
                    software?.let { it.eraseColor(android.graphics.Color.TRANSPARENT); it.recycle() }
                    main.post {
                        if (resources.configuration.orientation != shot.orientation) {
                            encoded.getOrNull()?.fill(0)
                            finish(shot, Result.failure(ScreenCaptureException("屏幕方向已变化，请重新截图")))
                        } else finish(shot, encoded)
                    }
                }
                override fun onFailure(errorCode: Int) {
                    val message = when (errorCode) {
                        ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "截图太频繁，请稍等再试"
                        ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "请在系统无障碍设置开启蓝心截图服务"
                        ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> "当前页面禁止截图，未上传图片"
                        else -> "系统未能完成无障碍截图，请重试"
                    }
                    main.post { finish(shot, Result.failure(ScreenCaptureException(message))) }
                }
            })
        } catch (_: Exception) {
            // Always deliver asynchronously: the broker must save its cancellation handle first.
            main.post { finish(shot, Result.failure(ScreenCaptureException("无障碍截图不可用，请检查系统服务状态"))) }
        }
        return {
            shot.cancelled.set(true)
            shot.timeout?.let(main::removeCallbacks)
            if (pending === shot) pending = null
        }
    }

    private fun finish(shot: Shot, result: Result<ByteArray>) {
        if (pending !== shot || shot.cancelled.get()) { result.getOrNull()?.fill(0); return }
        pending = null
        shot.cancelled.set(true)
        shot.timeout?.let(main::removeCallbacks)
        shot.callback(result)
    }

    companion object {
        // One lazy encoder per process; late callbacks can still close buffers after unbinding.
        private val encoder = Executors.newSingleThreadExecutor()
        fun initialize(context:android.content.Context)=AccessibilityCaptureClient.initialize(context)
        fun ready() = AccessibilityCaptureClient.ready()
        fun status() = AccessibilityCaptureClient.status()
        const val STATE_CHANGED="me.djyx.modularime.CAPTURE_CONNECTION_CHANGED"
        internal fun request(excludeBottomPx: Int, callback: (Result<ByteArray>) -> Unit): () -> Unit {
            if (Build.VERSION.SDK_INT < 30) throw ScreenCaptureException("无障碍截图需要 Android 11 或更高版本")
            return AccessibilityCaptureClient.request(excludeBottomPx,callback)
        }
    }
}
