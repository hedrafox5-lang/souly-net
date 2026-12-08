package com.souly.net.ui

import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.WebView
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import com.souly.net.R
import com.souly.net.background.SoulyNetMasterService
import com.souly.net.browser.SoulyWebViewFactory
import com.souly.net.core.BrowserMode
import com.souly.net.core.RamMonitor
import com.souly.net.core.SoulyNetConfig

class MainActivity : AppCompatActivity() {

    data class BrowserTab(
        var url: String,
        var title: String = "تبويب جديد",
        var webView: WebView? = null,
        var lastActiveAt: Long = System.currentTimeMillis()
    )

    private lateinit var config: SoulyNetConfig
    private lateinit var webContainer: FrameLayout
    private lateinit var progressPage: ProgressBar
    private lateinit var etUrl: EditText
    private lateinit var tvStatusRam: TextView
    private lateinit var tvBgStatus: TextView
    private lateinit var btnTabs: Button
    private lateinit var btnMode: Button

    private val tabs = mutableListOf<BrowserTab>()
    private var activeTabIndex = 0
    private val uiHandler = Handler(Looper.getMainLooper())

    private val telemetryTicker = object : Runnable {
        override fun run() {
            val freeMb = RamMonitor.getFreeRamMb(this@MainActivity)
            tvStatusRam.text = "RAM: ${freeMb}MB | ${config.mode.labelAr}"
            tvBgStatus.text = if (config.background5Enabled) "5-BG: ON" else "5-BG: OFF"
            tvBgStatus.setTextColor(if (config.background5Enabled) 0xFF10B981.toInt() else 0xFFF43F5E.toInt())

            // Auto-hibernate background tabs inactive > 30s
            val now = System.currentTimeMillis()
            tabs.forEachIndexed { idx, tab ->
                if (idx != activeTabIndex && tab.webView != null && (now - tab.lastActiveAt) > 30_000L) {
                    tab.webView?.destroy()
                    tab.webView = null
                }
            }
            uiHandler.postDelayed(this, 4000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        config = SoulyNetConfig(this)

        webContainer = findViewById(R.id.webContainer)
        progressPage = findViewById(R.id.progressPage)
        etUrl = findViewById(R.id.etUrl)
        tvStatusRam = findViewById(R.id.tvStatusRam)
        tvBgStatus = findViewById(R.id.tvBgStatus)
        btnTabs = findViewById(R.id.btnTabs)
        btnMode = findViewById(R.id.btnMode)

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener {
            val wv = tabs.getOrNull(activeTabIndex)?.webView
            if (wv != null && wv.canGoBack()) wv.goBack() else finish()
        }

        etUrl.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                navigateTo(etUrl.text.toString())
                true
            } else false
        }

        btnMode.setOnClickListener { showModeAndKillSwitchDialog() }
        findViewById<Button>(R.id.btnAiMenu).setOnClickListener { showAiAndHubSheet() }
        btnTabs.setOnClickListener { showTabsDialog() }
        tvBgStatus.setOnClickListener { toggleBackground5Quick() }

        val initialUrl = intent?.dataString ?: "https://soulyp.fr-1.paas.massivegrid.net/hub"
        openNewTab(initialUrl)
        syncMasterService()
    }

    override fun onResume() {
        super.onResume()
        uiHandler.post(telemetryTicker)
    }

    override fun onPause() {
        uiHandler.removeCallbacks(telemetryTicker)
        super.onPause()
    }

    private fun openNewTab(url: String) {
        tabs.add(BrowserTab(url = url))
        switchToTab(tabs.lastIndex)
    }

    private fun switchToTab(index: Int) {
        if (index !in tabs.indices) return
        tabs.getOrNull(activeTabIndex)?.lastActiveAt = System.currentTimeMillis()
        activeTabIndex = index
        val tab = tabs[index]
        tab.lastActiveAt = System.currentTimeMillis()

        webContainer.removeAllViews()
        val wv = tab.webView ?: SoulyWebViewFactory.create(
            context = this,
            config = config,
            onPageProgress = { prog ->
                progressPage.visibility = if (prog in 1..99) View.VISIBLE else View.GONE
                progressPage.progress = prog
            },
            onPageFinishedUrl = { u, t ->
                tab.url = u
                tab.title = t
                if (tabs.getOrNull(activeTabIndex) == tab) {
                    etUrl.setText(u)
                }
            }
        ).also {
            tab.webView = it
            it.loadUrl(tab.url)
        }
        SoulyWebViewFactory.applyModeSettings(wv, config)
        webContainer.addView(wv)
        etUrl.setText(tab.url)
        btnTabs.text = tabs.size.toString()
    }

