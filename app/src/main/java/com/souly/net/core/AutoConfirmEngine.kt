package com.souly.net.core

import android.content.Context
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class AutoConfirmLogEntry(
    val timestamp: String,
    val accountCode: String,
    val actionLabel: String,
    val pageUrl: String,
    val sourceType: String,
    val syncedToHub: Boolean
)

/**
 * Bilingual Safe AutoConfirmEngine for SoulyNet v1.1 Pro (Android 8.1 / API 27).
 * - Normalizes Arabic alef/hamza/diacritics/tatweel/whitespace & English casing.
 * - Checks Strict Negative Blocklist BEFORE exact positive matches so negative
 *   buttons like "عدم السماح" or "Don't allow" are NEVER clicked.
 */
object AutoConfirmEngine {

    private const val PREFS_NAME = "soulynet_autoconfirm_logs"
    private const val KEY_LOGS = "logs_json"
    private const val KEY_TOTAL = "total_count"
    private const val MAX_LOGS = 40

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val recentDedupe = ConcurrentHashMap<String, Long>()
    private val dateFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    const val AUTO_CONFIRM_SCRIPT: String = """
        (function() {
            if (window.__soulyAutoConfirmV11Installed) return;
            window.__soulyAutoConfirmV11Installed = true;

            function normalizeText(raw) {
                return String(raw || '')
                    .replace(/[\u064B-\u065F\u0670\u0640]/g, '')
                    .replace(/[أإآٱ]/g, 'ا')
                    .replace(/ؤ/g, 'و')
                    .replace(/ئ/g, 'ي')
                    .replace(/ى/g, 'ي')
                    .replace(/[\u200B-\u200F\u202A-\u202E\uFEFF]/g, '')
                    .replace(/['’`]/g, "'")
                    .replace(/\s+/g, ' ')
                    .trim()
                    .toLowerCase();
            }

            const POSITIVE_RAW = [
                'السماح دائماً',
                'السماح دائما',
                'السماح',
                'السماح مرة واحدة',
                'سماح',
                'التأكيد دائماً',
                'التأكيد دائما',
                'تأكيد',
                'تاكيد',
                'موافق',
                'متابعة',
                'استمرار',
                'Always allow',
                'Allow',
                'Allow once',
                'Always confirm',
                'Confirm',
                'Continue',
                'Approve',
                'Accept'
            ];

            const BLOCKLIST_RAW = [
                'عدم',
                'لا تسمح',
                'رفض',
                'إلغاء',
                'الغاء',
                'تراجع',
                'حظر',
                'Deny',
                "Don't allow",
                'Do not allow',
                'Reject',
                'Cancel',
                'Decline',
                'Block',
                'Dismiss',
                'Close'
            ];

            const POSITIVE_SET = new Set(POSITIVE_RAW.map(normalizeText));
            const BLOCKLIST_NORM = BLOCKLIST_RAW.map(normalizeText);

            function isSafePositiveLabel(rawLabel) {
                const norm = normalizeText(rawLabel);
                if (!norm || norm.length > 36) return false;
                for (let i = 0; i < BLOCKLIST_NORM.length; i++) {
                    if (norm.indexOf(BLOCKLIST_NORM[i]) !== -1) {
                        return false;
                    }
                }
                return POSITIVE_SET.has(norm);
            }

            window.__soulyIsSafeAutoConfirmLabel = isSafePositiveLabel;

            const clickedSet = new WeakSet();
            let lastClickAt = 0;
            let debounceTimer = null;

            function collectButtons(root, out) {
                if (!root) return;
                const nodes = root.querySelectorAll(
                    'button, [role="button"], input[type="submit"], input[type="button"], a[role="button"], mwc-button, md-filled-button, md-text-button, paper-button'
                );
                for (let i = 0; i < nodes.length; i++) {
                    out.push(nodes[i]);
                }
                const all = root.querySelectorAll('*');
                for (let j = 0; j < all.length && j < 400; j++) {
                    if (all[j].shadowRoot) {
                        collectButtons(all[j].shadowRoot, out);
                    }
                }
            }

            function extractLabel(el) {
                const raw = (el.innerText || el.textContent || el.value || el.getAttribute('aria-label') || el.getAttribute('title') || '').trim();
                return raw.replace(/\s+/g, ' ');
            }

            function tryAutoConfirm() {
                const now = Date.now();
                if (now - lastClickAt < 1000) return;
                const btns = [];
                collectButtons(document, btns);

                for (let i = 0; i < btns.length; i++) {
                    const el = btns[i];
                    if (!el || el.disabled || clickedSet.has(el)) continue;
                    if (el.getAttribute('aria-disabled') === 'true') continue;
                    if (el.closest && (el.closest('.souly-code-bar') || el.closest('.sv5-bubble-bar'))) continue;

                    const rect = el.getBoundingClientRect();
                    if (rect.width <= 0 || rect.height <= 0) continue;

                    const label = extractLabel(el);
                    if (!isSafePositiveLabel(label)) continue;

                    lastClickAt = now;
                    clickedSet.add(el);
                    try { el.click(); } catch (_) {}
                    try {
                        const b = window.SoulyNetBridge;
                        if (b && b.onAutoConfirmed) {
                            if (b.onAutoConfirmed.length >= 3) {
                                b.onAutoConfirmed(label, location.href, 'dom_button');
                            } else {
                                b.onAutoConfirmed(label, location.href);
                            }
                        }
                    } catch (_) {}
                    break;
                }
            }

            function scheduleScan() {
                if (debounceTimer) clearTimeout(debounceTimer);
                debounceTimer = setTimeout(tryAutoConfirm, 280);
            }

            const obs = new MutationObserver(scheduleScan);
            if (document.body) {
                obs.observe(document.body, { childList: true, subtree: true, attributes: true, attributeFilter: ['disabled', 'aria-hidden', 'style', 'class'] });
                setTimeout(tryAutoConfirm, 450);
            } else {
                document.addEventListener('DOMContentLoaded', function() {
                    if (document.body) {
                        obs.observe(document.body, { childList: true, subtree: true });
                        setTimeout(tryAutoConfirm, 450);
                    }
                });
            }
        })();
    """

