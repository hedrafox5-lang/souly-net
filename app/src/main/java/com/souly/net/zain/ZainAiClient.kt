package com.souly.net.zain

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class ZainProvider(val label: String, val defaultBaseUrl: String) {
    GEMINI("Gemini", "https://generativelanguage.googleapis.com"),
    OPENAI("OpenAI-Compatible", "https://api.openai.com")
}

enum class ZainDrawerHeight(val labelAr: String, val heightFraction: Float) {
    COMPACT("مصغّر", 0.36f),
    HALF("نصف", 0.56f),
    FULL("كامل", 0.92f)
}

data class ZainMessage(
    val role: String,
    val content: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class ZainThread(
    val id: String,
    var title: String,
    val messages: MutableList<ZainMessage> = mutableListOf()
)

/**
 * Lightweight OkHttp 4.12.0 AI client & local thread store for Zain (زَيْن) Core.
 * Supports OpenAI-compatible and Gemini REST endpoints with live Get Models discovery.
 */
class ZainAiClient(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("soulynet_zain_prefs", Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    var provider: ZainProvider
        get() = runCatching {
            ZainProvider.valueOf(prefs.getString("zain_provider", ZainProvider.GEMINI.name) ?: ZainProvider.GEMINI.name)
        }.getOrDefault(ZainProvider.GEMINI)
        set(value) = prefs.edit().putString("zain_provider", value.name).apply()

    var baseUrl: String
        get() = prefs.getString("zain_base_url", provider.defaultBaseUrl) ?: provider.defaultBaseUrl
        set(value) = prefs.edit().putString("zain_base_url", value.trim().trimEnd('/')).apply()

    var apiKey: String
        get() = prefs.getString("zain_api_key", "") ?: ""
        set(value) = prefs.edit().putString("zain_api_key", value.trim()).apply()

    var selectedModel: String
        get() = prefs.getString("zain_model", "gemini-2.5-flash") ?: "gemini-2.5-flash"
        set(value) = prefs.edit().putString("zain_model", value.trim()).apply()

    var cachedModels: List<String>
        get() {
            val raw = prefs.getString("zain_models_json", "[]") ?: "[]"
            return runCatching {
                val arr = JSONArray(raw)
                List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
            }.getOrDefault(emptyList())
        }
        set(value) {
            val arr = JSONArray()
            value.distinct().forEach { arr.put(it) }
            prefs.edit().putString("zain_models_json", arr.toString()).apply()
        }

    fun loadThreads(): MutableList<ZainThread> {
        val raw = prefs.getString("zain_threads_json", null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                val out = mutableListOf<ZainThread>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val msgsArr = o.optJSONArray("messages") ?: JSONArray()
                    val msgs = mutableListOf<ZainMessage>()
                    for (j in 0 until msgsArr.length()) {
                        val m = msgsArr.getJSONObject(j)
                        msgs.add(
                            ZainMessage(
                                role = m.optString("role", "user"),
                                content = m.optString("content", ""),
                                timestampMs = m.optLong("ts", System.currentTimeMillis())
                            )
                        )
                    }
                    out.add(
                        ZainThread(
                            id = o.optString("id", "thread_${i + 1}"),
                            title = o.optString("title", "محادثة ${i + 1}"),
                            messages = msgs
                        )
                    )
                }
                if (out.isNotEmpty()) return out
            }
        }
        return mutableListOf(ZainThread(id = "thread_1", title = "جلسة زَيْن #1"))
    }

    fun saveThreads(threads: List<ZainThread>) {
        val arr = JSONArray()
        threads.take(20).forEach { t ->
            val msgsArr = JSONArray()
            t.messages.takeLast(60).forEach { m ->
                msgsArr.put(
                    JSONObject().apply {
                        put("role", m.role)
                        put("content", m.content)
                        put("ts", m.timestampMs)
                    }
                )
            }
            arr.put(
                JSONObject().apply {
                    put("id", t.id)
                    put("title", t.title)
                    put("messages", msgsArr)
                }
            )
        }
        prefs.edit().putString("zain_threads_json", arr.toString()).apply()
    }

    fun fetchModels(callback: (ok: Boolean, models: List<String>, message: String) -> Unit) {
        val currentProvider = provider
        val currentBase = baseUrl.trimEnd('/')
        val key = apiKey.trim()
        if (key.isEmpty()) {
            callback(false, emptyList(), "أدخل مفتاح API أولاً")
            return
        }
        Thread {
            val result = runCatching {
                val req = when (currentProvider) {
                    ZainProvider.GEMINI -> Request.Builder()
                        .url("$currentBase/v1beta/models?key=$key")
                        .get()
                        .build()
                    ZainProvider.OPENAI -> Request.Builder()
                        .url("$currentBase/v1/models")
                        .addHeader("Authorization", "Bearer $key")
                        .get()
                        .build()
                }
                http.newCall(req).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        error("HTTP ${resp.code}")
                    }
                    val root = JSONObject(bodyStr)
                    val list = mutableListOf<String>()
                    when (currentProvider) {
                        ZainProvider.GEMINI -> {
                            val arr = root.optJSONArray("models") ?: JSONArray()
                            for (i in 0 until arr.length()) {
                                val name = arr.optJSONObject(i)?.optString("name").orEmpty()
                                    .removePrefix("models/")
                                if (name.isNotBlank()) list.add(name)
                            }
                        }
                        ZainProvider.OPENAI -> {
                            val arr = root.optJSONArray("data") ?: JSONArray()
                            for (i in 0 until arr.length()) {
                                val id = arr.optJSONObject(i)?.optString("id").orEmpty()
                                if (id.isNotBlank()) list.add(id)
                            }
                        }
                    }
                    list.distinct()
                }
            }
            mainHandler.post {
                result.onSuccess { models ->
                    if (models.isNotEmpty()) {
                        cachedModels = models
                        if (selectedModel.isBlank() || !models.contains(selectedModel)) {
                            selectedModel = models.first()
                        }
                        callback(true, models, "تم جلب ${models.size} موديل")
                    } else {
                        callback(false, emptyList(), "لم تُرجع الخدمة أي موديلات")
                    }
                }.onFailure { err ->
                    callback(false, emptyList(), "تعذر جلب الموديلات: ${err.message}")
                }
            }
        }.start()
    }

    fun sendChat(
        history: List<ZainMessage>,
        callback: (ok: Boolean, reply: String) -> Unit
    ) {
        val currentProvider = provider
        val currentBase = baseUrl.trimEnd('/')
        val key = apiKey.trim()
        val model = selectedModel.ifBlank { "gemini-2.5-flash" }
        if (key.isEmpty()) {
            callback(false, "أدخل مفتاح API في إعدادات زَيْن أولاً.")
            return
        }
        Thread {
            val result = runCatching {
                val jsonMedia = "application/json; charset=utf-8".toMediaType()
                val req = when (currentProvider) {
                    ZainProvider.GEMINI -> {
                        val contents = JSONArray()
                        history.takeLast(12).forEach { msg ->
                            val geminiRole = if (msg.role == "assistant") "model" else "user"
                            contents.put(
                                JSONObject().apply {
                                    put("role", geminiRole)
                                    put("parts", JSONArray().put(JSONObject().put("text", msg.content)))
                                }
                            )
                        }
                        val payload = JSONObject().put("contents", contents)
                        Request.Builder()
                            .url("$currentBase/v1beta/models/$model:generateContent?key=$key")
                            .post(payload.toString().toRequestBody(jsonMedia))
                            .build()
                    }
                    ZainProvider.OPENAI -> {
                        val messages = JSONArray()
                        history.takeLast(12).forEach { msg ->
                            messages.put(
                                JSONObject().apply {
                                    put("role", msg.role)
                                    put("content", msg.content)
                                }
                            )
                        }
                        val payload = JSONObject().apply {
                            put("model", model)
                            put("messages", messages)
                        }
                        Request.Builder()
                            .url("$currentBase/v1/chat/completions")
                            .addHeader("Authorization", "Bearer $key")
                            .post(payload.toString().toRequestBody(jsonMedia))
                            .build()
                    }
                }
                http.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        error("HTTP ${resp.code}: ${raw.take(180)}")
                    }
                    val obj = JSONObject(raw)
                    when (currentProvider) {
                        ZainProvider.GEMINI -> obj
                            .optJSONArray("candidates")
                            ?.optJSONObject(0)
                            ?.optJSONObject("content")
                            ?.optJSONArray("parts")
                            ?.optJSONObject(0)
                            ?.optString("text")
                            .orEmpty()
                        ZainProvider.OPENAI -> obj
                            .optJSONArray("choices")
                            ?.optJSONObject(0)
                            ?.optJSONObject("message")
                            ?.optString("content")
                            .orEmpty()
                    }.ifBlank { "رد فارغ من الموديل." }
                }
            }
            mainHandler.post {
                result.onSuccess { text -> callback(true, text) }
                    .onFailure { err -> callback(false, "خطأ اتصال: ${err.message}") }
            }
        }.start()
    }
}
