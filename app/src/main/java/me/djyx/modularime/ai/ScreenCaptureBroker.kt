package me.djyx.modularime.ai

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.lang.ref.WeakReference

/**
 * One in-process, one-shot capture. All entry points and callbacks run on the main thread.
 *
 * The IME owns the editor/session/privacy binding. It must preserve the returned token while
 * the system consent activity covers the editor, then call [consumeWhenReady] only after
 * revalidating the original editor. It must also call [beginLayout] and then [layoutReady] once
 * the collapsed toolbar and host insets have settled. It must revalidate again in [begin]'s
 * result callback. Consent, editor focus, and layout readiness are independent capture gates.
 */
object ScreenCaptureBroker {
    internal const val EXTRA_TOKEN = "capture_generation"
    private val main = Handler(Looper.getMainLooper())
    private var generation = 0L
    private var pending: Pending? = null

    private class Pending(
        val token: Long,
        val context: Context,
        var excludeBottomPx: Int,
        val onReady: () -> Unit,
        val callback: (Result<ByteArray>) -> Unit,
    ) {
        var activity: WeakReference<Activity>? = null
        var permissionResolved = false
        var activityFinished = false
        var finishedAt = 0L
        var originalEditorReady = false
        var layoutRevision = 0L
        var layoutReady = false
        var layoutReadyAt = 0L
        var start: ((Int) -> Unit)? = null
        var stop: (() -> Unit)? = null
        var started = false
        var result: Result<ByteArray>? = null
        var timeout: Runnable? = null
        var scheduledStart: Runnable? = null
    }

