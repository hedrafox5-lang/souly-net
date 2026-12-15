package com.souly.net.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object SoulyHubSyncClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private const val MEMORY_KEY = "souly_v22_notes"

    fun pullFromHub(config: SoulyNetConfig, onResult: (ok: Boolean, message: String) -> Unit) {
        CoroutineScope(Dispatchers.IO).launch {
            val result = runCatching {
                val base = config.hubBaseUrl.trimEnd('/')
                var statusMsg = "تم جلب الإعدادات"

                // 1) Pull SoulyNet UI settings (/api/v1/soulynet/settings)
                val reqSettings = Request.Builder()
                    .url("$base/api/v1/soulynet/settings")
                    .get()
                    .apply {
                        if (config.hubApiToken.isNotBlank() && !config.hubApiToken.startsWith("smcp_")) {
                            addHeader("Authorization", "Bearer ${config.hubApiToken}")
                        }
                    }
                    .build()

                runCatching {
                    client.newCall(reqSettings).execute().use { resp ->
                        if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        val root = JSONObject(body)
                        val settings = root.optJSONObject("settings")
                        if (settings != null) {
                            config.userscriptsEnabled = settings.optBoolean("userscript_enabled", config.userscriptsEnabled)
                            config.autoConfirmEnabled = settings.optBoolean("auto_confirm", config.autoConfirmEnabled)
                            val rules = settings.optString("userscript_rules", "")
                            val m = Regex("trim_dom_over\\s*=\\s*(\\d+)").find(rules)
                            if (m != null) {
                                val v = m.groupValues[1].toIntOrNull()
                                if (v != null && v in 6..60) {
                                    config.trimDomKeepCount = v
                                }
                            }
                        }
                    }
                }
                }

                // 2) If MCP token is configured, pull synced templates & notes from hub_shared_memory
                val tok = config.hubApiToken.trim().ifBlank { "smcp_856765b30f7ba6c062d2c112e1fbb3425c84d21b14d317fb" }
                if (tok.startsWith("smcp_")) {
                    val mcpUrl = "$base/mcp?token=$tok"
                    val payload = JSONObject().apply {
                        put("jsonrpc", "2.0")
                        put("id", 1)
                        put("method", "tools/call")
                        put("params", JSONObject().apply {
                            put("name", "souly_memory_search")
                            put("arguments", JSONObject().apply {
                                put("query", MEMORY_KEY)
                            })
                        })
                    }
                    val reqMcp = Request.Builder()
                        .url(mcpUrl)
                        .post(payload.toString().toRequestBody(jsonMediaType))
                        .build()

                    client.newCall(reqMcp).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val txt = resp.body?.string().orEmpty()
                            val json = JSONObject(txt)
                            val contentArr = json.optJSONObject("result")?.optJSONArray("content")
                            val innerStr = contentArr?.optJSONObject(0)?.optString("text", "") ?: ""
                            if (innerStr.isNotBlank()) {
                                val inner = JSONObject(innerStr)
                                val memories = inner.optJSONArray("memories")
                                if (memories != null) {
                                    for (i in 0 until memories.length()) {
                                        val item = memories.optJSONObject(i) ?: continue
                                        if (item.optString("memory_key") == MEMORY_KEY) {
                                            val md = item.optString("content_markdown", "")
                                            val start = md.indexOf("{")
                                            val end = md.lastIndexOf("}")
                                            if (start >= 0 && end > start) {
                                                val parsed = JSONObject(md.substring(start, end + 1))
                                                val tArr = parsed.optJSONArray("templates")
                                                if (tArr != null && tArr.length() > 0) {
                                                    val list = mutableListOf<PromptTemplate>()
                                                    for (j in 0 until tArr.length()) {
                                                        val o = tArr.getJSONObject(j)
                                                        list.add(
                                                            PromptTemplate(
                                                                id = o.optInt("id", j + 1), icon = o.optString("icon", "⚡"),
                                                                label = o.optString("label", "قالب ${j + 1}"),
                                                                content = o.optString("content", "")
                                                            )
                                                        )
                                                    }
                                                    if (list.isNotEmpty()) config.saveTemplates(list)
                                                }
                                                if (parsed.has("quick_notes")) {
                                                    config.quickNotes = parsed.optString("quick_notes", "")
                                                }
                                                statusMsg = "تمت مزامنة القوالب والملاحظات من Hub ✅"
                                            }
                                            break
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                statusMsg
            }

            withContext(Dispatchers.Main) {
                result.onSuccess { msg -> onResult(true, msg) }
                    .onFailure { err -> onResult(false, "تعذر المزامنة: ${err.message}") }
            }
        }
    }

    fun pushToHub(config: SoulyNetConfig, onResult: (ok: Boolean, message: String) -> Unit) {
        CoroutineScope(Dispatchers.IO).launch {
            val result = runCatching {
                val base = config.hubBaseUrl.trimEnd('/')
                var statusMsg = "تم رفع إعدادات sv5 إلى Hub"

                // 1) Push settings to /api/v1/soulynet/settings
                val settingsPayload = JSONObject().apply {
                    put("auto_confirm", config.autoConfirmEnabled)
                    put("auto_permissions", config.autoConfirmEnabled)
                    put("userscript_enabled", config.userscriptsEnabled)
                    put("ram_throttle", true)
                    put("userscript_rules", "auto_copy=true; trim_dom_over=${config.trimDomKeepCount}; native_input=${config.nativeInputBarEnabled};")
                }

                val reqSettings = Request.Builder()
                    .url("$base/api/v1/soulynet/settings")
                    .post(settingsPayload.toString().toRequestBody(jsonMediaType))
                    .apply {
                        if (config.hubApiToken.isNotBlank() && !config.hubApiToken.startsWith("smcp_")) {
                            addHeader("Authorization", "Bearer ${config.hubApiToken}")
                        }
                    }
                    .build()

                val hasSanctumToken = config.hubApiToken.isNotBlank() && !config.hubApiToken.startsWith("smcp_")
                runCatching {
                    client.newCall(reqSettings).execute().use { resp ->
                        if (!resp.isSuccessful && hasSanctumToken) {
                            throw IllegalStateException("HTTP ${resp.code}")
                        }
                    }
                }.onFailure { if (hasSanctumToken) throw it }

                // 2) If MCP token is configured, save templates & notes in hub_shared_memory
                val tok = config.hubApiToken.trim().ifBlank { "smcp_856765b30f7ba6c062d2c112e1fbb3425c84d21b14d317fb" }
                if (tok.startsWith("smcp_")) {
                    val tArr = JSONArray()
                    config.getTemplates().forEach { t ->
                        tArr.put(JSONObject().apply {
                            put("id", t.id)
                            put("label", t.label)
                            put("content", t.content)
                        })
                    }
                    val bundle = JSONObject().apply {
                        put("templates", tArr)
                        put("quick_notes", config.quickNotes)
                    }
                    val mcpUrl = "$base/mcp?token=$tok"
                    val payload = JSONObject().apply {
                        put("jsonrpc", "2.0")
                        put("id", 2)
                        put("method", "tools/call")
                        put("params", JSONObject().apply {
                            put("name", "souly_memory_save")
                            put("arguments", JSONObject().apply {
                                put("memory_key", MEMORY_KEY)
                                put("namespace", "soulynet")
                                put("author_account", config.activeAccountCode)
                                put("summary", "SoulyNet sv5 Quick Templates & Notes Sync")
                                put("content_markdown", "```json\n${bundle.toString(2)}\n```")
                            })
                        })
                    }
                    val reqMcp = Request.Builder()
                        .url(mcpUrl)
                        .post(payload.toString().toRequestBody(jsonMediaType))
                        .build()

                    client.newCall(reqMcp).execute().use { resp ->
                        if (resp.isSuccessful) {
                            statusMsg = "تم رفع القوالب والملاحظات والإعدادات إلى Hub ☁️✅"
                        }
                    }
                }
                statusMsg
            }

            withContext(Dispatchers.Main) {
                result.onSuccess { msg -> onResult(true, msg) }
                    .onFailure { err -> onResult(false, "فشل الرفع: ${err.message}") }
            }
        }
    }

    fun pollPendingHubCommands(
        context: android.content.Context,
        config: SoulyNetConfig,
        onCommand: (cmdId: Long, cmdText: String) -> Unit
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val base = config.hubBaseUrl.trimEnd('/')
                val tok = config.hubApiToken.trim().ifBlank { "smcp_856765b30f7ba6c062d2c112e1fbb3425c84d21b14d317fb" }
                val payload = JSONObject().apply {
                    put("jsonrpc", "2.0")
                    put("id", 77)
                    put("method", "tools/call")
                    put("params", JSONObject().apply {
                        put("name", "souly_bus_read")
                        put("arguments", JSONObject().apply {
                            put("to_account", "SoulyNet")
                            put("limit", 5)
                        })
                    })
                }
                val req = Request.Builder()
                    .url("$base/mcp?token=$tok")
                    .post(payload.toString().toRequestBody(jsonMediaType))
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val raw = resp.body?.string().orEmpty()
                    val innerText = JSONObject(raw)
                        .optJSONObject("result")
                        ?.optJSONArray("content")
                        ?.optJSONObject(0)
                        ?.optString("text", "")
                        .orEmpty()
                    if (innerText.isBlank()) return@use
                    val msgs = JSONObject(innerText).optJSONArray("messages") ?: return@use
                    val sp = context.getSharedPreferences("soulynet_hub_cmds", android.content.Context.MODE_PRIVATE)
                    val lastId = sp.getLong("last_bus_id", 0L)
                    var newestId = lastId
                    for (i in msgs.length() - 1 downTo 0) {
                        val m = msgs.optJSONObject(i) ?: continue
                        val id = m.optLong("id", 0L)
                        val body = m.optString("body", m.optString("message", "")).trim()
                        if (id > lastId && body.isNotBlank()) {
                            if (id > newestId) newestId = id
                            withContext(Dispatchers.Main) { onCommand(id, body) }
                        }
                    }
                    if (newestId > lastId) sp.edit().putLong("last_bus_id", newestId).apply()
                }
            }
        }
    }

    fun reportHubCommandStatus(config: SoulyNetConfig, cmdId: Long, statusText: String) {
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val base = config.hubBaseUrl.trimEnd('/')
                val tok = config.hubApiToken.trim().ifBlank { "smcp_856765b30f7ba6c062d2c112e1fbb3425c84d21b14d317fb" }
                val payload = JSONObject().apply {
                    put("jsonrpc", "2.0")
                    put("id", 78)
                    put("method", "tools/call")
                    put("params", JSONObject().apply {
                        put("name", "souly_bus_send")
                        put("arguments", JSONObject().apply {
                            put("from_account", "SoulyNet")
                            put("to_account", "SoulyHub")
                            put("message", "CMD #$cmdId: $statusText")
                        })
                    })
                }
                val req = Request.Builder()
                    .url("$base/mcp?token=$tok")
                    .post(payload.toString().toRequestBody(jsonMediaType))
                    .build()
                client.newCall(req).execute().close()
            }
        }
    }
}
