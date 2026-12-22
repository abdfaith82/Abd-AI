package com.abd.allai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Local persistence only (SharedPreferences). Nothing leaves the phone. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("abd_ai", Context.MODE_PRIVATE)

    var activeModelId: String?
        get() = prefs.getString("active_model", null)
        set(value) = prefs.edit().putString("active_model", value).apply()

    var modeId: String
        get() = prefs.getString("mode", "general") ?: "general"
        set(value) = prefs.edit().putString("mode", value).apply()

    var backendPref: BackendPref
        get() = runCatching {
            BackendPref.valueOf(prefs.getString("backend", "AUTO") ?: "AUTO")
        }.getOrDefault(BackendPref.AUTO)
        set(value) = prefs.edit().putString("backend", value.name).apply()

    var temperature: Float
        get() = prefs.getFloat("temperature", 0.7f)
        set(value) = prefs.edit().putFloat("temperature", value).apply()

    /** Hybrid (v1.3): user's own Cloudflare Worker URL, typed by him. */
    var workerUrl: String
        get() = prefs.getString("worker_url", "") ?: ""
        set(value) = prefs.edit().putString("worker_url", value.trim()).apply()

    /** Hybrid (v1.3): Worker APP_SECRET, typed by him; never embedded. */
    var workerSecret: String
        get() = prefs.getString("worker_secret", "") ?: ""
        set(value) = prefs.edit().putString("worker_secret", value.trim()).apply()

    fun saveChat(messages: List<ChatMessage>) {
        val arr = JSONArray()
        // Keep the last 100 messages to bound storage.
        messages.takeLast(100).forEach { m ->
            arr.put(
                JSONObject()
                    .put("role", m.role)
                    .put("text", m.text)
                    .put("time", m.timeMs)
                    .put("img", m.hasImage)
            )
        }
        prefs.edit().putString("chat", arr.toString()).apply()
    }

    fun loadChat(): List<ChatMessage> {
        val raw = prefs.getString("chat", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                ChatMessage(
                    role = o.optString("role", "user"),
                    text = o.optString("text", ""),
                    timeMs = o.optLong("time", 0L),
                    hasImage = o.optBoolean("img", false)
                )
            }.filter { it.text.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun clearChat() = prefs.edit().remove("chat").apply()
}
