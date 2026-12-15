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
import com.deepy.pet.data.PetLibrary
import com.deepy.pet.data.PetPrefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Keeps the pet alive and owns the single [PetOverlayEngine] for this process. */
class PetOverlayService : Service() {
    companion object {
        private const val CHANNEL_ID = "pet_overlay"
        private const val NOTIF_ID = 1001
        private const val ACTION_STOP = "com.deepy.pet.action.STOP_OVERLAY"

        @Volatile private var appForeground = false
        private var active: PetOverlayEngine? = null
        private var lastNotifKey: String? = null
        @Volatile private var startRequested = false

        fun start(context: Context) {
            if (!PetPrefs(context).overlayEnabled) return
            if (startRequested || active != null) return
            startRequested = true
            val intent = Intent(context, PetOverlayService::class.java)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                startRequested = false
            }
        }

        fun stop(context: Context) {
            startRequested = false
            context.stopService(Intent(context, PetOverlayService::class.java))
        }

        /** Lightweight refresh by default; [reloadPack] forces a fresh decode (same-id replacement). */
        fun refresh(context: Context, reloadPack: Boolean = false) {
            val engine = active
            if (engine != null) {
                engine.refresh(reloadPack)
            } else if (PetPrefs(context).overlayEnabled) {
                start(context)
            }
        }

        fun setAppForeground(context: Context, foreground: Boolean) {
            appForeground = foreground
            active?.setAppForeground(foreground)
        }

        /** Updates the foreground notification after visibility, hidden time or pack errors change. */
        fun updateNotification(context: Context, packFailed: Boolean = false) {
            val engine = active ?: return
            val prefs = PetPrefs(context)
            val notification = buildNotification(context, prefs, packFailed)
            val key = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty() +
                "|" + notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            if (key == lastNotifKey) return
            lastNotifKey = key
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIF_ID, notification)
            }
        }

        private fun buildNotification(context: Context, prefs: PetPrefs, packFailed: Boolean): Notification {
            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val stop = PendingIntent.getService(
                context,
                1,
                Intent(context, PetOverlayService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val pack = runCatching { PetLibrary.load(context, prefs.packId) }.getOrNull()
            val failed = packFailed || (prefs.packId.isNotEmpty() && pack == null)
            val name = pack?.name?.takeIf { it.isNotBlank() }
                ?: PetLibrary.nameFor(context, prefs.packId).takeIf { it != prefs.packId }
                ?: context.getString(R.string.app_name)
            val now = System.currentTimeMillis()
            val content = when {
                failed -> context.getString(R.string.notif_pack_failed)
                prefs.hiddenAt(now) -> {
                    if (prefs.hiddenUntil >= PetPrefs.nextMidnight(now)) {
                        context.getString(R.string.notif_hidden_tomorrow)
                    } else {
                        context.getString(
                            R.string.notif_hidden_today,
                            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(prefs.hiddenUntil)),
                        )
                    }
                }
                else -> context.getString(R.string.notif_running)
            }
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_whale)
                .setContentTitle(name)
                .setContentText(content)
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .addAction(0, context.getString(R.string.notif_close_pet), stop)
                .build()
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            val prefs = PetPrefs(this)
            prefs.overlayEnabled = false
            prefs.pendingEnable = false
            prefs.unhide()
            active?.destroy()
            active = null
            startRequested = false
            lastNotifKey = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val prefs = PetPrefs(this)
        if (!prefs.overlayEnabled) {
            active?.destroy()
            active = null
            startRequested = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startRequested = true
        startForegroundCompat()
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
        startRequested = false
        lastNotifKey = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        active?.onConfigurationChanged()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundCompat() {
        val notification = buildNotification(this, PetPrefs(this), packFailed = false)
        lastNotifKey = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty() +
            "|" + notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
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

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(channel)
        }
    }
}
