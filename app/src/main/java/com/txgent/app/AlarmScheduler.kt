package com.txgent.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.util.Calendar

object AlarmScheduler {
    const val ACTION_ALARM = "com.txgent.app.ALARM"
    const val EXTRA_ID = "id"
    const val EXTRA_LABEL = "label"
    const val EXTRA_DAILY = "daily"

    private const val DAILY_ID = 999
    private const val ALARM_REQ_BASE = 1000

    private fun intent(ctx: Context, id: Int, label: String, daily: Boolean): PendingIntent {
        val i = Intent(ctx, AlarmReceiver::class.java).setAction(ACTION_ALARM)
        i.putExtra(EXTRA_ID, id)
        i.putExtra(EXTRA_LABEL, label)
        i.putExtra(EXTRA_DAILY, daily)
        return PendingIntent.getBroadcast(
            ctx,
            if (daily) DAILY_ID else ALARM_REQ_BASE + id,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun set(ctx: Context, pi: PendingIntent, atMillis: Long) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi)
        }
    }

    fun scheduleAlarm(ctx: Context, id: Int, label: String, hour: Int, minute: Int) {
        set(ctx, intent(ctx, id, label, false), timeOf(hour, minute))
    }

    fun scheduleDaily(ctx: Context) {
        val hour = Prefs.getInt("daily_hour", 5)
        val minute = Prefs.getInt("daily_minute", 0)
        set(ctx, intent(ctx, DAILY_ID, "Daily task", true), timeOf(hour, minute))
    }

    fun cancel(ctx: Context, id: Int) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(intent(ctx, id, "", false))
    }

    fun rescheduleAll(ctx: Context) {
        Prefs.init(ctx)
        val arr = AlarmStore.all()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            scheduleAlarm(ctx, o.optInt("id"), o.optString("label"), o.optInt("hour"), o.optInt("minute"))
        }
        scheduleDaily(ctx)
    }

    private fun timeOf(hour: Int, minute: Int): Long {
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }
}
