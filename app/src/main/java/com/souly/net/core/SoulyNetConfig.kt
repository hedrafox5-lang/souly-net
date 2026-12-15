package com.souly.net.core

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class BrowserMode(val labelAr: String) {
    ULTRA_LITE("Ultra-Lite"),
    WORK("Work"),
    FULL_AI("Full AI Pro")
}

data class AccountProfile(
    val code: String,
    val indexLabel: String,
    val arabicName: String,
    val colorHex: String,
    val defaultUrl: String = "https://gemini.google.com/app"
)

data class PromptTemplate(
    val id: Int,
    var icon: String,
    var label: String,
    var content: String
)

data class QuickReplyItem(
    val label: String,
    val prompt: String
)

data class AutoHideRule(
    val key: String,
    val group: String,
    val labelAr: String,
    val cssSelector: String,
    val defaultHidden: Boolean
)

class SoulyNetConfig(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("soulynet_prefs", Context.MODE_PRIVATE)

    var hubBaseUrl: String
        get() = prefs.getString("hub_base_url", "https://soulyp.fr-1.paas.massivegrid.net/hub")
            ?: "https://soulyp.fr-1.paas.massivegrid.net/hub"
        set(value) = prefs.edit().putString("hub_base_url", value.trimEnd('/')).apply()

    var hubApiToken: String
        get() = prefs.getString("hub_api_token", "") ?: ""
        set(value) = prefs.edit().putString("hub_api_token", value.trim()).apply()

    var mode: BrowserMode
        get() = runCatching {
            BrowserMode.valueOf(prefs.getString("mode", BrowserMode.WORK.name) ?: BrowserMode.WORK.name)
        }.getOrDefault(BrowserMode.WORK)
        set(value) {
            prefs.edit().putString("mode", value.name).apply()
            when (value) {
                BrowserMode.ULTRA_LITE -> {
                    adBlockEnabled = true
                    imagesEnabled = false
                    aiFloatEnabled = false
                    userscriptsEnabled = false
                    background5Enabled = false
                }
                BrowserMode.WORK -> {
                    adBlockEnabled = true
                    imagesEnabled = true
                    aiFloatEnabled = false
                    userscriptsEnabled = true
                    background5Enabled = true
                }
                BrowserMode.FULL_AI -> {
                    adBlockEnabled = true
                    imagesEnabled = true
                    aiFloatEnabled = true
                    userscriptsEnabled = true
                    background5Enabled = true
                }
            }
        }

    var adBlockEnabled: Boolean
        get() = prefs.getBoolean("ad_block", true)
        set(value) = prefs.edit().putBoolean("ad_block", value).apply()

    var imagesEnabled: Boolean
        get() = prefs.getBoolean("images_enabled", true)
        set(value) = prefs.edit().putBoolean("images_enabled", value).apply()

    var aiFloatEnabled: Boolean
        get() = prefs.getBoolean("ai_float", false)
        set(value) = prefs.edit().putBoolean("ai_float", value).apply()

    var userscriptsEnabled: Boolean
        get() = prefs.getBoolean("userscripts", true)
        set(value) = prefs.edit().putBoolean("userscripts", value).apply()

    var nativeInputBarEnabled: Boolean
        get() = prefs.getBoolean("native_input_bar", true)
        set(value) = prefs.edit().putBoolean("native_input_bar", value).apply()

    var hideWebInputEnabled: Boolean
        get() = prefs.getBoolean("hide_web_input", true)
        set(value) = prefs.edit().putBoolean("hide_web_input", value).apply()

    var trimTurboEnabled: Boolean
        get() = prefs.getBoolean("trim_turbo_enabled", true)
        set(value) = prefs.edit().putBoolean("trim_turbo_enabled", value).apply()

    var trimDomKeepCount: Int
        get() = prefs.getInt("trim_dom_keep_count", 14).coerceIn(4, 60)
        set(value) = prefs.edit().putInt("trim_dom_keep_count", value.coerceIn(4, 60)).apply()

    var desktopModeEnabled: Boolean
        get() = prefs.getBoolean("desktop_mode", false)
        set(value) = prefs.edit().putBoolean("desktop_mode", value).apply()

    var textZoomPercent: Int
        get() = prefs.getInt("text_zoom_percent", 100).coerceIn(70, 180)
        set(value) = prefs.edit().putInt("text_zoom_percent", value.coerceIn(70, 180)).apply()

    var activeAccountCode: String
        get() = prefs.getString("active_account_code", "Account-1") ?: "Account-1"
        set(value) = prefs.edit().putString("active_account_code", value).apply()

    var background5Enabled: Boolean
        get() = prefs.getBoolean("bg_5_accounts", true)
        set(value) = prefs.edit().putBoolean("bg_5_accounts", value).apply()

    var autoConfirmEnabled: Boolean
        get() = prefs.getBoolean("auto_confirm", true)
        set(value) = prefs.edit().putBoolean("auto_confirm", value).apply()

    var autoThrottleMb: Int
        get() = prefs.getInt("auto_throttle_mb", 420)
        set(value) = prefs.edit().putInt("auto_throttle_mb", value.coerceIn(250, 900)).apply()

    var tabsViewMode: String
        get() = prefs.getString("tabs_view_mode", "cards") ?: "cards"
        set(value) = prefs.edit().putString("tabs_view_mode", if (value == "list") "list" else "cards").apply()

    var settingsViewMode: String
        get() = prefs.getString("settings_view_mode", "cards") ?: "cards"
        set(value) = prefs.edit().putString("settings_view_mode", if (value == "list") "list" else "cards").apply()

    var quantumBarStyle: String
        get() = prefs.getString("quantum_bar_style", "neon") ?: "neon"
        set(value) = prefs.edit().putString("quantum_bar_style", value).apply()

    var quantumBarPosition: String
        get() = prefs.getString("quantum_bar_position", "top_below") ?: "top_below"
        set(value) = prefs.edit().putString("quantum_bar_position", value).apply()

    var keepAliveLockedCount: Int
        get() = prefs.getInt("keep_alive_locked_count", 0)
        set(value) = prefs.edit().putInt("keep_alive_locked_count", value.coerceAtLeast(0)).apply()

    var lockedAccounts: Set<String>
        get() = prefs.getStringSet("locked_accounts", emptySet()) ?: emptySet()
        set(value) = prefs.edit().putStringSet("locked_accounts", value.toSet()).apply()

    var quickNotes: String
        get() = prefs.getString("souly_v22_notes", prefs.getString("quick_notes", "") ?: "") ?: ""
        set(value) = prefs.edit().putString("souly_v22_notes", value).apply()

    fun isAutoHideRuleEnabled(ruleKey: String): Boolean {
        val rule = AUTO_HIDE_RULES.firstOrNull { it.key == ruleKey } ?: return false
        return prefs.getBoolean("autohide_$ruleKey", rule.defaultHidden)
    }

    fun setAutoHideRuleEnabled(ruleKey: String, hidden: Boolean) {
        prefs.edit().putBoolean("autohide_$ruleKey", hidden).apply()
    }

    fun buildAutoHideInjectorJs(): String {
        val activeSelectors = AUTO_HIDE_RULES
            .filter { isAutoHideRuleEnabled(it.key) }
            .map { it.cssSelector }
        val css = if (activeSelectors.isEmpty()) {
            ""
        } else {
            activeSelectors.joinToString("\n") { "$it { display: none !important; }" }
        }
        val escaped = JSONObject.quote(css)
        return """
            (function() {
                var id = 'souly-v21-autohide-style';
                var el = document.getElementById(id);
                var css = $escaped;
                if (!css) {
                    if (el && el.parentNode) el.parentNode.removeChild(el);
                    return 'CLEARED';
                }
                if (!el) {
                    el = document.createElement('style');
                    el.id = id;
                    (document.head || document.documentElement).appendChild(el);
                }
                el.textContent = css;
                return 'APPLIED';
            })();
        """.trimIndent()
    }

    fun appendNoteLine(snippet: String) {
        val clean = snippet.trim()
        if (clean.isEmpty()) return
        val cur = quickNotes.trim()
        quickNotes = if (cur.isEmpty()) clean else "$cur\n---\n$clean"
    }

    fun isAccountLocked(accountCode: String): Boolean = lockedAccounts.contains(accountCode)

    fun saveAccountUrl(accountCode: String, url: String) {
        if (url.isNotBlank() && !isTargetUrlPinned(accountCode)) {
            prefs.edit().putString("acc_url_$accountCode", url).apply()
        }
    }

    fun pinTargetUrl(accountCode: String, url: String) {
        if (url.isNotBlank()) {
            prefs.edit()
                .putString("acc_url_$accountCode", url)
                .putString("target_url_$accountCode", url)
                .apply()
        }
    }

    fun clearPinnedTargetUrl(accountCode: String) {
        prefs.edit().remove("target_url_$accountCode").apply()
    }

    fun isTargetUrlPinned(accountCode: String): Boolean {
        return !prefs.getString("target_url_$accountCode", null).isNullOrBlank()
    }

    fun getAccountUrl(accountCode: String): String {
        val pinned = prefs.getString("target_url_$accountCode", null)
        if (!pinned.isNullOrBlank()) return pinned
        return prefs.getString("acc_url_$accountCode", "https://gemini.google.com/app")
            ?: "https://gemini.google.com/app"
    }

    fun getTemplates(): MutableList<PromptTemplate> {
        val raw = prefs.getString("sv5_templates_v11_json", null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                val list = mutableListOf<PromptTemplate>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val def = DEFAULT_TEMPLATES.getOrElse(i) { DEFAULT_TEMPLATES.last() }
                    list.add(
                        PromptTemplate(
                            id = o.optInt("id", i + 1),
                            icon = o.optString("icon", def.icon),
                            label = o.optString("label", def.label),
                            content = o.optString("content", def.content)
                        )
                    )
                }
                if (list.size == 10) return list
            }
        }
        return DEFAULT_TEMPLATES.map { it.copy() }.toMutableList()
    }

    fun saveTemplates(templates: List<PromptTemplate>) {
        val arr = JSONArray()
        templates.take(10).forEachIndexed { idx, t ->
            arr.put(
                JSONObject().apply {
                    put("id", idx + 1)
                    put("icon", t.icon)
                    put("label", t.label)
                    put("content", t.content)
                }
            )
        }
        prefs.edit().putString("sv5_templates_v11_json", arr.toString()).apply()
    }

    fun exportAllPrefsJson(): JSONObject {
        val obj = JSONObject()
        prefs.all.forEach { (k, v) ->
            when (v) {
                is Set<*> -> obj.put(k, JSONArray(v.toList()))
                else -> obj.put(k, v)
            }
        }
        return obj
    }

    fun importAllPrefsJson(obj: JSONObject) {
        val ed = prefs.edit()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.get(k)
            when (v) {
                is Boolean -> ed.putBoolean(k, v)
                is Int -> ed.putInt(k, v)
                is Long -> ed.putLong(k, v)
                is Double -> ed.putFloat(k, v.toFloat())
                is String -> ed.putString(k, v)
                is JSONArray -> {
                    val set = mutableSetOf<String>()
                    for (i in 0 until v.length()) set.add(v.optString(i))
                    ed.putStringSet(k, set)
                }
            }
        }
        ed.apply()
    }

    companion object {
        /**
         * Domain-aware gate: returns true ONLY on gemini.google.com pages.
         */
        fun isGeminiUrl(rawUrl: String?): Boolean {
            if (rawUrl.isNullOrBlank()) return false
            val host = runCatching { Uri.parse(rawUrl).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
            return host == "gemini.google.com" || host.endsWith(".gemini.google.com")
        }

        val AUTO_HIDE_RULES = listOf(
            AutoHideRule(
                key = "disclaimer_footer",
                group = "Gemini",
                labelAr = "إخفاء شريط التنبيه السفلي",
                cssSelector = ".hallucination-disclaimer, footer.disclaimer, [data-test-id='disclaimer']",
                defaultHidden = true
            ),
            AutoHideRule(
                key = "promo_banners",
                group = "عام",
                labelAr = "إخفاء بانرات الترقية والعروض",
                cssSelector = "[data-test-id='upgrade-banner'], .upsell-banner, .promo-banner",
                defaultHidden = true
            ),
            AutoHideRule(
                key = "suggestion_chips",
                group = "Gemini",
                labelAr = "إخفاء شرائح الاقتراحات العلوية",
                cssSelector = ".zero-state-suggestions, [data-test-id='suggestions-container']",
                defaultHidden = false
            ),
            AutoHideRule(
                key = "cookie_popups",
                group = "عام",
                labelAr = "إخفاء نوافذ ملفات الارتباط المزعجة",
                cssSelector = "#onetrust-banner-sdk, .cookie-banner, [aria-label*='cookie' i]",
                defaultHidden = true
            )
        )

        val ACCOUNTS = listOf(
            AccountProfile("Account-1", "1", "سولي", "#F59E0B"),
            AccountProfile("Account-2", "2", "آدم", "#38BDF8"),
            AccountProfile("Account-3", "3", "لارا", "#10B981"),
            AccountProfile("Account-4", "4", "نوفا", "#A855F7"),
            AccountProfile("Account-5", "5", "مايا", "#F43F5E")
        )

        val QUICK_REPLIES = listOf(
            QuickReplyItem("✓ موافق", "موافق، اعتمد ونفّذ مباشرة."),
            QuickReplyItem("✕ ارفض", "ارفض هذا الخيار واقترح بديلاً أنظف."),
            QuickReplyItem("⏩ كمّل", "كمّل من النقطة التي توقفت عندها مباشرة."),
            QuickReplyItem("📝 لخّص", "لخّص النقاط الأساسية باختصار شديد."),
            QuickReplyItem("⚡ نفّذ", "نفّذ فوراً خطوة بخطوة بدون مقدمات."),
            QuickReplyItem("🔧 صحّح", "صحّح الخطأ وأعطني النسخة النهائية السليمة فقط."),
            QuickReplyItem("🔁 أعد المحاولة", "أعد المحاولة بطريقة أبسط وأكثر استقراراً.")
        )

        val DEFAULT_TEMPLATES = listOf(
            PromptTemplate(1, "⚡", "تنفيذ فوري", "ابدأ التنفيذ الفوري خطوة بخطوة بدون مقدمات وأخبرني عند الانتهاء."),
            PromptTemplate(2, "1", "خطوة واحدة", "ركّز على خطوة واحدة فقط الآن وأكملها بنسبة 100% قبل الانتقال للتالية."),
            PromptTemplate(3, "⚖", "مقارنة", "قارن الخيارات في جدول مختصر مع التوصية العملية الأنسب لـ Android 8.1 / 3GB RAM."),
            PromptTemplate(4, "🔍", "فحص دقيق", "راجع الكود التالي بدقة واذكر الأخطاء المحتملة والإصلاح المباشر فقط:\n"),
            PromptTemplate(5, "⚙", "إعداد/ضبط", "اضبط الإعدادات المطلوبة بأقل استهلاك للذاكرة وأعلى استقرار."),
            PromptTemplate(6, "5", "5 نقاط", "لخّص الإجابة في 5 نقاط عملية قصيرة ومباشرة."),
            PromptTemplate(7, "ع", "صياغة عربية", "أعد صياغة النص التالي بعربية واضحة واحترافية ومختصرة:\n"),
            PromptTemplate(8, "E", "English", "Translate cleanly to concise, natural technical English:\n"),
            PromptTemplate(9, "★", "أفضل حل", "أعطني أفضل حل جاهز للإنتاج مباشرة دون بدائل مشتتة."),
            PromptTemplate(10, "✨", "تحسين شامل", "حسّن الأداء وتجربة الاستخدام في المخرج التالي مع الحفاظ على التوافق التام:\n")
        )
    }
}
