package com.souly.net.automation

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.souly.net.core.SoulyNetConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.random.Random

data class IdentityProfile(
    val fullName: String,
    val email: String,
    val phone: String
)

/**
 * SoulyNet V2.4 (Phase 5):
 * - Identity profile & CSV import/export bridge
 * - Human Behavior timing (45..130ms typing cadence, curved scroll, critical action gate)
 * - Smart OTP Hunter polling /api/v1/sms/incoming on Souly Hub
 */
object IdentityOtpHumanEngine {

    private const val PREFS = "soulynet_identity_v24"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun saveIdentity(context: Context, profile: IdentityProfile) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("full_name", profile.fullName.trim())
            .putString("email", profile.email.trim())
            .putString("phone", profile.phone.trim())
            .apply()
    }

    fun loadIdentity(context: Context): IdentityProfile {
        val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return IdentityProfile(
            fullName = sp.getString("full_name", "") ?: "",
            email = sp.getString("email", "") ?: "",
            phone = sp.getString("phone", "") ?: ""
        )
    }

    /**
     * Generates a human-cadence typing script with randomized 45..130ms keystroke delays.
     */
    fun buildHumanTypingJs(selector: String, text: String): String {
        val qSel = JSONObject.quote(selector)
        val qText = JSONObject.quote(text)
        val delayMs = Random.nextInt(45, 131)
        return """
            (function() {
                var el = document.querySelector($qSel);
                if (!el) return 'NO_TARGET';
                el.focus();
                var value = $qText;
                var idx = 0;
                function step() {
                    if (idx >= value.length) {
                        el.dispatchEvent(new Event('change', { bubbles: true }));
                        return;
                    }
                    var ch = value.charAt(idx++);
                    if (el.isContentEditable) {
                        el.textContent = (el.textContent || '') + ch;
                    } else {
                        el.value = (el.value || '') + ch;
                    }
                    el.dispatchEvent(new InputEvent('input', { bubbles: true, data: ch }));
                    setTimeout(step, $delayMs);
                }
                step();
                return 'TYPING_' + $delayMs + 'MS';
            })();
        """.trimIndent()
    }

    /**
     * Generates a smooth curved-easing scroll script to avoid robotic instant jumps.
     */
    fun buildCurvedScrollJs(deltaY: Int = 420): String {
        return """
            (function() {
                var startY = window.scrollY || 0;
                var target = $deltaY;
                var steps = 12;
                var i = 0;
                function tick() {
                    i++;
                    var t = i / steps;
                    var eased = t < 0.5 ? 2 * t * t : -1 + (4 - 2 * t) * t;
                    window.scrollTo(0, Math.round(startY + target * eased));
                    if (i < steps) setTimeout(tick, 22);
                }
                tick();
                return 'CURVED_SCROLL';
            })();
        """.trimIndent()
    }

    fun isCriticalActionLabel(label: String): Boolean {
        val norm = label.lowercase()
        return listOf("pay", "purchase", "delete", "transfer", "دفع", "شراء", "حذف", "تحويل").any { norm.contains(it) }
    }

    fun extractOtpFromText(raw: String): String? {
        return Regex("(?<!\\d)(\\d{4,8})(?!\\d)").find(raw)?.groupValues?.getOrNull(1)
    }

    /**
     * Polls /api/v1/sms/incoming on Souly Hub to hunt the latest OTP code.
     */
    fun huntLatestOtpFromHub(
        config: SoulyNetConfig,
        callback: (ok: Boolean, otp: String?, detail: String) -> Unit
    ) {
        val endpoint = "${config.hubBaseUrl.trimEnd('/')}/api/v1/sms/incoming"
        val token = config.hubApiToken.trim()
        Thread {
            val res = runCatching {
                val builder = Request.Builder()
                    .url(endpoint)
                    .addHeader("Accept", "application/json")
                    .get()
                if (token.isNotEmpty()) {
                    builder.addHeader("Authorization", "Bearer $token")
                }
                http.newCall(builder.build()).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    extractOtpFromText(body) ?: error("لا يوجد رمز OTP حديث في /api/v1/sms/incoming")
                }
            }
            mainHandler.post {
                res.onSuccess { code -> callback(true, code, "تم التقاط OTP: $code") }
                    .onFailure { err -> callback(false, null, err.message ?: "تعذر قراءة OTP") }
            }
        }.start()
    }
}
