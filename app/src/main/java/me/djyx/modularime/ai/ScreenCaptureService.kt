package me.djyx.modularime.ai

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import me.djyx.modularime.R
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min
import kotlin.math.roundToInt

/** One virtual display, one frame, no persistence, no network, and no service restart. */
class ScreenCaptureService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = HandlerThread("OneShotScreenCapture")
    private lateinit var imageHandler: Handler
    private var token = -1L
    private var excludeBottomPx = 0
    private var capturePortrait: Boolean? = null
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private val frameClaimed = AtomicBoolean(false)
    @Volatile private var finished = false
    private val frameTimeout = Runnable { finishCapture(Result.failure(ScreenCaptureException("未收到可用画面，请返回原应用重试"))) }
    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            if (!finished) finishCapture(Result.failure(ScreenCaptureException("系统已停止截图，未上传图片")))
        }
        override fun onCapturedContentResize(width: Int, height: Int) {
            // A one-shot request never recreates/reuses a projection on rotation or source changes.
            // The original editor must be revalidated through a fresh user-authorized request.
            if (display != null && width > 0 && height > 0) {
                if (capturePortrait != (width <= height))
                    finishCapture(Result.failure(ScreenCaptureException("屏幕方向已变化，请重新截图")))
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        worker.start()
        imageHandler = Handler(worker.looper)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "一次性屏幕截图", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "智能回复单次截图时显示，完成或取消后立即停止" })
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val requestedToken = intent?.getLongExtra(ScreenCaptureBroker.EXTRA_TOKEN, -1L) ?: -1L
        if (intent?.action == ACTION_CANCEL) {
            if (requestedToken == token) finishCapture(Result.failure(ScreenCaptureException("已取消截图，未上传图片")))
            return START_NOT_STICKY
        }
        if (token != -1L) return START_NOT_STICKY
        token = requestedToken
        try {
            startCaptureForeground()
            if (!ScreenCaptureBroker.isPending(token)) { abort(); return START_NOT_STICKY }
            @Suppress("DEPRECATION")
            val permission = if (Build.VERSION.SDK_INT >= 33)
                intent?.getParcelableExtra(EXTRA_PERMISSION, Intent::class.java)
            else intent?.getParcelableExtra(EXTRA_PERMISSION)
            if (permission == null || intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) != Activity.RESULT_OK) {
                finishCapture(Result.failure(ScreenCaptureException("截图授权已失效，请重新授权")))
                return START_NOT_STICKY
            }
            projection = getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, permission)
            projection?.registerCallback(projectionCallback, main)
            val crop = ScreenCaptureBroker.attachService(token, ::captureOneFrame, ::abort)
            if (crop == null) abort() else excludeBottomPx = crop
        } catch (_: Exception) {
            finishCapture(Result.failure(ScreenCaptureException("系统拒绝本次截图，请重新授权")))
        }
        return START_NOT_STICKY
    }

    private fun startCaptureForeground() {
        val cancel = PendingIntent.getService(this, token.toInt(), Intent(this, ScreenCaptureService::class.java)
            .setAction(ACTION_CANCEL).putExtra(ScreenCaptureBroker.EXTRA_TOKEN, token),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("智能回复截图")
            .setContentText("仅截取当前屏幕一次，完成后立即停止")
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "取消", cancel).build())
        if (Build.VERSION.SDK_INT >= 31) notification.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(NOTIFICATION_ID, notification.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(NOTIFICATION_ID, notification.build())
    }

    private fun captureOneFrame() {
        if (finished || display != null || !ScreenCaptureBroker.isPending(token)) return
        try {
            val (screenWidth, screenHeight) = screenSize()
            capturePortrait = screenWidth <= screenHeight
            val (width, height) = ScreenCaptureImage.boundedSize(screenWidth, screenHeight)
            val bottom = (excludeBottomPx.toDouble() * height / screenHeight).roundToInt()
            val imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            reader = imageReader
            imageReader.setOnImageAvailableListener({ source ->
                if (finished) return@setOnImageAvailableListener
                val image = try { source.acquireLatestImage() } catch (_: Exception) { null }
                    ?: return@setOnImageAvailableListener
                if (!frameClaimed.compareAndSet(false, true)) { image.close(); return@setOnImageAvailableListener }
                var bitmap: Bitmap? = null
                try {
                    bitmap = image.use { copyFrame(it) }
                    // Release projection before JPEG encoding; no further frames are captured.
                    main.post { releaseProjection() }
                    if (finished) return@setOnImageAvailableListener
                    val jpeg = ScreenCaptureImage.jpeg(bitmap, bottom)
                    main.post { finishCapture(Result.success(jpeg)) }
                } catch (_: Exception) {
                    main.post { finishCapture(Result.failure(ScreenCaptureException("画面为空、受系统保护或无法读取，未上传截图"))) }
                } finally {
                    bitmap?.let { it.eraseColor(Color.TRANSPARENT); it.recycle() }
                }
            }, imageHandler)
            main.postDelayed(frameTimeout, 5_000L)
            display = projection?.createVirtualDisplay("OneShotSmartReply", width, height,
                resources.configuration.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.surface, null, main)
            if (display == null) finishCapture(Result.failure(ScreenCaptureException("系统未能创建截图画面，请重试")))
        } catch (_: Exception) {
            finishCapture(Result.failure(ScreenCaptureException("无法读取本次画面，请重新授权")))
        }
    }

    private fun copyFrame(image: Image): Bitmap {
        val plane = image.planes.first()
        check(plane.pixelStride == 4)
        val rowBytes = image.width * 4
        val pixels = ByteArray(rowBytes * image.height)
        try {
            val buffer = plane.buffer
            for (row in 0 until image.height) {
                buffer.position(row * plane.rowStride)
                buffer.get(pixels, row * rowBytes, rowBytes)
            }
            val bitmap = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
            try {
                bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(pixels))
                return bitmap
            } catch (error: Exception) {
                bitmap.eraseColor(Color.TRANSPARENT); bitmap.recycle()
                throw error
            }
        } finally { pixels.fill(0) }
    }

    private fun screenSize(): Pair<Int, Int> {
        val manager = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= 30) manager.maximumWindowMetrics.bounds.let { it.width() to it.height() }
        else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            manager.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels to metrics.heightPixels
        }
    }

    private fun finishCapture(result: Result<ByteArray>) {
        if (finished) { result.getOrNull()?.fill(0); return }
        finished = true
        main.removeCallbacks(frameTimeout)
        releaseProjection()
        stopForeground(STOP_FOREGROUND_REMOVE)
        ScreenCaptureBroker.complete(token, result)
        stopSelf()
    }

    private fun abort() {
        if (finished) return
        finished = true
        main.removeCallbacks(frameTimeout)
        releaseProjection()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releaseProjection() {
        display?.let { runCatching { it.release() } }; display = null
        reader?.let { runCatching { it.setOnImageAvailableListener(null, null); it.close() } }; reader = null
        projection?.let {
            runCatching { it.unregisterCallback(projectionCallback) }
            runCatching { it.stop() }
        }
        projection = null
    }

    override fun onDestroy() {
        if (!finished) finishCapture(Result.failure(ScreenCaptureException("截图服务已停止，未上传图片")))
        releaseProjection()
        main.removeCallbacks(frameTimeout)
        worker.quitSafely()
        super.onDestroy()
    }

    companion object {
        internal const val EXTRA_PERMISSION = "capture_permission"
        internal const val EXTRA_RESULT_CODE = "capture_result"
        private const val ACTION_CANCEL = "me.djyx.modularime.ai.CANCEL_SCREEN_CAPTURE"
        private const val CHANNEL_ID = "one_shot_screen_capture"
        private const val NOTIFICATION_ID = 7301
    }
}

