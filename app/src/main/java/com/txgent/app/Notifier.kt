package com.txgent.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build

object Notifier {
    private const val CHANNEL = "txgent"
    private const val ALARM_CHANNEL = "txgent_alarms"

    fun init(ctx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "txgent", NotificationManager.IMPORTANCE_LOW)
                )
            }
            if (nm.getNotificationChannel(ALARM_CHANNEL) == null) {
                val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                nm.createNotificationChannel(
                    NotificationChannel(ALARM_CHANNEL, "txgent alarms", NotificationManager.IMPORTANCE_HIGH).apply {
                        enableVibration(true)
                        setSound(
                            sound,
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                    }
                )
            }
        }
    }

    private fun contentIntent(ctx: Context): PendingIntent =
        PendingIntent.getActivity(
            ctx,
            0,
            Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun buildFor(ctx: Context, channel: String, title: String, text: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(ctx, channel)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(ctx)
                .setPriority(Notification.PRIORITY_HIGH)
                .setDefaults(Notification.DEFAULT_ALL)
        }
        return builder
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(contentIntent(ctx))
            .setAutoCancel(true)
            .build()
    }

    fun build(ctx: Context, title: String, text: String): Notification =
        buildFor(ctx, CHANNEL, title, text)

    fun show(ctx: Context, title: String, text: String) {
        init(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.notify(System.currentTimeMillis().toInt(), buildFor(ctx, CHANNEL, title, text))
    }

    fun showAlarm(ctx: Context, title: String, text: String) {
        init(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.notify(System.currentTimeMillis().toInt(), buildFor(ctx, ALARM_CHANNEL, title, text))
    }
}
