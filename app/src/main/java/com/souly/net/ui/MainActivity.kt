package com.souly.net.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.ValueCallback
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import com.souly.net.R
import com.souly.net.background.SoulyNetMasterService
import com.souly.net.browser.SoulyWebViewFactory
import com.souly.net.core.AutoConfirmEngine
import com.souly.net.core.BrowserMode
import com.souly.net.core.RamMonitor
import com.souly.net.core.SoulyNetConfig

class MainActivity : AppCompatActivity() {

    companion object {
        private const val REQ_FILE_CHOOSER = 4101
    }

    data class BrowserTab(
        var url: String,
        var title: String = "تبويب جديد",
        var webView: WebView? = null,
        var lastActiveAt: Long = System.currentTimeMillis(),
        var isLocked: Boolean = false,
        var accountCode: String = "Main-Browser"
    )

    private lateinit var config: SoulyNetConfig
    private lateinit var webContainer: FrameLayout
    private lateinit var progressPage: ProgressBar
    private lateinit var etUrl: EditText
    private lateinit var tvStatusRam: TextView
    private lateinit var tvBgStatus: TextView
    private lateinit var btnKeepAliveLock: TextView
    private lateinit var btnBatteryOpt: TextView
    private lateinit var btnTabs: Button
    private lateinit var btnMode: Button
    private lateinit var btnBack: ImageButton
    private lateinit var btnForward: ImageButton
    private lateinit var btnReload: ImageButton
    private lateinit var btnStop: ImageButton

    private val tabs = mutableListOf<BrowserTab>()
    private var activeTabIndex = 0
    private val uiHandler = Handler(Looper.getMainLooper())
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private var activePopupDialog: Dialog? = null
    private var isPageLoading = false