    private fun navigateTo(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val url = when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
            else -> "https://www.google.com/search?q=${android.net.Uri.encode(trimmed)}"
        }
        tabs.getOrNull(activeTabIndex)?.let {
            it.url = url
            it.webView?.loadUrl(url)
        }
    }

    private fun toggleBackground5Quick() {
        config.background5Enabled = !config.background5Enabled
        syncMasterService()
        Toast.makeText(
            this,
            if (config.background5Enabled) "تم تشغيل خدمة الـ 5 حسابات الخلفية" else "تم فصل خدمة الـ 5 حسابات لتوفير الرام",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun syncMasterService() {
        val svc = Intent(this, SoulyNetMasterService::class.java)
        if (config.background5Enabled) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc)
            else startService(svc)
        } else {
            stopService(svc)
        }
    }

    private fun showModeAndKillSwitchDialog() {
        val items = arrayOf(
            "🚀 Ultra-Lite (أسرع وضع — يفصل AI والصور والخلفية)",
            "💼 Work / Souly Mode (تصفح + AdBlock + 5 حسابات خلفية)",
            "🤖 Full AI Pro (تفعيل كل القدرات)",
            "⚙️ تخصيص مفاتيح الفصل + إعدادات Hub API"
        )
        AlertDialog.Builder(this)
            .setTitle("وضع التشغيل ومفاتيح الفصل")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> config.mode = BrowserMode.ULTRA_LITE
                    1 -> config.mode = BrowserMode.WORK
                    2 -> config.mode = BrowserMode.FULL_AI
                    3 -> showGranularKillSwitches()
                }
                tabs.getOrNull(activeTabIndex)?.webView?.let {
                    SoulyWebViewFactory.applyModeSettings(it, config)
                }
                syncMasterService()
            }
            .show()
    }

    private fun showGranularKillSwitches() {
        val labels = arrayOf(
            "مانع الإعلانات الشبكي (AdBlock)",
            "تحميل الصور",
            "تشغيل الـ 5 حسابات في الخلفية",
            "Allow & Confirm التلقائي للأذونات",
            "مساعد AI العائم"
        )
        val checked = booleanArrayOf(
            config.adBlockEnabled,
            config.imagesEnabled,
            config.background5Enabled,
            config.autoConfirmEnabled,
            config.aiFloatEnabled
        )
        AlertDialog.Builder(this)
            .setTitle("فصل/تشغيل الميزات يدوياً")
            .setMultiChoiceItems(labels, checked) { _, idx, isChecked ->
                checked[idx] = isChecked
            }
            .setPositiveButton("حفظ") { _, _ ->
                config.adBlockEnabled = checked[0]
                config.imagesEnabled = checked[1]
                config.background5Enabled = checked[2]
                config.autoConfirmEnabled = checked[3]
                config.aiFloatEnabled = checked[4]
                tabs.getOrNull(activeTabIndex)?.webView?.let {
                    SoulyWebViewFactory.applyModeSettings(it, config)
                }
                syncMasterService()
            }
            .setNeutralButton("إعداد Token Hub") { _, _ -> showHubConfigDialog() }
            .show()
    }

    private fun showHubConfigDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 20, 36, 10)
        }
        val etHub = EditText(this).apply { setText(config.hubBaseUrl); hint = "Hub Base URL" }
        val etTok = EditText(this).apply { setText(config.hubApiToken); hint = "Sanctum / MCP Token" }
        box.addView(etHub)
        box.addView(etTok)

        AlertDialog.Builder(this)
            .setTitle("ربط Souly Hub API")
            .setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                config.hubBaseUrl = etHub.text.toString()
                config.hubApiToken = etTok.text.toString()
                syncMasterService()
            }
            .show()
    }

    private fun showAiAndHubSheet() {
        val actions = arrayOf(
            "📋 فتح Souly Hub",
            "🤖 فتح Gemini",
            "🧹 تفريغ كاش الويب الآن (تحرير رام)",
            "⏸️ فصل خدمة الخلفية فوراً"
        )
        AlertDialog.Builder(this)
            .setTitle("أدوات SoulyNet السريعة")
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> navigateTo("${config.hubBaseUrl}/orchestrator/tasks")
                    1 -> navigateTo("https://gemini.google.com/app")
                    2 -> {
                        tabs.getOrNull(activeTabIndex)?.webView?.clearCache(true)
                        Toast.makeText(this, "تم تنظيف الكاش", Toast.LENGTH_SHORT).show()
                    }
                    3 -> {
                        config.background5Enabled = false
                        syncMasterService()
                    }
                }
            }
            .show()
    }

    private fun showTabsDialog() {
        val titles = tabs.mapIndexed { i, t -> "${i + 1}. ${t.title.take(36)}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("التبويبات (${tabs.size})")
            .setItems(titles) { _, idx -> switchToTab(idx) }
            .setPositiveButton("+ تبويب جديد") { _, _ -> openNewTab("https://www.google.com") }
            .setNeutralButton("إغلاق التبويب الحالي") { _, _ ->
                if (tabs.size > 1) {
                    tabs.removeAt(activeTabIndex).webView?.destroy()
                    switchToTab((activeTabIndex - 1).coerceAtLeast(0))
                }
            }
            .show()
    }
}