    fun normalizeLabel(raw: String): String {
        return raw
            .replace(Regex("[\\u064B-\\u065F\\u0670\\u0640]"), "")
            .replace(Regex("[أإآٱ]"), "ا")
            .replace('ؤ', 'و')
            .replace('ئ', 'ي')
            .replace('ى', 'ي')
            .replace(Regex("[\\u200B-\\u200F\\u202A-\\u202E\\uFEFF]"), "")
            .replace(Regex("['’`]"), "'")
            .replace(Regex("\\s+"), " ")
            .trim()
            .lowercase(Locale.ROOT)
    }

    private val blocklistNorm = listOf(
        "عدم", "لا تسمح", "رفض", "إلغاء", "الغاء", "تراجع", "حظر",
        "Deny", "Don't allow", "Do not allow", "Reject", "Cancel", "Decline", "Block", "Dismiss", "Close"
    ).map { normalizeLabel(it) }

    private val positiveNormSet = setOf(
        "السماح دائماً", "السماح دائما", "السماح", "السماح مرة واحدة", "سماح",
        "التأكيد دائماً", "التأكيد دائما", "تأكيد", "تاكيد", "موافق", "متابعة", "استمرار",
        "Always allow", "Allow", "Allow once", "Always confirm", "Confirm", "Continue", "Approve", "Accept"
    ).map { normalizeLabel(it) }.toSet()

    fun isSafePositiveLabel(label: String): Boolean {
        val norm = normalizeLabel(label)
        if (norm.isEmpty() || norm.length > 36) return false
        if (blocklistNorm.any { norm.contains(it) }) return false
        return positiveNormSet.contains(norm)
    }

    fun handlePermissionRequest(
        context: Context,
        enabled: Boolean,
        accountCode: String,
        pageUrl: String,
        request: PermissionRequest?
    ): Boolean {
        if (!enabled || request == null) return false
        request.grant(request.resources)
        val resSummary = request.resources.joinToString(",") { it.substringAfterLast('.') }
        recordAndSync(context, accountCode, "Permission: $resSummary", pageUrl, "permission_request")
        return true
    }

    fun handleGeolocation(
        context: Context,
        enabled: Boolean,
        accountCode: String,
        origin: String?,
        callback: GeolocationPermissions.Callback?
    ): Boolean {
        if (!enabled || callback == null) return false
        callback.invoke(origin, true, false)
        recordAndSync(context, accountCode, "Geolocation Allow", origin ?: "about:blank", "geolocation")
        return true
    }

    fun handleJsConfirm(
        context: Context,
        enabled: Boolean,
        accountCode: String,
        url: String?,
        message: String?,
        result: JsResult?
    ): Boolean {
        if (!enabled || result == null) return false
        val msg = (message ?: "").trim()
        val normMsg = normalizeLabel(msg)
        if (blocklistNorm.any { normMsg.contains(it) && (normMsg.contains("delete") || normMsg.contains("حذف") || normMsg.contains("الغاء")) }) {
            return false
        }
        result.confirm()
        val label = "JS Confirm: ${(message ?: "OK").take(48)}"
        recordAndSync(context, accountCode, label, url ?: "about:blank", "js_confirm")
        return true
    }

