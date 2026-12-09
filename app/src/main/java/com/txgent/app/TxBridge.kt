package com.txgent.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.webkit.JavascriptInterface
import androidx.core.app.NotificationManagerCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** JavaScript bridge exposed to the HTML/CSS/JS UI as window.TxAgent. */
class TxBridge(private val context: Context) {
    private val app get() = context.applicationContext

    @JavascriptInterface
    fun getStatus(): String {
        val o = JSONObject()
        o.put("accessibility", TxAgentAccessibilityService.instance != null)
        o.put("overlay", Settings.canDrawOverlays(app))
        o.put("notifications", NotificationManagerCompat.from(app).areNotificationsEnabled())
        o.put("keys", AgentEngine.getKeys().count { it.isNotBlank() })
        o.put("keySlots", 6)
        o.put("mode", AgentEngine.getMode())
        o.put("profiles", AgentEngine.getProfiles())
        o.put("model", AgentEngine.getModel())
        o.put("activeKey", AgentEngine.activeIndex() + 1)
        o.put("dailyHour", Prefs.getInt("daily_hour", 5))
        o.put("dailyMinute", Prefs.getInt("daily_minute", 0))
        o.put("dailyPrompt", Prefs.getString("daily_prompt", ""))
        o.put("notes", NotesStore.all().length())
        o.put("alarms", AlarmStore.all().length())
        return o.toString()
    }

    @JavascriptInterface
    fun setKeys(json: String) {
        val arr = try {
            JSONArray(json)
        } catch (e: Exception) {
            JSONArray()
        }
        val list = (0 until arr.length()).map { arr.optString(it, "").trim() }
        AgentEngine.setKeys(list)
        UiBus.toast(app, "Gemini keys saved: ${list.count { it.isNotBlank() }}")
        refresh()
    }

    @JavascriptInterface
    fun setModel(model: String) {
        AgentEngine.setModel(model)
        refresh()
    }

    @JavascriptInterface
    fun setMode(mode: String) {
        AgentEngine.setMode(mode)
        refresh()
    }

    @JavascriptInterface
    fun getProfiles(): String = AgentEngine.getProfiles()

    @JavascriptInterface
    fun setProfiles(raw: String) {
        AgentEngine.setProfiles(raw)
        UiBus.toast(app, "Custom API profiles saved")
        refresh()
    }

