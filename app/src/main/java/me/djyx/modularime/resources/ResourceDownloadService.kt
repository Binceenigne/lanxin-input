package me.djyx.modularime.resources

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import me.djyx.modularime.R
import me.djyx.modularime.settings.MainActivity
import me.djyx.modularime.settings.ResourcePreparation

/** User-started dataSync foreground task survives leaving or recreating settings. */
class ResourceDownloadService : Service() {
    private val channel = "resource-downloads"
    private val notificationId = 7401
    private var started = false
    private var networkPolicy: ResourceNetworkPolicy? = null
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "downloadWifi") ResourcePreparation.networkChanged(rebind = true)
    }
    private val listener: () -> Unit = {
        if (started) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                getSystemService(NotificationManager::class.java).notify(notificationId, notification())
            } else if (ContextCompat.checkSelfPermission(this@ResourceDownloadService, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                getSystemService(NotificationManager::class.java).notify(notificationId, notification())
            }
            if (!ResourcePreparation.running) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
        }
    }
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, "离线资源下载", NotificationManager.IMPORTANCE_LOW))
        ResourcePreparation.listen(listener)
        networkPolicy = ResourceNetworkPolicy(this) { ResourcePreparation.networkChanged() }.also { it.start() }
        getSharedPreferences("preferences", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(preferenceListener)
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(notificationId, notification())
        if (intent?.action == "pause") {
            ResourcePreparation.pause(this); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
            return START_NOT_STICKY
        }
        ResourcePreparation.runDownloads(this)
        started = true
        if (!ResourcePreparation.running) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
        // Intent redelivery recovers a process death only when stored consent remains unpaused.
        return START_REDELIVER_INTENT
    }
    private fun notification(): Notification {
        val state = ResourcePreparation.json()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val pause = PendingIntent.getService(this, 1, Intent(this, ResourceDownloadService::class.java).setAction("pause"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val percent = state.optInt("percent", -1)
        val detail = if (state.optString("phase") == "paused") "已暂停，已保留下载断点" else state.optString("source").ifBlank { "先准备中文词库，再准备语法和离线语音" }
        return Notification.Builder(this, channel).setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("蓝心 · 准备离线资源").setContentText(detail).setContentIntent(open)
            .setProgress(100, percent.coerceAtLeast(0), percent < 0 || state.optString("phase") in setOf("ink", "waiting_wifi"))
            .setOnlyAlertOnce(true).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "暂停", pause).build()).build()
    }
    override fun onTimeout(startId: Int, fgsType: Int) {
        ResourcePreparation.pause(this); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }
    override fun onDestroy() {
        ResourcePreparation.remove(listener); networkPolicy?.close(); networkPolicy = null
        getSharedPreferences("preferences", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(preferenceListener)
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
