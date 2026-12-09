package com.txgent.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

object Notifier {
    private const val CHANNEL = "txgent"

    fun init(ctx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            val existing = nm.getNotificationChannel(CHANNEL)
            if (existing == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "txgent", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
    }

    fun build(ctx: Context, title: String, text: String): Notification {
        val pi = PendingIntent.getActivity(
            ctx,
            0,
            Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(ctx, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(ctx)
        }
        return builder
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
    }

    fun show(ctx: Context, title: String, text: String) {
        init(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.notify(System.currentTimeMillis().toInt(), build(ctx, title, text))
    }
}
