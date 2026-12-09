package com.txgent.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL

data class AgentEndpoint(
    val index: Int,
    val label: String,
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val gemini: Boolean
)

class ApiException(val code: Int, message: String) : Exception(message)

/**
 * Two provider modes:
 *  - gemini: just API keys (up to 6), model auto-detected / rotated on 404.
 *  - custom: base URL + name + API key + model name (up to 6 profiles).
 * Failover never switches while a key still works; it only moves on after a real failure.
 */
object AgentEngine {
    private const val MODE = "provider_mode"
    private const val GEMINI_KEYS = "gemini_keys"
    private const val CUSTOM_PROFILES = "custom_profiles"
    private const val ACTIVE_INDEX = "active_key_index"
    private const val MODEL = "gemini_model"

    private val GEMINI_FALLBACKS = listOf(
        "gemini-2.5-flash",
        "gemini-2.0-flash",
        "gemini-2.5-pro",
        "gemini-1.5-flash",
        "gemini-1.5-pro"
    )

    fun init(context: Context) { Prefs.init(context) }

    fun getMode(): String = Prefs.getString(MODE, "gemini")

    fun setMode(mode: String) {
        Prefs.putString(MODE, if (mode == "custom") "custom" else "gemini")
        Prefs.putInt(ACTIVE_INDEX, 0)
    }

    fun getKeys(): List<String> {
        val arr = Prefs.getJsonArray(GEMINI_KEYS)
        return (0 until arr.length()).map { arr.optString(it, "") }
    }

    fun setKeys(keys: List<String>) {
        val arr = JSONArray()
        keys.take(6).forEach { arr.put(it.trim()) }
        Prefs.putJsonArray(GEMINI_KEYS, arr)
        Prefs.putInt(ACTIVE_INDEX, 0)
    }

    fun getModel(): String = Prefs.getString(MODEL, "gemini-2.5-flash")

    fun setModel(model: String) {
        Prefs.putString(MODEL, model.ifBlank { "gemini-2.5-flash" })
    }

    fun getProfiles(): String = Prefs.getString(CUSTOM_PROFILES, "[]")

    fun setProfiles(raw: String) {
        try {
            val arr = JSONArray(raw)
            val clean = JSONArray()
            for (i in 0 until minOf(arr.length(), 6)) {
                val o = arr.optJSONObject(i) ?: continue
                clean.put(
                    JSONObject()
                        .put("name", o.optString("name", ""))
                        .put("baseUrl", o.optString("baseUrl", ""))
                        .put("apiKey", o.optString("apiKey", ""))
                        .put("model", o.optString("model", ""))
                )
            }
            Prefs.putJsonArray(CUSTOM_PROFILES, clean)
        } catch (e: Exception) {
            Prefs.putJsonArray(CUSTOM_PROFILES, JSONArray())
        }
        Prefs.putInt(ACTIVE_INDEX, 0)
    }

    fun activeIndex(): Int = Prefs.getInt(ACTIVE_INDEX, 0)