    fun handleJsAlert(
        context: Context,
        enabled: Boolean,
        accountCode: String,
        url: String?,
        message: String?,
        result: JsResult?
    ): Boolean {
        if (!enabled || result == null) return false
        result.confirm()
        val label = "JS Alert: ${(message ?: "OK").take(48)}"
        recordAndSync(context, accountCode, label, url ?: "about:blank", "js_alert")
        return true
    }

    fun handleJsPrompt(
        context: Context,
        enabled: Boolean,
        accountCode: String,
        url: String?,
        message: String?,
        defaultValue: String?,
        result: JsPromptResult?
    ): Boolean {
        if (!enabled || result == null) return false
        result.confirm(defaultValue ?: "")
        val label = "JS Prompt: ${(message ?: "OK").take(48)}"
        recordAndSync(context, accountCode, label, url ?: "about:blank", "js_prompt")
        return true
    }

    fun handleJsBeforeUnload(
        context: Context,
        enabled: Boolean,
        accountCode: String,
        url: String?,
        result: JsResult?
    ): Boolean {
        if (!enabled || result == null) return false
        result.confirm()
        recordAndSync(context, accountCode, "Leave Page Confirm", url ?: "about:blank", "js_beforeunload")
        return true
    }

    fun recordAndSync(
        context: Context,
        accountCode: String,
        actionLabel: String,
        pageUrl: String,
        sourceType: String = "dom_button",
        hubUrlOverride: String? = null,
        hubTokenOverride: String? = null
    ) {
        val dedupeKey = "$accountCode|$sourceType|$actionLabel|$pageUrl"
        val now = System.currentTimeMillis()
        val prev = recentDedupe[dedupeKey]
        if (prev != null && now - prev < 1500L) return
        recentDedupe[dedupeKey] = now

        val appCtx = context.applicationContext
        val cfg = SoulyNetConfig(appCtx)
        val hubUrl = (hubUrlOverride ?: cfg.hubBaseUrl).trimEnd('/')
        val hubToken = (hubTokenOverride ?: cfg.hubApiToken).trim()
        val ts = dateFmt.format(Date(now))

        Thread {
            val synced = postToHub(hubUrl, hubToken, accountCode, actionLabel, pageUrl, sourceType)
            appendLocalLog(
                appCtx,
                AutoConfirmLogEntry(
                    timestamp = ts,
                    accountCode = accountCode,
                    actionLabel = actionLabel,
                    pageUrl = pageUrl,
                    sourceType = sourceType,
                    syncedToHub = synced
                )
            )
        }.start()
    }

    private fun postToHub(
        hubUrl: String,
        hubToken: String,
        accountCode: String,
        actionLabel: String,
        pageUrl: String,
        sourceType: String
    ): Boolean {
        if (hubToken.isBlank() || hubUrl.isBlank()) return false
        val payload = JSONObject().apply {
            put("account_code", accountCode)
            put("action_label", actionLabel)
            put("page_url", pageUrl)
            put("source_type", sourceType)
        }
        val req = Request.Builder()
            .url("$hubUrl/api/v1/soulynet/auto-confirm-logs")
            .addHeader("Authorization", "Bearer $hubToken")
            .addHeader("Accept", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return runCatching {
            http.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    @Synchronized
    private fun appendLocalLog(context: Context, entry: AutoConfirmLogEntry) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = runCatching {
            JSONArray(prefs.getString(KEY_LOGS, "[]") ?: "[]")
        }.getOrElse { JSONArray() }

        val obj = JSONObject().apply {
            put("ts", entry.timestamp)
            put("acc", entry.accountCode)
            put("label", entry.actionLabel)
            put("url", entry.pageUrl)
            put("src", entry.sourceType)
            put("synced", entry.syncedToHub)
        }
        val next = JSONArray().apply { put(obj) }
        for (i in 0 until minOf(arr.length(), MAX_LOGS - 1)) {
            next.put(arr.get(i))
        }
        val total = prefs.getInt(KEY_TOTAL, 0) + 1
        prefs.edit()
            .putString(KEY_LOGS, next.toString())
            .putInt(KEY_TOTAL, total)
            .apply()
    }

    @Synchronized
    fun getRecentLogs(context: Context): List<AutoConfirmLogEntry> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = runCatching {
            JSONArray(prefs.getString(KEY_LOGS, "[]") ?: "[]")
        }.getOrElse { JSONArray() }
        val out = ArrayList<AutoConfirmLogEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                AutoConfirmLogEntry(
                    timestamp = o.optString("ts", ""),
                    accountCode = o.optString("acc", ""),
                    actionLabel = o.optString("label", ""),
                    pageUrl = o.optString("url", ""),
                    sourceType = o.optString("src", "dom_button"),
                    syncedToHub = o.optBoolean("synced", false)
                )
            )
        }
        return out
    }

    fun getTotalCount(context: Context): Int {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_TOTAL, 0)
    }
}
