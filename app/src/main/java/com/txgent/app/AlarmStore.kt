package com.txgent.app

import org.json.JSONArray
import org.json.JSONObject

object AlarmStore {
    private const val KEY = "alarms"

    fun all(): JSONArray = Prefs.getJsonArray(KEY)

    fun add(label: String, hour: Int, minute: Int): Int {
        val arr = all()
        val used = (0 until arr.length()).map { arr.optJSONObject(it)?.optInt("id", -1) }
        var id = arr.length() + 1
        while (id in used) id++
        arr.put(
            JSONObject()
                .put("id", id)
                .put("label", label.ifBlank { "Alarm" })
                .put("hour", hour)
                .put("minute", minute)
        )
        Prefs.putJsonArray(KEY, arr)
        return id
    }

    fun remove(id: Int) {
        val arr = all()
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o != null && o.optInt("id", -1) != id) out.put(o)
        }
        Prefs.putJsonArray(KEY, out)
    }
}
