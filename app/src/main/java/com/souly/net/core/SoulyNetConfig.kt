package com.souly.net.core

import android.content.Context
import android.content.SharedPreferences

enum class BrowserMode(val labelAr: String) {
    ULTRA_LITE("Ultra-Lite"),
    WORK("Work"),
    FULL_AI("Full AI Pro")
}

data class AccountProfile(
    val code: String,
    val arabicName: String,
    val colorHex: String,
    val defaultUrl: String = "https://gemini.google.com/app"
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

    var background5Enabled: Boolean
        get() = prefs.getBoolean("bg_5_accounts", true)
        set(value) = prefs.edit().putBoolean("bg_5_accounts", value).apply()

    var autoConfirmEnabled: Boolean
        get() = prefs.getBoolean("auto_confirm", true)
        set(value) = prefs.edit().putBoolean("auto_confirm", value).apply()

    var autoThrottleMb: Int
        get() = prefs.getInt("auto_throttle_mb", 420)
        set(value) = prefs.edit().putInt("auto_throttle_mb", value.coerceIn(250, 900)).apply()

    var keepAliveLockedCount: Int
        get() = prefs.getInt("keep_alive_locked_count", 0)
        set(value) = prefs.edit().putInt("keep_alive_locked_count", value.coerceAtLeast(0)).apply()

    var lockedAccounts: Set<String>
        get() = prefs.getStringSet("locked_accounts", emptySet()) ?: emptySet()
        set(value) = prefs.edit().putStringSet("locked_accounts", value.toSet()).apply()

    fun isAccountLocked(accountCode: String): Boolean = lockedAccounts.contains(accountCode)

    fun saveAccountUrl(accountCode: String, url: String) {
        if (url.isNotBlank()) {
            prefs.edit().putString("acc_url_$accountCode", url).apply()
        }
    }

    fun getAccountUrl(accountCode: String): String {
        return prefs.getString("acc_url_$accountCode", "https://gemini.google.com/app")
            ?: "https://gemini.google.com/app"
    }

    companion object {
        val ACCOUNTS = listOf(
            AccountProfile("Account-1", "سولي", "#F59E0B"),
            AccountProfile("Account-2", "آدم", "#38BDF8"),
            AccountProfile("Account-3", "لارا", "#10B981"),
            AccountProfile("Account-4", "نوفا", "#A855F7"),
            AccountProfile("Account-5", "مايا", "#F43F5E")
        )
    }
}