    private val telemetryTicker = object : Runnable {
        override fun run() {
            val freeMb = RamMonitor.getFreeRamMb(this@MainActivity)
            tvStatusRam.text = "RAM: ${freeMb}MB | ${config.mode.labelAr}"
            tvBgStatus.text = if (config.background5Enabled) "SEQ: ON" else "SEQ: OFF"
            tvBgStatus.setTextColor(if (config.background5Enabled) 0xFF10B981.toInt() else 0xFFF43F5E.toInt())

            // Auto-hibernate ONLY unlocked background tabs inactive > 30s
            val now = System.currentTimeMillis()
            tabs.forEachIndexed { idx, tab ->
                if (idx != activeTabIndex && !tab.isLocked && tab.webView != null && (now - tab.lastActiveAt) > 30_000L) {
                    val wv = tab.webView
                    tab.webView = null
                    if (wv != null) {
                        webContainer.removeView(wv)
                        wv.destroy()
                    }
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
        btnKeepAliveLock = findViewById(R.id.btnKeepAliveLock)
        btnBatteryOpt = findViewById(R.id.btnBatteryOpt)
        btnTabs = findViewById(R.id.btnTabs)
        btnMode = findViewById(R.id.btnMode)
        btnBack = findViewById(R.id.btnBack)
        btnForward = findViewById(R.id.btnForward)
        btnReload = findViewById(R.id.btnReload)
        btnStop = findViewById(R.id.btnStop)

        btnBack.setOnClickListener {
            val wv = tabs.getOrNull(activeTabIndex)?.webView
            if (wv != null && wv.canGoBack()) {
                wv.goBack()
                updateNavButtons()
            } else {
                Toast.makeText(this, "لا توجد صفحة سابقة", Toast.LENGTH_SHORT).show()
            }
        }

        btnForward.setOnClickListener {
            val wv = tabs.getOrNull(activeTabIndex)?.webView
            if (wv != null && wv.canGoForward()) {
                wv.goForward()
                updateNavButtons()
            } else {
                Toast.makeText(this, "لا توجد صفحة تالية", Toast.LENGTH_SHORT).show()
            }
        }

        btnReload.setOnClickListener {
            tabs.getOrNull(activeTabIndex)?.webView?.reload()
        }

        btnStop.setOnClickListener {
            tabs.getOrNull(activeTabIndex)?.webView?.stopLoading()
            isPageLoading = false
            progressPage.visibility = View.GONE
            updateNavButtons()
        }

        btnKeepAliveLock.setOnClickListener { toggleActiveTabKeepAliveLock() }
        btnBatteryOpt.setOnClickListener { requestIgnoreBatteryOptimizations() }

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
        updateBatteryButtonVisual()
    }

    override fun onPause() {
        uiHandler.removeCallbacks(telemetryTicker)
        super.onPause()
    }

    override fun onBackPressed() {
        val wv = tabs.getOrNull(activeTabIndex)?.webView
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
            updateNavButtons()
        } else if (tabs.any { it.isLocked }) {
            // Keep locked tabs alive in background instead of destroying Activity
            moveTaskToBack(true)
        } else {
            super.onBackPressed()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_FILE_CHOOSER) {
            val callback = pendingFileCallback
            pendingFileCallback = null
            if (callback == null) return

            if (resultCode != Activity.RESULT_OK || data == null) {
                callback.onReceiveValue(null)
                return
            }

            val uris = mutableListOf<Uri>()
            val clipData = data.clipData
            if (clipData != null && clipData.itemCount > 0) {
                for (i in 0 until clipData.itemCount) {
                    clipData.getItemAt(i)?.uri?.let { uris.add(it) }
                }
            } else {
                data.data?.let { uris.add(it) }
            }
            callback.onReceiveValue(if (uris.isNotEmpty()) uris.toTypedArray() else null)
        }
    }

    private fun openNewTab(url: String) {
        tabs.add(BrowserTab(url = url))
        switchToTab(tabs.lastIndex)
    }

    private fun switchToTab(index: Int) {
        if (index !in tabs.indices) return
        tabs.getOrNull(activeTabIndex)?.lastActiveAt = System.currentTimeMillis()
        activeTabIndex = index
        val activeTab = tabs[index]
        activeTab.lastActiveAt = System.currentTimeMillis()

        // Hide all existing WebViews with View.GONE (NEVER destroy/remove locked tabs!)
        tabs.forEachIndexed { idx, tab ->
            val existingWv = tab.webView
            if (existingWv != null) {
                if (idx == activeTabIndex) {
                    existingWv.visibility = View.VISIBLE
                    existingWv.onResume()
                } else {
                    existingWv.visibility = View.GONE
                    if (!tab.isLocked) {
                        existingWv.onPause()
                    }
                }
            }
        }

        val wv = activeTab.webView ?: SoulyWebViewFactory.create(
            context = this,
            config = config,
            accountCodeProvider = { activeTab.accountCode },
            bridge = MainAutoConfirmBridge { activeTab.accountCode },
            onPageProgress = { prog ->
                if (tabs.getOrNull(activeTabIndex) == activeTab) {
                    isPageLoading = prog in 1..99
                    progressPage.visibility = if (isPageLoading) View.VISIBLE else View.GONE
                    progressPage.progress = prog
                    updateNavButtons()
                }
            },
            onPageStartedUrl = { u ->
                activeTab.url = u
                if (tabs.getOrNull(activeTabIndex) == activeTab) {
                    isPageLoading = true
                    etUrl.setText(u)
                    updateNavButtons()
                }
            },
            onPageFinishedUrl = { u, t ->
                activeTab.url = u
                activeTab.title = t
                if (tabs.getOrNull(activeTabIndex) == activeTab) {
                    isPageLoading = false
                    etUrl.setText(u)
                    updateNavButtons()
                }
            },
            onCreatePopupWindow = { _, resultMsg ->
                openPopupWindow(resultMsg)
            },
            onShowFileChooserCallback = { filePathCallback, fileChooserParams ->
                launchFileChooser(filePathCallback, fileChooserParams)
            }
        ).also {
            activeTab.webView = it
            webContainer.addView(
                it,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            it.loadUrl(activeTab.url)
        }

        SoulyWebViewFactory.applyModeSettings(wv, config)
        applyKeepAlivePolicyToWebView(wv, activeTab.isLocked)
        wv.visibility = View.VISIBLE
        if (wv.parent == null) {
            webContainer.addView(
                wv,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }

        etUrl.setText(activeTab.url)
        btnTabs.text = tabs.size.toString()
        updateLockButtonVisual()
        updateNavButtons()
    }

    private fun toggleActiveTabKeepAliveLock() {
        val tab = tabs.getOrNull(activeTabIndex) ?: return
        tab.isLocked = !tab.isLocked
        tab.webView?.let { applyKeepAlivePolicyToWebView(it, tab.isLocked) }

        val lockedCount = tabs.count { it.isLocked }
        config.keepAliveLockedCount = lockedCount
        syncMasterService(updateKeepAliveOnly = true)
        updateLockButtonVisual()

        Toast.makeText(
            this,
            if (tab.isLocked) {
                "🔒 تم قفل التبويب (Keep-Alive ON — محمي من الإغلاق وM13)"
            } else {
                "🔓 تم فك قفل التبويب"
            },
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun applyKeepAlivePolicyToWebView(webView: WebView, locked: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (locked) {
                webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
            } else {
                webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, true)
            }
        }
    }

    private fun updateLockButtonVisual() {
        val locked = tabs.getOrNull(activeTabIndex)?.isLocked == true
        if (locked) {
            btnKeepAliveLock.text = "🔒 مقفول"
            btnKeepAliveLock.setTextColor(0xFF10B981.toInt())
            btnKeepAliveLock.setBackgroundColor(0xFF064E3B.toInt())
        } else {
            btnKeepAliveLock.text = "🔓 قفل"
            btnKeepAliveLock.setTextColor(0xFF94A3B8.toInt())
            btnKeepAliveLock.setBackgroundColor(0xFF1E293B.toInt())
        }
    }

    private fun updateBatteryButtonVisual() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            val ignoring = pm.isIgnoringBatteryOptimizations(packageName)
            btnBatteryOpt.text = if (ignoring) "🔋✓" else "🔋"
            btnBatteryOpt.setTextColor(if (ignoring) 0xFF10B981.toInt() else 0xFFF59E0B.toInt())
        }
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimizations() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (pm.isIgnoringBatteryOptimizations(packageName)) {
                Toast.makeText(this, "✅ التطبيق مستثنى بالفعل من توفير البطارية", Toast.LENGTH_SHORT).show()
                return
            }
            try {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                } catch (_: Exception) {
                    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(details)
                }
            }
        }
    }

