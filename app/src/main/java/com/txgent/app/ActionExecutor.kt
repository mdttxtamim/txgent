package com.txgent.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** Turns the JSON action list returned by Gemini into real device actions. */
object ActionExecutor {

    fun execute(commands: JSONArray, onDone: (JSONArray) -> Unit) {
        Handler(Looper.getMainLooper()).post {
            val logs = JSONArray()
            for (i in 0 until commands.length()) {
                val c = commands.optJSONObject(i) ?: continue
                val type = c.optString("type", "")
                try {
                    val detail = run(c)
                    logs.put("✓ $type${if (detail.isNotBlank()) ": $detail" else ""}")
                } catch (e: Exception) {
                    logs.put("✗ $type: ${e.message}")
                }
            }
            onDone(logs)
        }
    }

    private fun run(c: JSONObject): String {
        val type = c.optString("type", "")
        return when (type) {
        "click" -> {
            svc().click(c.optInt("x"), c.optInt("y")); "(${c.optInt("x")}, ${c.optInt("y")})"
        }
        "long_click" -> {
            svc().longClick(c.optInt("x"), c.optInt("y")); "long press"
        }
        "swipe" -> {
            svc().swipe(
                c.optInt("x1"), c.optInt("y1"), c.optInt("x2"), c.optInt("y2"),
                c.optLong("ms", 400)
            ); "swipe"
        }
        "type" -> {
            val text = c.optString("text", "")
            if (svc().typeText(text)) "text set" else "no focused input"
        }
        "home" -> { svc().press(AccessibilityService.GLOBAL_ACTION_HOME); "home" }
        "back" -> { svc().press(AccessibilityService.GLOBAL_ACTION_BACK); "back" }
        "recents" -> { svc().press(AccessibilityService.GLOBAL_ACTION_RECENTS); "recents" }
        "notifications" -> {
            svc().press(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS); "notifications"
        }
        "quick_settings" -> {
            svc().press(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS); "quick settings"
        }
        "open_app" -> {
            val requested = c.optString("package", "")
            val pkg = resolvePackage(requested) ?: throw Exception("app not found: $requested")
            val ctx = appContext()
            val launch = ctx.packageManager.getLaunchIntentForPackage(pkg)
                ?: throw Exception("app not found: $pkg")
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(launch)
            pkg
        }
        "open_url" -> {
            openUrl(c.optString("url", "")); "opened"
        }
        "search" -> {
            val q = c.optString("q", "")
            openUrl("https://www.google.com/search?q=" + URLEncoder.encode(q, "UTF-8"))
            q
        }
        "note" -> {
            NotesStore.add(c.optString("text", "")); "saved"
        }
        "alarm" -> {
            val ctx = appContext()
            val label = c.optString("label", "Alarm")
            val hour = c.optInt("hour", 7)
            val minute = c.optInt("minute", 0)
            val id = AlarmStore.add(label, hour, minute)
            AlarmScheduler.scheduleAlarm(ctx, id, label, hour, minute)
            UiBus.emit("alarms", AlarmStore.all().toString())
            "$label ${hour}:${minute.toString().padStart(2, '0')}"
        }
        "wait" -> {
            Thread.sleep(c.optLong("ms", 500).coerceIn(0L, 10_000L)); "waited"
        }
        "toast" -> {
            UiBus.toast(appContext(), c.optString("text", "")); "toast"
        }
        else -> "unknown action: $type"
        }
    }

    private fun svc(): TxAgentAccessibilityService =
        TxAgentAccessibilityService.instance
            ?: throw Exception("Accessibility service is not enabled")

    private fun appContext() = TxApp.context
        ?: throw Exception("App context unavailable")

    private fun openUrl(url: String) {
        val clean = url.trim()
        if (clean.isBlank()) throw Exception("empty url")
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            throw Exception("url must start with http(s)://")
        }
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(clean)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext().startActivity(i)
    }

    private fun resolvePackage(input: String): String? {
        val raw = input.trim()
        if (raw.contains('.')) return raw
        return when (raw.lowercase()) {
            "messenger" -> "com.facebook.orca"
            "facebook" -> "com.facebook.katana"
            "chrome", "browser" -> "com.android.chrome"
            "whatsapp" -> "com.whatsapp"
            "youtube" -> "com.google.android.youtube"
            "gmail", "email" -> "com.google.android.gm"
            "maps" -> "com.google.android.apps.maps"
            "instagram" -> "com.instagram.android"
            "telegram" -> "org.telegram.messenger"
            "settings" -> "com.android.settings"
            "phone", "dialer" -> "com.android.dialer"
            "camera" -> "com.android.camera"
            else -> null
        }
    }
}
