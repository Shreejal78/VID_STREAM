package com.example.auracast.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.auracast.AuraCastApp

/**
 * Foreground service hosting the MediaProjection session, persistent notification controls
 * (Stop, Mute/Unmute, Pause/Resume), and background lifecycle management.
 */
class MirrorForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val controller = AuraCastApp.from(this).sessionController
        when (intent?.action) {
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_DATA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra(EXTRA_DATA_INTENT)
                }

                if (resultCode != Activity.RESULT_OK || data == null) {
                    controller.reportFailure(
                        code = "PROJECTION_DENIED",
                        title = "Screen capture permission denied",
                        hint = "Tap Start Mirroring and allow screen recording when Android prompts you."
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }

                promoteToForeground(isMuted = false, isPaused = false)

                val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                val projection = mgr.getMediaProjection(resultCode, data)
                if (projection == null) {
                    controller.reportFailure(
                        code = "PROJECTION_NULL",
                        title = "Unable to acquire screen capture session",
                        hint = "Retry screen capture permission and ensure no other recorder is active."
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }

                controller.onProjectionGranted(projection) {
                    stopSelf()
                }
            }

            ACTION_STOP -> {
                controller.stopMirroring()
                stopSelf()
            }

            ACTION_TOGGLE_MUTE -> {
                val muted = controller.toggleMute()
                val paused = controller.uiState.value.isPaused
                updateNotification(muted, paused)
            }

            ACTION_TOGGLE_PAUSE -> {
                val paused = controller.togglePause()
                val muted = controller.uiState.value.isAudioMuted
                updateNotification(muted, paused)
            }
        }
        return START_NOT_STICKY
    }

    private fun promoteToForeground(isMuted: Boolean, isPaused: Boolean) {
        val notification = buildNotification(isMuted, isPaused)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(isMuted: Boolean, isPaused: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(isMuted, isPaused))
    }

    private fun buildNotification(isMuted: Boolean, isPaused: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, MirrorForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val muteIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, MirrorForegroundService::class.java).apply { action = ACTION_TOGGLE_MUTE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val pauseIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, MirrorForegroundService::class.java).apply { action = ACTION_TOGGLE_PAUSE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val muteLabel = getString(if (isMuted) R.string.notification_mirror_unmute else R.string.notification_mirror_mute)
        val pauseLabel = getString(if (isPaused) R.string.notification_mirror_resume else R.string.notification_mirror_pause)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_slideshow)
            .setContentTitle(getString(R.string.notification_mirror_title))
            .setContentText(if (isPaused) "Stream paused — tap Resume to continue" else "Streaming display & audio to Windows")
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, muteLabel, muteIntent)
            .addAction(0, pauseLabel, pauseIntent)
            .addAction(0, getString(R.string.notification_mirror_stop), stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_mirror),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_mirror_desc)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        AuraCastApp.from(this).sessionController.onServiceDestroyed()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "auracast_mirror_session"
        const val NOTIFICATION_ID = 4829

        const val ACTION_START = "com.example.auracast.action.START"
        const val ACTION_STOP = "com.example.auracast.action.STOP"
        const val ACTION_TOGGLE_MUTE = "com.example.auracast.action.TOGGLE_MUTE"
        const val ACTION_TOGGLE_PAUSE = "com.example.auracast.action.TOGGLE_PAUSE"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_DATA_INTENT = "extra_data_intent"

        fun startWithProjection(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, MirrorForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_DATA_INTENT, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, MirrorForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
