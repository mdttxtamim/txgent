package com.txgent.app

import org.json.JSONArray
import org.json.JSONObject

object NotesStore {
    private const val KEY = "notes"

    fun add(text: String) {
        val arr = Prefs.getJsonArray(KEY)
        val now = System.currentTimeMillis()
        arr.put(
            JSONObject()
                .put("id", now)
                .put("text", text)
                .put("ts", now)
        )
        Prefs.putJsonArray(KEY, arr)
    }

    fun all(): JSONArray = Prefs.getJsonArray(KEY)

    fun clear() = Prefs.putJsonArray(KEY, JSONArray())
}