    @JavascriptInterface
    fun copyText(text: String) {
        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("txgent", text))
        UiBus.toast(app, "Copied")
    }

    @JavascriptInterface
    fun testKeys() {
        Thread {
            UiBus.emit("keys", AgentEngine.keyStatus())
        }.start()
    }

    @JavascriptInterface
    fun requestAccessibility() {
        UiBus.toast(app, "Enable txgent in Accessibility settings")
        app.startActivity(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    @JavascriptInterface
    fun requestNotifications() {
        try {
            app.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            UiBus.toast(app, "Notification settings খোলা যায়নি")
        }
        refresh()
    }

    @JavascriptInterface
    fun requestOverlay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(app)) {
            app.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${app.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } else {
            UiBus.toast(app, "Overlay permission already granted")
        }
        refresh()
    }

    @JavascriptInterface
    fun startOverlay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(app)) {
            requestOverlay()
            return
        }
        val i = Intent(app, OverlayService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) app.startForegroundService(i)
        else app.startService(i)
        UiBus.toast(app, "Floating panel started")
    }

    @JavascriptInterface
    fun stopOverlay() {
        app.stopService(Intent(app, OverlayService::class.java))
        UiBus.toast(app, "Floating panel stopped")
    }

    @JavascriptInterface
    fun collapseOverlay() {
        OverlayService.collapseCurrent()
    }

    @JavascriptInterface
    fun runTask(text: String) {
        if (text.isBlank()) return
        UiBus.emit("busy", "true")
        Thread {
            val system = """
You are txgent, an AI agent running on the user's Android phone. The user gives a task in plain language.
Reply with ONLY minified JSON, no markdown fences:
{"reply":"short message to the user","actions":[{"type":"..."}]}
Supported action objects (use only these):
{"type":"open_app","package":"com.package.name"}
{"type":"open_url","url":"https://..."}
{"type":"search","q":"google query"}
{"type":"click","x":100,"y":200}
{"type":"long_click","x":100,"y":200}
{"type":"swipe","x1":100,"y1":600,"x2":100,"y2":200,"ms":400}
{"type":"type","text":"..."}
{"type":"home"} {"type":"back"} {"type":"recents"} {"type":"notifications"} {"type":"quick_settings"}
{"type":"note","text":"..."}
{"type":"alarm","label":"...","hour":7,"minute":30}
{"type":"wait","ms":500}
{"type":"toast","text":"..."}
Rules: coordinates are screen pixels in the current orientation. For typing, an input must already be focused (use a click action first). Do not invent coordinates if you cannot see the screen; explain in reply instead. Never claim an action succeeded unless you emitted it. Keep actions minimal and safe.
""".trimIndent()

            val result = AgentEngine.generate(text, system)
            if (result.isFailure) {
                val err = JSONObject()
                    .put("reply", "All API endpoints failed: ${result.exceptionOrNull()?.message}")
                    .put("actions", JSONArray())
                    .put("logs", JSONArray().put("failover exhausted"))
                UiBus.emit("result", err.toString())
                UiBus.emit("busy", "false")
                return@Thread
            }

            var raw = result.getOrThrow().trim()
            if (raw.startsWith("```")) {
                raw = raw.substringAfter("```json").substringBefore("```").trim()
                if (raw.isBlank()) raw = result.getOrThrow().substringAfter("```").substringBefore("```").trim()
            }
            val parsed = try {
                JSONObject(raw)
            } catch (e: Exception) {
                JSONObject().put("reply", result.getOrThrow()).put("actions", JSONArray())
            }

            val actions = parsed.optJSONArray("actions") ?: JSONArray()
            ActionExecutor.execute(actions) { logs ->
                parsed.put("logs", logs)
                UiBus.emit("result", parsed.toString())
                UiBus.emit("notes", NotesStore.all().toString())
                UiBus.emit("alarms", AlarmStore.all().toString())
                UiBus.emit("busy", "false")
            }
        }.start()
    }

    @JavascriptInterface
    fun getNotes(): String = NotesStore.all().toString()

    @JavascriptInterface
    fun clearNotes() {
        NotesStore.clear()
        UiBus.emit("notes", "[]")
    }

    @JavascriptInterface
    fun saveNote(text: String) {
        if (text.isBlank()) return
        NotesStore.add(text)
        UiBus.emit("notes", NotesStore.all().toString())
    }

    @JavascriptInterface
    fun setDaily(hour: Int, minute: Int, prompt: String) {
        Prefs.putInt("daily_hour", hour.coerceIn(0, 23))
        Prefs.putInt("daily_minute", minute.coerceIn(0, 59))
        Prefs.putString("daily_prompt", prompt)
        AlarmScheduler.scheduleDaily(app)
        UiBus.toast(app, "Daily task scheduled")
        refresh()
    }

    @JavascriptInterface
    fun getAlarms(): String = AlarmStore.all().toString()

    @JavascriptInterface
    fun setAlarm(label: String, hour: Int, minute: Int) {
        val id = AlarmStore.add(label, hour, minute)
        AlarmScheduler.scheduleAlarm(app, id, label, hour, minute)
        UiBus.emit("alarms", AlarmStore.all().toString())
        UiBus.toast(app, "Alarm set")
        refresh()
    }

    @JavascriptInterface
    fun cancelAlarm(id: Int) {
        AlarmStore.remove(id)
        AlarmScheduler.cancel(app, id)
        UiBus.emit("alarms", AlarmStore.all().toString())
    }

    @JavascriptInterface
    fun openApp(packageName: String) {
        try {
            val launch = app.packageManager.getLaunchIntentForPackage(packageName)
                ?: throw Exception("app not found")
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(launch)
        } catch (e: Exception) {
            UiBus.toast(app, "Open failed: ${e.message}")
        }
    }

    @JavascriptInterface
    fun searchGoogle(query: String) {
        openUrl("https://www.google.com/search?q=" + URLEncoder.encode(query, "UTF-8"))
    }

    @JavascriptInterface
    fun openUrl(url: String) {
        try {
            app.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            UiBus.toast(app, "Cannot open: ${e.message}")
        }
    }

    @JavascriptInterface
    fun toast(message: String) = UiBus.toast(app, message)

    private fun refresh() = UiBus.emit("status", getStatus())
}
