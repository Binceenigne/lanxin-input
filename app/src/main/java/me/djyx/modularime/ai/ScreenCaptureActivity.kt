package me.djyx.modularime.ai

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager

/** An explicit system MediaProjection consent prompt for every individual screenshot. */
class ScreenCaptureActivity : Activity() {
    private var token = -1L
    private var granted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        token = intent.getLongExtra(ScreenCaptureBroker.EXTRA_TOKEN, -1L)
        if (!ScreenCaptureBroker.activityStarted(token, this)) { finish(); return }
        granted = savedInstanceState?.getBoolean("granted") ?: false
        if (savedInstanceState != null) return
        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            // The IME binds this request to the currently visible editor. Do not offer another app.
            val permission = if (Build.VERSION.SDK_INT >= 34)
                manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            else manager.createScreenCaptureIntent()
            startActivityForResult(permission, REQUEST_CAPTURE)
        } catch (_: Exception) {
            fail("系统不支持本次截图，请重试")
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("granted", granted)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("The platform Activity result API remains available on the minimum supported SDK")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CAPTURE) return
        if (resultCode != RESULT_OK || data == null) { fail("已取消屏幕授权，未上传截图"); return }
        if (!ScreenCaptureBroker.permissionGranted(token)) { finish(); return }
        granted = true
        try {
            // Start while this user-authorized Activity is still foreground; the service delays
            // actual capture until this Activity is destroyed and the original editor is verified.
            startForegroundService(Intent(this, ScreenCaptureService::class.java)
                .putExtra(ScreenCaptureBroker.EXTRA_TOKEN, token)
                .putExtra(ScreenCaptureService.EXTRA_PERMISSION, data)
                .putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode))
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        } catch (_: Exception) {
            fail("无法启动系统截图服务，请重试")
        }
    }

    override fun onDestroy() {
        if (isFinishing && granted) ScreenCaptureBroker.activityFinished(token)
        else if (isFinishing && ScreenCaptureBroker.isPending(token))
            ScreenCaptureBroker.complete(token, Result.failure(ScreenCaptureException("已取消屏幕授权，未上传截图")))
        super.onDestroy()
    }

    private fun fail(message: String) {
        ScreenCaptureBroker.complete(token, Result.failure(ScreenCaptureException(message)))
        finish()
    }

    private companion object { const val REQUEST_CAPTURE = 41 }
}
