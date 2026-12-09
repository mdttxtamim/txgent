package com.txgent.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        Prefs.init(ctx)
        AgentEngine.init(ctx)
        Notifier.init(ctx)

        val daily = intent.getBooleanExtra(AlarmScheduler.EXTRA_DAILY, false)
        val label = intent.getStringExtra(AlarmScheduler.EXTRA_LABEL) ?: "txgent alarm"
        Notifier.show(ctx, "txgent", label)

        if (daily) {
            // Re-arm for tomorrow first, so the chain never breaks.
            AlarmScheduler.scheduleDaily(ctx)
            val prompt = Prefs.getString("daily_prompt", "Write one short useful tip for today.")
            Thread {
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
            }.start()
        }
    }
}