/** Crops keyboard pixels before encoding. The caller retains ownership of the source bitmap. */
internal object ScreenCaptureImage {
    const val MAX_BYTES = 700 * 1024

    fun boundedSize(width: Int, height: Int): Pair<Int, Int> {
        require(width > 0 && height > 0)
        val scale = min(1.0, min(1280.0 / width, 1600.0 / height))
        return (width * scale).toInt().coerceAtLeast(1) to (height * scale).toInt().coerceAtLeast(1)
    }

    fun jpeg(source: Bitmap, excludeBottomPx: Int): ByteArray {
        val visibleHeight = source.height - excludeBottomPx.coerceAtLeast(0)
        require(visibleHeight >= 32) { "No visible app area" }
        val (width, height) = boundedSize(source.width, visibleHeight)
        var work = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            Canvas(work).drawBitmap(source, Rect(0, 0, source.width, visibleHeight),
                Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
            check(!mostlyBlack(work)) { "Blank or secure capture" }
            repeat(8) {
                val jpeg = WipingStream().use { output ->
                    check(work.compress(Bitmap.CompressFormat.JPEG, 70, output))
                    output.toByteArray()
                }
                if (jpeg.size <= MAX_BYTES) return jpeg
                jpeg.fill(0)
                val smaller = Bitmap.createScaledBitmap(work, (work.width * .82).toInt().coerceAtLeast(1),
                    (work.height * .82).toInt().coerceAtLeast(1), true)
                work.eraseColor(Color.TRANSPARENT); work.recycle(); work = smaller
            }
            throw ScreenCaptureException("截图压缩后仍过大，未上传图片")
        } finally { work.eraseColor(Color.TRANSPARENT); work.recycle() }
    }

    private fun mostlyBlack(bitmap: Bitmap): Boolean {
        var dark = 0
        var samples = 0
        // Ignore system bars: a secure window can be black while the status bar is still visible.
        for (y in bitmap.height / 10 until bitmap.height * 9 / 10 step (bitmap.height / 80).coerceAtLeast(1))
            for (x in bitmap.width / 10 until bitmap.width * 9 / 10 step (bitmap.width / 64).coerceAtLeast(1)) {
                val color = bitmap.getPixel(x, y)
                if (Color.alpha(color) <= 12 || maxOf(Color.red(color), Color.green(color), Color.blue(color)) <= 12) dark++
                samples++
            }
        return samples == 0 || dark.toDouble() / samples > .985
    }

    private class WipingStream : ByteArrayOutputStream() {
        override fun close() { buf.fill(0); reset(); super.close() }
    }
}
