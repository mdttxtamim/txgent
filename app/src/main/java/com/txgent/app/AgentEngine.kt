package com.txgent.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Google AI Studio (Gemini) client with automatic failover across up to 5 keys.
 * Keys live only on the device; nothing is shipped in this repository.
 */
object AgentEngine {
    private const val KEY_LIST = "gemini_keys"
    private const val ACTIVE_INDEX = "active_key_index"
    private const val MODEL = "gemini_model"

    fun init(context: Context) {
        Prefs.init(context)
    }

    fun getKeys(): List<String> {
        val arr = Prefs.getJsonArray(KEY_LIST)
        return (0 until arr.length()).map { arr.optString(it, "") }
    }

    fun setKeys(keys: List<String>) {
        val arr = JSONArray()
        keys.forEach { arr.put(it) }
        Prefs.putJsonArray(KEY_LIST, arr)
        Prefs.putInt(ACTIVE_INDEX, 0)
    }

    fun getModel(): String = Prefs.getString(MODEL, "gemini-2.5-flash")

    fun setModel(model: String) {
        Prefs.putString(MODEL, model.ifBlank { "gemini-2.5-flash" })
    }

    fun activeIndex(): Int = Prefs.getInt(ACTIVE_INDEX, 0)

    /**
     * Tries each configured key in turn. 401/403/429 and network errors cause an
     * immediate switch to the next key, so a quota exhaustion never fails a task.
     */
    fun generate(prompt: String, system: String? = null): Result<String> {
        val keys = getKeys().filter { it.isNotBlank() }
        if (keys.isEmpty()) return Result.failure(Exception("No Gemini API keys configured"))

        var lastError: Exception? = null
        val start = activeIndex().coerceAtMost(keys.size - 1)

        for (step in keys.indices) {
            val i = (start + step) % keys.size
            val key = keys[i]
            try {
                val body = JSONObject()
                if (!system.isNullOrBlank()) {
                    body.put(
                        "system_instruction",
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system)))
                    )
                }
                body.put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put("role", "user").put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", prompt))
                        )
                    )
                )
                body.put(
                    "generationConfig",
                    JSONObject().put("temperature", 0.2).put("maxOutputTokens", 4096)
                )

                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/${getModel()}:generateContent")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 20_000
                conn.readTimeout = 60_000
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("x-goog-api-key", key)
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                if (code == 401 || code == 403 || code == 429) {
                    lastError = Exception("Key #${i + 1} rejected (HTTP $code)")
                    conn.disconnect()
                    continue
                }
                if (code !in 200..299) {
                    lastError = Exception("Key #${i + 1} HTTP $code")
                    conn.disconnect()
                    continue
                }

                val text = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()

                val root = JSONObject(text)
                val candidates = root.optJSONArray("candidates")
                if (candidates == null || candidates.length() == 0) {
                    val reason = root.optJSONObject("promptFeedback")
                        ?.optString("blockReasonMessage", "Blocked")
                        ?: "Blocked"
                    lastError = Exception(reason)
                    continue
                }

                val parts = candidates.getJSONObject(0)
                    .optJSONObject("content")
                    ?.optJSONArray("parts") ?: JSONArray()
                val sb = StringBuilder()
                for (j in 0 until parts.length()) {
                    val part = parts.optJSONObject(j) ?: continue
                    val t = part.optString("text", "")
                    if (t.isNotEmpty()) sb.append(t)
                }
                val out = sb.toString()
                if (out.isBlank()) {
                    lastError = Exception("Empty response from key #${i + 1}")
                    continue
                }

                Prefs.putInt(ACTIVE_INDEX, i)
                return Result.success(out)
            } catch (e: Exception) {
                lastError = e
            }
        }
        return Result.failure(lastError ?: Exception("All keys failed"))
    }

    /** Synchronous, tiny probe used by the "Test keys" button. */
    fun keyStatus(): String {
        val arr = JSONArray()
        val keys = getKeys()
        for (i in keys.indices) {
            val ok = if (keys[i].isBlank()) false else testKey(keys[i])
            arr.put(JSONObject().put("index", i).put("ok", ok))
        }
        return arr.toString()
    }

    private fun testKey(key: String): Boolean = try {
        val body = JSONObject().put(
            "contents",
            JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "ping"))))
        )
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/${getModel()}:generateContent")
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("x-goog-api-key", key)
        conn.doOutput = true
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        conn.disconnect()
        code in 200..299
    } catch (e: Exception) {
        false
    }
}
