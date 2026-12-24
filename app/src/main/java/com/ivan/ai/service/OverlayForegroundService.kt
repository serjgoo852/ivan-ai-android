package com.ivan.ai.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.Manifest
import androidx.core.content.ContextCompat
import android.os.Build
import android.os.IBinder
import com.ivan.ai.AppLanguage
import com.ivan.ai.MainActivity
import com.ivan.ai.R
import com.ivan.ai.ui.OverlayController

class OverlayForegroundService : Service() {

    private var overlayController: OverlayController? = null

    private val notesOverlayReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            when (intent?.action) {
                com.ivan.ai.plugins.ui.NotesScreenController.ACTION_HIDE_OVERLAY ->
                    runCatching { overlayController?.hideHandleForFullscreen() }
                        .onFailure { android.util.Log.w("IvanAI.Notes", "OVERLAY_HIDE_FOR_NOTES_FAILED", it) }
                com.ivan.ai.plugins.ui.NotesScreenController.ACTION_RESTORE_OVERLAY ->
                    runCatching { overlayController?.restoreHandleAfterFullscreen() }
                        .onFailure { android.util.Log.w("IvanAI.Notes", "OVERLAY_RESTORE_AFTER_NOTES_FAILED", it) }
            }
        }
    }

    private val languageChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            overlayController?.onLanguageChanged()
            createNotificationChannel()
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, createNotification())
        }
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.ivan.ai.AppLanguage.wrap(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        com.ivan.ai.plugins.timers.TimerEngine.initialize(this)
        overlayController = OverlayController(this)
        ContextCompat.registerReceiver(
            this,
            languageChangedReceiver,
            IntentFilter(ACTION_LANGUAGE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        ContextCompat.registerReceiver(
            this,
            notesOverlayReceiver,
            IntentFilter().apply {
                addAction(com.ivan.ai.plugins.ui.NotesScreenController.ACTION_HIDE_OVERLAY)
                addAction(com.ivan.ai.plugins.ui.NotesScreenController.ACTION_RESTORE_OVERLAY)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = createNotification()
        val hasAudioPermission =
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val foregroundTypes = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                if (hasAudioPermission) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            startForeground(NOTIFICATION_ID, notification, foregroundTypes)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasAudioPermission) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        val fullscreenVisibilityAction = intent?.action == ACTION_HIDE_HANDLE_FOR_FULLSCREEN ||
            intent?.action == ACTION_RESTORE_HANDLE_AFTER_FULLSCREEN
        if (!fullscreenVisibilityAction) overlayController?.showHandle()
        when (intent?.action) {
            OverlayImportContract.ACTION_IMPORT_URI -> {
                intent.data?.let { uri ->
                    overlayController?.importFile(
                        uri,
                        intent.getBooleanExtra(OverlayImportContract.EXTRA_IS_ACTIVATION, false),
                        intent.getBooleanExtra(OverlayImportContract.EXTRA_OPEN_CHAT_AFTER_IMPORT, false)
                    )
                }
                // Restore even for document imports and activation files. The panel may
                // have been hidden while the system picker was in the foreground.
                overlayController?.restorePanel()
            }
            OverlayImportContract.ACTION_RESTORE_PANEL -> overlayController?.restorePanel()
            ACTION_HIDE_HANDLE_FOR_FULLSCREEN -> overlayController?.hideHandleForFullscreen()
            ACTION_RESTORE_HANDLE_AFTER_FULLSCREEN -> overlayController?.restoreHandleAfterFullscreen()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        unregisterReceiver(languageChangedReceiver)
        unregisterReceiver(notesOverlayReceiver)
        overlayController?.destroy()
        overlayController = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                AppLanguage.wrap(this).getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle(AppLanguage.wrap(this).getString(R.string.notification_title))
                .setContentText(AppLanguage.wrap(this).getString(R.string.notification_text))
                .setSmallIcon(R.drawable.ic_notification_ivan)
                .setContentIntent(openAppIntent)
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(getString(R.string.notification_text))
                .setSmallIcon(R.drawable.ic_notification_ivan)
                .setContentIntent(openAppIntent)
                .setOngoing(true)
                .build()
        }
    }

    companion object {
        const val ACTION_LANGUAGE_CHANGED = "com.ivan.ai.action.LANGUAGE_CHANGED"
        const val ACTION_HIDE_HANDLE_FOR_FULLSCREEN = "com.ivan.ai.action.HIDE_HANDLE_FOR_FULLSCREEN"
        const val ACTION_RESTORE_HANDLE_AFTER_FULLSCREEN = "com.ivan.ai.action.RESTORE_HANDLE_AFTER_FULLSCREEN"
        private const val CHANNEL_ID = "ivan_ai_overlay"
        private const val NOTIFICATION_ID = 1001
    }
}
