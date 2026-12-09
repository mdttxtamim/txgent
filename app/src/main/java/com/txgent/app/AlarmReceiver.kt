package com.txgent.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        Prefs.init(ctx)
        AgentEngine.init(ctx)
        Notifier.init(ctx)

        val daily = intent.getBooleanExtra(AlarmScheduler.EXTRA_DAILY, false)
        val label = intent.getStringExtra(AlarmScheduler.EXTRA_LABEL) ?: "txgent alarm"
        val id = intent.getIntExtra(AlarmScheduler.EXTRA_ID, -1)

        if (daily) {
            // Re-arm for tomorrow first, so the chain never breaks.
            AlarmScheduler.scheduleDaily(ctx)
            runDailyTask(ctx)
            return
        }

        // One-shot Android alarm: re-arm the same alarm for tomorrow.
        val arr = AlarmStore.all()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optInt("id", -1) == id) {
                AlarmScheduler.scheduleAlarm(
                    ctx, id, o.optString("label", label),
                    o.optInt("hour", 7), o.optInt("minute", 0)
                )
                break
            }
        }
        Notifier.showAlarm(ctx, "txgent alarm", label)
    }

    private fun runDailyTask(ctx: Context) {
        val pending = goAsync()
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "txgent:daily")
        lock.acquire(120_000L)

        Notifier.show(ctx, "txgent daily", "Daily task running…")

        Thread {
            try {
                val prompt = Prefs.getString("daily_prompt", "Write one short useful tip for today.")
                val result = AgentEngine.generate(
                    "Requested daily task: $prompt\nReply with a concise note in the user's language.",
                    "You are txgent. Produce a short, self-contained note only."
                )
                val text = result.getOrElse { "Daily task failed: ${it.message}" }
                NotesStore.add("Daily • $text")
                Handler(Looper.getMainLooper()).post {
                    Notifier.show(ctx, "txgent daily", text.take(180))
                    UiBus.emit("notes", NotesStore.all().toString())
                }
            } finally {
                if (lock.isHeld) lock.release()
                pending.finish()
            }
        }.start()
    }
}