    fun begin(
        context: Context,
        excludeBottomPx: Int = 0,
        allowAccessibility: Boolean = true,
        onReady: () -> Unit = {},
        onResult: (Result<ByteArray>) -> Unit,
    ): Long {
        requireMainThread()
        cancel()
        AccessibilityCaptureService.initialize(context)
        val request = Pending(generation, context.applicationContext, excludeBottomPx.coerceAtLeast(0), onReady, onResult)
        pending = request
        if (allowAccessibility && AccessibilityCaptureService.ready()) {
            request.permissionResolved = true
            request.activityFinished = true
            armTimeout(request, 10_000L, "未能完成无障碍截图，请重试")
            request.start = { bottom ->
                try {
                    request.stop = AccessibilityCaptureService.request(bottom) { complete(request.token, it) }
                } catch (_: Exception) {
                    complete(request.token, Result.failure(ScreenCaptureException("无障碍截图服务未连接，请检查系统设置")))
                }
            }
            // Both editor and layout gates apply even when no projection consent window is needed.
            return request.token
        }
        armTimeout(request, 60_000L, "屏幕授权已超时，请重试")
        try {
            request.context.startActivity(Intent(request.context, ScreenCaptureActivity::class.java)
                .putExtra(EXTRA_TOKEN, request.token)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        } catch (_: Exception) {
            complete(request.token, Result.failure(ScreenCaptureException("无法打开系统截图授权，请重试")))
        }
        return request.token
    }

    fun isPending(token: Long): Boolean {
        requireMainThread()
        return pending?.token == token
    }

    /** True only once the single frame has been requested; layout updates no longer affect it. */
    fun isCapturing(token: Long): Boolean {
        requireMainThread()
        return pending?.let { it.token == token && it.started } == true
    }

    /** The permission window must finish taking focus before the IME prepares another layout. */
    fun readyForLayout(token: Long): Boolean {
        requireMainThread()
        return pending?.let {
            it.token == token && !it.started && it.permissionResolved && it.activityFinished && it.start != null
        } == true
    }

    /**
     * Starts a new collapsed-layout confirmation. Pass the returned revision to [layoutReady]
     * from the animation/layout callback. Calling again invalidates that previous callback.
     * A finished or already capturing request returns null without changing/stopping anything.
     */
    fun beginLayout(token: Long): Long? {
        requireMainThread()
        val request = pending?.takeIf { it.token == token && !it.started } ?: return null
        invalidateLayout(request)
        return request.layoutRevision
    }

    /**
     * Reports measured screen pixels below the settled toolbar's top, including bottom insets.
     * Call only after the collapse animation and subsequent layout frames have completed.
     *
     * False means stale revision, unfinished permission UI, invalid size, or a finished/started
     * request. Retry a new layout confirmation after returning to the original editor only while
     * [isPending] is true and [isCapturing] is false; do not restart an animation already in flight.
     */
    fun layoutReady(token: Long, revision: Long, excludeBottomPx: Int): Boolean {
        requireMainThread()
        val request = pending?.takeIf {
            it.token == token && !it.started && revision > 0 && it.layoutRevision == revision &&
                it.permissionResolved && it.activityFinished
        } ?: return false
        if (excludeBottomPx < 0) return false
        if (!request.layoutReady || request.excludeBottomPx != excludeBottomPx) {
            cancelScheduledStart(request)
            request.excludeBottomPx = excludeBottomPx
            request.layoutReady = true
            request.layoutReadyAt = SystemClock.uptimeMillis()
        }
        maybeStart(request)
        if (request.originalEditorReady) request.result?.let { deliver(request, it) }
        return true
    }

    /**
     * Called by the IME after revalidating the original editor. Layout must be confirmed separately.
     * Failures are delivered even without this call, so denial cannot leave a spinner pending.
     */
    fun consumeWhenReady(token: Long): Boolean {
        requireMainThread()
        val request = pending?.takeIf { it.token == token && it.permissionResolved } ?: return false
        request.originalEditorReady = true
        maybeStart(request)
        if (request.layoutReady) request.result?.let { deliver(request, it) }
        return true
    }

    /** Drops the callback, wipes any retained JPEG, and immediately ends capture/permission UI. */
    fun cancel() {
        requireMainThread()
        generation++
        val request = pending ?: return
        pending = null
        request.result?.getOrNull()?.fill(0)
        release(request)
    }

    internal fun activityStarted(token: Long, activity: Activity): Boolean {
        requireMainThread()
        val request = pending?.takeIf { it.token == token } ?: return false
        if (request.started) return false
        invalidateLayout(request)
        request.activityFinished = false
        request.finishedAt = 0L
        request.activity = WeakReference(activity)
        return true
    }

    internal fun permissionGranted(token: Long): Boolean {
        requireMainThread()
        val request = pending?.takeIf { it.token == token } ?: return false
        request.permissionResolved = true
        armTimeout(request, 15_000L, "未能返回原输入框，已取消截图")
        return true
    }

    internal fun activityFinished(token: Long) {
        requireMainThread()
        val request = pending?.takeIf { it.token == token } ?: return
        request.activity = null
        request.activityFinished = true
        request.finishedAt = SystemClock.uptimeMillis()
        maybeStart(request)
        notifyReady(request)
    }

    internal fun attachService(token: Long, start: (Int) -> Unit, stop: () -> Unit): Boolean {
        requireMainThread()
        val request = pending?.takeIf { it.token == token && !it.started } ?: return false
        request.start = start
        request.stop = stop
        maybeStart(request)
        notifyReady(request)
        return true
    }

    private fun notifyReady(request: Pending) {
        // Some OEMs keep the original IME window alive underneath consent and send
        // no new onStartInputView. Resume explicitly, still revalidating editor/layout.
        main.post {
            if (pending === request && request.permissionResolved && request.activityFinished && !request.started)
                request.onReady()
        }
    }

    internal fun complete(token: Long, result: Result<ByteArray>) {
        requireMainThread()
        val request = pending?.takeIf { it.token == token }
        if (request == null) {
            result.getOrNull()?.fill(0)
            return
        }
        if (result.isFailure || (request.originalEditorReady && request.layoutReady)) deliver(request, result)
        else {
            request.result?.getOrNull()?.fill(0)
            request.result = result
        }
    }

    private fun maybeStart(request: Pending) {
        if (request.started || request.scheduledStart != null || request.start == null ||
            !request.activityFinished || !request.originalEditorReady || !request.permissionResolved || !request.layoutReady) return
        val layoutRevision = request.layoutRevision
        val action = Runnable {
            request.scheduledStart = null
            if (pending !== request || request.started || !request.permissionResolved ||
                !request.activityFinished || !request.originalEditorReady || !request.layoutReady ||
                request.layoutRevision != layoutRevision) return@Runnable
            request.started = true
            // Freeze the final measured crop only now, never when the projection service attaches.
            request.start?.invoke(request.excludeBottomPx)
        }
        request.scheduledStart = action
        // Preserve the consent-window settling delay and allow the final layout report to render.
        val readyAt = maxOf(request.finishedAt + 350L, request.layoutReadyAt + 32L)
        main.postDelayed(action, (readyAt - SystemClock.uptimeMillis()).coerceAtLeast(0L))
    }

    private fun invalidateLayout(request: Pending) {
        cancelScheduledStart(request)
        request.layoutRevision++
        request.layoutReady = false
        request.layoutReadyAt = 0L
        request.originalEditorReady = false
        request.result?.getOrNull()?.fill(0)
        request.result = null
    }

    private fun cancelScheduledStart(request: Pending) {
        request.scheduledStart?.let(main::removeCallbacks)
        request.scheduledStart = null
    }

    private fun armTimeout(request: Pending, delayMs: Long, message: String) {
        request.timeout?.let(main::removeCallbacks)
        request.timeout = Runnable {
            complete(request.token, Result.failure(ScreenCaptureException(message)))
        }.also { main.postDelayed(it, delayMs) }
    }

    private fun deliver(request: Pending, result: Result<ByteArray>) {
        if (pending !== request) { result.getOrNull()?.fill(0); return }
        pending = null
        request.result = null
        release(request)
        main.post {
            if (generation == request.token) request.callback(result)
            else result.getOrNull()?.fill(0)
        }
    }

    private fun release(request: Pending) {
        request.timeout?.let(main::removeCallbacks)
        cancelScheduledStart(request)
        request.activity?.get()?.finish()
        request.activity = null
        request.stop?.invoke()
        request.start = null
        request.stop = null
    }

    private fun requireMainThread() = check(Looper.myLooper() == Looper.getMainLooper())
}

class ScreenCaptureException(message: String) : Exception(message)
