package com.deepy.pet.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.deepy.pet.MainActivity
import com.deepy.pet.R
import com.deepy.pet.data.PetPrefs

/** Keeps the pet alive and owns the single [PetOverlayEngine] for this process. */
class PetOverlayService : Service() {
    companion object {
        private const val CHANNEL_ID = "pet_overlay"
        private const val NOTIF_ID = 1001
        private const val ACTION_STOP = "com.deepy.pet.action.STOP_OVERLAY"

        @Volatile private var appForeground = false
        private var active: PetOverlayEngine? = null

        fun start(context: Context) {
            if (!PetPrefs(context).overlayEnabled) return
            val intent = Intent(context, PetOverlayService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PetOverlayService::class.java))
        }

        fun refresh(context: Context) {
            val engine = active
            if (engine != null) {
                engine.refresh()
            } else if (PetPrefs(context).overlayEnabled) {
                start(context)
            }
        }

        fun setAppForeground(context: Context, foreground: Boolean) {
            appForeground = foreground
            active?.setAppForeground(foreground)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            PetPrefs(this).overlayEnabled = false
            active?.destroy()
            active = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundCompat()
        if (!PetPrefs(this).overlayEnabled) {
            active?.destroy()
            active = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (active == null) {
            val engine = PetOverlayEngine(this)
            active = engine
            engine.setAppForeground(appForeground)
            engine.start()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        active?.destroy()
        active = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        active?.onConfigurationChanged()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, PetOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_whale)
            .setContentTitle("小鲸鱼桌宠")
            .setContentText("小鲸鱼正在桌面悬浮")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, "打开设置", open)
            .addAction(0, "关闭悬浮", stop)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(CHANNEL_ID, "小鲸鱼悬浮", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "悬浮桌宠运行时的常驻通知"
                    setShowBadge(false)
                    enableLights(false)
                    enableVibration(false)
                    setSound(null, null)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }
}
