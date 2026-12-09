package com.txgent.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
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

data class AgentAttachment(
    val mime: String,
    val base64: String,
    val name: String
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
        "gemini-2.5-flash-lite",
        "gemini-2.0-flash",
        "gemini-2.5-pro",
        "gemini-2.0-flash-lite",
        "gemini-1.5-flash"
    )

    fun init(context: Context) { Prefs.init(context) }

    fun getMode(): String = Prefs.getString(MODE, "gemini")

    fun setMode(mode: String) {
        Prefs.putString(MODE, if (mode == "custom") "custom" else "gemini")
        Prefs.putInt(ACTIVE_INDEX, 0)
    }

    fun getKeys(): List<String> {
        val arr = Prefs.getJsonArray(GEMINI_KEYS)
        return (0 until maxOf(arr.length(), 6)).map { if (it < arr.length()) arr.optString(it, "") else "" }
    }

    fun setKeys(keys: List<String>) {
        val arr = JSONArray()
        keys.take(6).forEach { arr.put(it.trim()) }
        Prefs.putJsonArray(GEMINI_KEYS, arr)
        Prefs.putInt(ACTIVE_INDEX, 0)
    }

    private fun normalizeModel(model: String): String =
        model.trim().removePrefix("models/").ifBlank { "gemini-2.5-flash" }

    fun getModel(): String = normalizeModel(Prefs.getString(MODEL, "gemini-2.5-flash"))

    fun setModel(model: String) {
        Prefs.putString(MODEL, normalizeModel(model))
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

    private fun short(e: Throwable?): String =
        (e?.message ?: e?.javaClass?.simpleName ?: "unknown")
            .replace("\n", " ").take(220)

    private fun classify(e: Throwable?): String {
        if (e is ApiException) {
            val msg = (e.message ?: "").lowercase()
            return when {
                e.code == 429 || msg.contains("quota") || msg.contains("resource_exhausted") ||
                    msg.contains("rate limit") -> "quota"
                e.code == 401 || e.code == 403 -> "auth"
                e.code == 404 -> "model"
                e.code >= 500 -> "server"
                e.code == 408 -> "network"
                else -> "request"
            }
        }
        return when (e) {
            is SocketTimeoutException -> "network"
            is IOException -> "network"
            else -> "other"
        }
    }

    /** Tries every configured endpoint; only advances after a real failure. */
    fun generate(
        prompt: String,
        system: String? = null,
        attachment: AgentAttachment? = null
    ): Result<String> {
        val eps = endpoints()
        if (eps.isEmpty()) {
            return Result.failure(Exception("No API configured. Add at least one Gemini key or custom profile."))
        }
        val start = activeIndex().coerceIn(0, eps.size - 1)
        val reasons = mutableListOf<String>()
        var sawRequestError: Throwable? = null

        for (round in 0..1) {
            for (step in eps.indices) {
                val ep = eps[(start + step) % eps.size]
                var attempt = request(ep, prompt, system, attachment)
                if (attempt.isSuccess) {
                    Prefs.putInt(ACTIVE_INDEX, ep.index)
                    return attempt
                }
                var ex = attempt.exceptionOrNull()
                var kind = classify(ex)

                // Model name changed upstream: discover what this key can actually use.
                if (kind == "model" && ep.gemini) {
                    val candidates = (listOf(ep.model) + GEMINI_FALLBACKS + discoverModels(ep.apiKey)).distinct()
                    for (model in candidates) {
                        if (model == ep.model) continue
                        val retry = request(ep.copy(model = model), prompt, system, attachment)
                        if (retry.isSuccess) {
                            Prefs.putInt(ACTIVE_INDEX, ep.index)
                            Prefs.putString(MODEL, model)
                            return retry
                        }
                        reasons.add("${ep.label}[$model]: ${short(retry.exceptionOrNull())}")
                    }
                }

                // Short network / server hiccup: retry the same key once before moving on.
                if (kind == "server" || kind == "network") {
                    Thread.sleep(900)
                    attempt = request(ep, prompt, system, attachment)
                    if (attempt.isSuccess) {
                        Prefs.putInt(ACTIVE_INDEX, ep.index)
                        return attempt
                    }
                    ex = attempt.exceptionOrNull()
                    kind = classify(ex)
                }

                reasons.add("${ep.label}[${ep.model}]: ${short(ex)}")
                if (kind == "request") sawRequestError = ex
            }

            if (sawRequestError != null) {
                return Result.failure(Exception("Request rejected: ${short(sawRequestError)}"))
            }
            if (round == 0) Thread.sleep(1500)
        }
        return Result.failure(Exception(reasons.take(10).joinToString(" | ")))
    }

    private fun request(
        ep: AgentEndpoint,
        prompt: String,
        system: String?,
        attachment: AgentAttachment?
    ): Result<String> {
        try {
            if (ep.apiKey.isBlank()) return Result.failure(Exception("Missing API key"))

            val body = JSONObject()
            val urlString: String

            if (ep.gemini) {
                if (!system.isNullOrBlank()) {
                    body.put(
                        "system_instruction",
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system)))
                    )
                }
                val parts = JSONArray().put(JSONObject().put("text", prompt))
                if (attachment != null && attachment.base64.isNotBlank()) {
                    parts.put(
                        JSONObject().put(
                            "inline_data",
                            JSONObject()
                                .put("mime_type", attachment.mime)
                                .put("data", attachment.base64)
                        )
                    )
                }
                body.put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put("role", "user").put("parts", parts)
                    )
                )
                val gen = JSONObject()
                    .put("temperature", 0.2)
                    .put("maxOutputTokens", 8192)
                // 2.5 models spend output tokens on "thinking"; keep that from eating the answer.
                if (ep.model.startsWith("gemini-2.5-flash")) {
                    gen.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                } else if (ep.model.startsWith("gemini-2.5-pro")) {
                    gen.put("thinkingConfig", JSONObject().put("thinkingBudget", 1024))
                }
                body.put("generationConfig", gen)
                urlString = "${ep.baseUrl.trimEnd('/')}/models/${ep.model}:generateContent?key=" +
                    URLEncoder.encode(ep.apiKey, "UTF-8")
            } else {
                var base = ep.baseUrl.trim().trimEnd('/')
                if (!base.startsWith("http://") && !base.startsWith("https://")) {
                    return Result.failure(Exception("Custom Base URL must start with http:// or https://"))
                }
                val messages = JSONArray()
                if (!system.isNullOrBlank()) {
                    messages.put(JSONObject().put("role", "system").put("content", system))
                }
                val content: Any = if (attachment != null && attachment.base64.isNotBlank() &&
                    attachment.mime.startsWith("image/")
                ) {
                    JSONArray()
                        .put(JSONObject().put("type", "text").put("text", prompt))
                        .put(
                            JSONObject().put("type", "image_url").put(
                                "image_url",
                                JSONObject().put(
                                    "url",
                                    "data:${attachment.mime};base64,${attachment.base64}"
                                )
                            )
                        )
                } else prompt
                messages.put(JSONObject().put("role", "user").put("content", content))
                body.put("model", ep.model).put("messages", messages)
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
                    conn.errorStream?.bufferedReader()?.use { it.readText() }?.take(500) ?: ""
                } catch (e: Exception) {
                    ""
                }
                conn.disconnect()
                return Result.failure(ApiException(code, "HTTP $code ${err.replace("\n", " ")}"))
            }

            val text = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val root = JSONObject(text)
            if (ep.gemini) {
                val candidates = root.optJSONArray("candidates")
                if (candidates == null || candidates.length() == 0) {
                    val block = root.optJSONObject("promptFeedback")?.optString("blockReason", "") ?: ""
                    return Result.failure(
                        Exception(if (block.isNotBlank()) "Blocked: $block" else "No candidates in response")
                    )
                }
                val cand = candidates.getJSONObject(0)
                val parts = cand.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
                val sb = StringBuilder()
                for (j in 0 until parts.length()) {
                    val part = parts.optJSONObject(j) ?: continue
                    sb.append(part.optString("text", ""))
                }
                val finish = cand.optString("finishReason", "")
                if (sb.isBlank()) {
                    return Result.failure(
                        Exception("Empty response" + if (finish.isNotBlank()) " (finishReason=$finish)" else "")
                    )
                }
                return Result.success(sb.toString())
            } else {
                val choices = root.optJSONArray("choices")
                if (choices == null || choices.length() == 0) {
                    return Result.failure(Exception("Empty choices"))
                }
                val choice = choices.getJSONObject(0)
                val msg = choice.optJSONObject("message")
                val rawContent = msg?.opt("content")
                val output = when (rawContent) {
                    is String -> rawContent
                    is JSONArray -> (0 until rawContent.length()).joinToString("") {
                        rawContent.optJSONObject(it)?.optString("text", "") ?: ""
                    }
                    else -> choice.optString("text", "")
                }
                if (output.isBlank()) return Result.failure(Exception("Empty response"))
                return Result.success(output)
            }
        } catch (e: Exception) {
            return Result.failure(e)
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
        found.take(8)
    } catch (e: Exception) {
        emptyList()
    }

    /** Tiny probe for the "Test" button; works in both modes. */
    fun keyStatus(): String {
        val arr = JSONArray()
        for (ep in endpoints()) {
            var r = request(ep, "ping", null, null)
            var usedModel = ep.model
            if (r.isFailure && ep.gemini && r.exceptionOrNull() is ApiException &&
                (r.exceptionOrNull() as ApiException).code == 404
            ) {
                val candidates = (listOf(ep.model) + GEMINI_FALLBACKS + discoverModels(ep.apiKey)).distinct()
                for (model in candidates) {
                    if (model == ep.model) continue
                    val retry = request(ep.copy(model = model), "ping", null, null)
                    if (retry.isSuccess) {
                        r = retry
                        usedModel = model
                        Prefs.putString(MODEL, model)
                        break
                    }
                }
            }
            arr.put(
                JSONObject()
                    .put("index", ep.index)
                    .put("label", ep.label)
                    .put("model", usedModel)
                    .put("ok", r.isSuccess)
                    .put("error", if (r.isSuccess) "" else short(r.exceptionOrNull()))
            )
        }
        return arr.toString()
    }
}