    private fun endpoints(): List<AgentEndpoint> {
        val out = mutableListOf<AgentEndpoint>()
        if (getMode() == "custom") {
            val arr = Prefs.getJsonArray(CUSTOM_PROFILES)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val key = o.optString("apiKey", "").trim()
                val base = o.optString("baseUrl", "").trim()
                val model = o.optString("model", "").trim()
                if (key.isBlank() || base.isBlank() || model.isBlank()) continue
                out.add(
                    AgentEndpoint(
                        out.size,
                        o.optString("name", "").ifBlank { "Custom #${i + 1}" },
                        base, key, model, false
                    )
                )
            }
        } else {
            val keys = getKeys()
            for (i in keys.indices) {
                if (keys[i].isBlank()) continue
                out.add(
                    AgentEndpoint(
                        out.size,
                        "Key #${i + 1}",
                        "https://generativelanguage.googleapis.com/v1beta",
                        keys[i], getModel(), true
                    )
                )
            }
        }
        return out
    }

    /** Tries every configured endpoint in a loop; only advances after a real failure. */
    fun generate(prompt: String, system: String? = null): Result<String> {
        val eps = endpoints()
        if (eps.isEmpty()) {
            return Result.failure(Exception("No API configured. Add keys or a custom profile."))
        }
        val start = activeIndex().coerceAtMost(eps.size - 1)
        val reasons = mutableListOf<String>()

        for (step in eps.indices) {
            val ep = eps[(start + step) % eps.size]
            val first = request(ep, prompt, system)
            if (first.isSuccess) {
                Prefs.putInt(ACTIVE_INDEX, ep.index)
                return first
            }
            val ex = first.exceptionOrNull()
            reasons.add("${ep.label}[${ep.model}]: ${ex?.message}")

            // Model name changed upstream: discover what this key can actually use.
            if (ex is ApiException && ex.code == 404 && ep.gemini) {
                val candidates = (listOf(ep.model) + GEMINI_FALLBACKS + discoverModels(ep.apiKey))
                    .distinct()
                for (model in candidates) {
                    if (model == ep.model) continue
                    val retry = request(ep.copy(model = model), prompt, system)
                    if (retry.isSuccess) {
                        Prefs.putInt(ACTIVE_INDEX, ep.index)
                        return retry
                    }
                    reasons.add("${ep.label}[$model]: ${retry.exceptionOrNull()?.message}")
                }
            }
        }
        return Result.failure(Exception(reasons.take(8).joinToString(" | ")))
    }

    private fun request(ep: AgentEndpoint, prompt: String, system: String?): Result<String> {
        return try {
        val body = JSONObject()
        val urlString: String

        if (ep.gemini) {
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
                        "parts", JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            body.put(
                "generationConfig",
                JSONObject().put("temperature", 0.2).put("maxOutputTokens", 4096)
            )
            urlString = "${ep.baseUrl}/models/${ep.model}:generateContent?key=" +
                URLEncoder.encode(ep.apiKey, "UTF-8")
        } else {
            val messages = JSONArray()
            if (!system.isNullOrBlank()) {
                messages.put(JSONObject().put("role", "system").put("content", system))
            }
            messages.put(JSONObject().put("role", "user").put("content", prompt))
            body.put("model", ep.model)
                .put("messages", messages)
                .put("temperature", 0.2)
            var base = ep.baseUrl.trim().trimEnd('/')
            if (!base.endsWith("/chat/completions", ignoreCase = true)) {
                base = "$base/chat/completions"
            }
            urlString = base
        }

        val conn = URL(urlString).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        conn.setRequestProperty("Content-Type", "application/json")
        if (ep.gemini) {
            conn.setRequestProperty("x-goog-api-key", ep.apiKey)
        } else {
            conn.setRequestProperty("Authorization", "Bearer ${ep.apiKey}")
        }
        conn.doOutput = true
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

        val code = conn.responseCode
        if (code !in 200..299) {
            val err = try {
                conn.errorStream?.bufferedReader()?.use { it.readText() }?.take(300) ?: ""
            } catch (e: Exception) {
                ""
            }
            conn.disconnect()
            return Result.failure(ApiException(code, "HTTP $code $err"))
        }

        val text = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()

        val root = JSONObject(text)
        val output = if (ep.gemini) {
            val candidates = root.optJSONArray("candidates")
            if (candidates == null || candidates.length() == 0) {
                val reason = root.optJSONObject("promptFeedback")
                    ?.optString("blockReasonMessage", "Blocked") ?: "Blocked"
                return Result.failure(Exception(reason))
            }
            val parts = candidates.getJSONObject(0)
                .optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
            val sb = StringBuilder()
            for (j in 0 until parts.length()) {
                val part = parts.optJSONObject(j) ?: continue
                sb.append(part.optString("text", ""))
            }
            sb.toString()
        } else {
            val choices = root.optJSONArray("choices")
            if (choices == null || choices.length() == 0) {
                return Result.failure(Exception("Empty choices"))
            }
            val choice = choices.getJSONObject(0)
            choice.optJSONObject("message")?.optString("content", "")
                ?: choice.optString("text", "")
        }

        if (output.isBlank()) Result.failure(Exception("Empty response"))
        else Result.success(output)
    } catch (e: ApiException) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(e)
    }
    }

    private fun discoverModels(apiKey: String): List<String> = try {
        val url = URL(
            "https://generativelanguage.googleapis.com/v1beta/models?key=" +
                URLEncoder.encode(apiKey, "UTF-8")
        )
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        val arr = JSONObject(text).optJSONArray("models") ?: JSONArray()
        val found = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val methods = o.optJSONArray("supportedGenerationMethods")
            var canGenerate = false
            if (methods != null) {
                for (j in 0 until methods.length()) {
                    if (methods.optString(j) == "generateContent") canGenerate = true
                }
            }
            if (!canGenerate) continue
            val name = o.optString("name", "").removePrefix("models/")
            if (name.isNotBlank()) found.add(name)
        }
        found.sortBy { if (it.contains("flash")) 0 else 1 }
        found.take(6)
    } catch (e: Exception) {
        emptyList()
    }

    /** Tiny probe for the "Test" button; works in both modes. */
    fun keyStatus(): String {
        val arr = JSONArray()
        for (ep in endpoints()) {
            var r = request(ep, "ping", null)
            if (r.isFailure && ep.gemini) {
                val ex = r.exceptionOrNull()
                if (ex is ApiException && ex.code == 404) {
                    val candidates = (listOf(ep.model) + GEMINI_FALLBACKS + discoverModels(ep.apiKey))
                        .distinct()
                    for (model in candidates) {
                        if (model == ep.model) continue
                        val retry = request(ep.copy(model = model), "ping", null)
                        if (retry.isSuccess) {
                            r = retry
                            break
                        }
                    }
                }
            }
            arr.put(
                JSONObject()
                    .put("index", ep.index)
                    .put("label", ep.label)
                    .put("model", ep.model)
                    .put("ok", r.isSuccess)
            )
        }
        return arr.toString()
    }
}