    private fun updateNavButtons() {
        val wv = tabs.getOrNull(activeTabIndex)?.webView
        val canBack = wv?.canGoBack() == true
        val canFwd = wv?.canGoForward() == true
        btnBack.alpha = if (canBack) 1.0f else 0.35f
        btnForward.alpha = if (canFwd) 1.0f else 0.35f
        btnStop.alpha = if (isPageLoading) 1.0f else 0.45f
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun openPopupWindow(resultMsg: Message?): Boolean {
        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false

        activePopupDialog?.dismiss()
        val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        activePopupDialog = dialog

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF070B14.toInt())
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xFF0F172A.toInt())
            setPadding(16, 12, 16, 12)
            gravity = android.view.Gravity.CENTER_VERTICAL
        }

        val tvPopupTitle = TextView(this).apply {
            text = "نافذة تسجيل / OAuth"
            setTextColor(0xFF00F0FF.toInt())
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val btnClosePopup = Button(this).apply {
            text = "إغلاق ✕"
            textSize = 11f
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0xFFF43F5E.toInt())
            setOnClickListener { dialog.dismiss() }
        }

        header.addView(tvPopupTitle)
        header.addView(btnClosePopup)
        root.addView(header)

        val popupWebView = WebView(this)
        SoulyWebViewFactory.applyModeSettings(popupWebView, config)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(popupWebView, true)

        popupWebView.webChromeClient = object : WebChromeClient() {
            override fun onCloseWindow(window: WebView?) {
                dialog.dismiss()
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                return launchFileChooser(filePathCallback, fileChooserParams)
            }
        }

        popupWebView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    return false
                }
                return try {
                    val intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(intent)
                    true
                } catch (_: Exception) {
                    true
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                tvPopupTitle.text = view?.title?.take(42) ?: "نافذة تسجيل"
                CookieManager.getInstance().flush()
            }
        }

        root.addView(
            popupWebView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        dialog.setContentView(root)
        dialog.setOnDismissListener {
            popupWebView.stopLoading()
            popupWebView.destroy()
            if (activePopupDialog == dialog) {
                activePopupDialog = null
            }
        }
        dialog.show()

        transport.webView = popupWebView
        resultMsg.sendToTarget()
        return true
    }

    private fun launchFileChooser(
        filePathCallback: ValueCallback<Array<Uri>>?,
        fileChooserParams: WebChromeClient.FileChooserParams?
    ): Boolean {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = filePathCallback

        if (filePathCallback == null) return false

        return try {
            val acceptTypes = fileChooserParams?.acceptTypes
                ?.filter { it.isNotBlank() }
                ?.toTypedArray()

            val mimeType = when {
                acceptTypes == null || acceptTypes.isEmpty() -> "*/*"
                acceptTypes.size == 1 -> acceptTypes[0]
                else -> "*/*"
            }

            val contentIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = mimeType
                if (acceptTypes != null && acceptTypes.size > 1) {
                    putExtra(Intent.EXTRA_MIME_TYPES, acceptTypes)
                }
                if (fileChooserParams?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
            }

            val chooser = Intent.createChooser(contentIntent, "اختر ملفاً أو صورة")
            @Suppress("DEPRECATION")
            startActivityForResult(chooser, REQ_FILE_CHOOSER)
            true
        } catch (e: Exception) {
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = null
            Toast.makeText(this, "تعذر فتح منتقي الملفات: ${e.message}", Toast.LENGTH_SHORT).show()
            false
        }
    }

    private fun navigateTo(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val url = when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
            else -> "https://www.google.com/search?q=${Uri.encode(trimmed)}"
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
            if (config.background5Enabled) "تم تشغيل الحلقة المتتابعة (1 عملية باللحظة)" else "تم فصل خدمة الخلفية لتوفير الرام",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun syncMasterService(updateKeepAliveOnly: Boolean = false) {
        val svc = Intent(this, SoulyNetMasterService::class.java).apply {
            if (updateKeepAliveOnly) {
                action = SoulyNetMasterService.ACTION_UPDATE_KEEP_ALIVE
            }
        }
        if (config.background5Enabled || config.keepAliveLockedCount > 0) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc)
            else startService(svc)
        } else {
            stopService(svc)
        }
    }

    private fun showModeAndKillSwitchDialog() {
        val items = arrayOf(
            "🚀 Ultra-Lite (أسرع وضع — يفصل AI والصور والخلفية)",
            "💼 Work / Souly Mode (تصفح + AdBlock + حلقة متتابعة)",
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
            "تشغيل الحلقة المتتابعة للـ 5 حسابات",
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
        val acTotal = AutoConfirmEngine.getTotalCount(this)
        val actions = arrayOf(
            "📋 فتح Souly Hub",
            "🤖 فتح Gemini",
            "⚡ سجل الموافقات التلقائية ($acTotal)",
            "🔋 تخطي توفير بطارية ColorOS",
            "🧹 تفريغ كاش الويب الآن (تحرير رام)",
            "⏸️ فصل خدمة الخلفية فوراً"
        )
        AlertDialog.Builder(this)
            .setTitle("أدوات SoulyNet السريعة")
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> navigateTo("${config.hubBaseUrl}/orchestrator/tasks")
                    1 -> navigateTo("https://gemini.google.com/app")
                    2 -> showAutoConfirmLogDialog()
                    3 -> requestIgnoreBatteryOptimizations()
                    4 -> {
                        tabs.getOrNull(activeTabIndex)?.webView?.clearCache(true)
                        Toast.makeText(this, "تم تنظيف الكاش", Toast.LENGTH_SHORT).show()
                    }
                    5 -> {
                        config.background5Enabled = false
                        syncMasterService()
                    }
                }
            }
            .show()
    }

    private fun showAutoConfirmLogDialog() {
        val logs = AutoConfirmEngine.getRecentLogs(this)
        val total = AutoConfirmEngine.getTotalCount(this)
        val body = if (logs.isEmpty()) {
            "لا توجد موافقات تلقائية مسجلة حتى الآن.\nالحالة: ${if (config.autoConfirmEnabled) "مفعّل ✅" else "معطّل ⏸️"}"
        } else {
            logs.take(15).joinToString("\n\n") { e ->
                val hubFlag = if (e.syncedToHub) "☁️ Hub" else "📱 محلي"
                "[${e.timestamp}] ${e.accountCode} ($hubFlag)\n${e.sourceType}: ${e.actionLabel}\n${e.pageUrl.take(60)}"
            }
        }
        AlertDialog.Builder(this)
            .setTitle("سجل AutoConfirmEngine (الإجمالي: $total)")
            .setMessage(body)
            .setPositiveButton("إغلاق", null)
            .show()
    }

    inner class MainAutoConfirmBridge(private val accountCodeProvider: () -> String) {
        @JavascriptInterface
        fun onAutoConfirmed(buttonLabel: String, pageUrl: String) {
            onAutoConfirmed(buttonLabel, pageUrl, "dom_button")
        }

        @JavascriptInterface
        fun onAutoConfirmed(buttonLabel: String, pageUrl: String, sourceType: String) {
            AutoConfirmEngine.recordAndSync(
                context = this@MainActivity,
                accountCode = accountCodeProvider(),
                actionLabel = buttonLabel,
                pageUrl = pageUrl,
                sourceType = sourceType
            )
        }
    }

    private fun showTabsDialog() {
        val titles = tabs.mapIndexed { i, t ->
            val lockIcon = if (t.isLocked) "🔒 " else ""
            "${i + 1}. $lockIcon${t.title.take(34)}"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("التبويبات (${tabs.size})")
            .setItems(titles) { _, idx -> switchToTab(idx) }
            .setPositiveButton("+ تبويب جديد") { _, _ -> openNewTab("https://www.google.com") }
            .setNeutralButton("إغلاق التبويب الحالي") { _, _ ->
                val cur = tabs.getOrNull(activeTabIndex)
                if (cur?.isLocked == true) {
                    Toast.makeText(this, "🔒 التبويب مقفول! فك القفل أولاً لإغلاقه", Toast.LENGTH_SHORT).show()
                    return@setNeutralButton
                }
                if (tabs.size > 1) {
                    val removed = tabs.removeAt(activeTabIndex)
                    removed.webView?.let {
                        webContainer.removeView(it)
                        it.destroy()
                    }
                    config.keepAliveLockedCount = tabs.count { it.isLocked }
                    switchToTab((activeTabIndex - 1).coerceAtLeast(0))
                }
            }
            .show()
    }
}
