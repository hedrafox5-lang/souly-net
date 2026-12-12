package com.souly.net.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.souly.net.R
import com.souly.net.background.SoulyNetMasterService
import com.souly.net.browser.SoulyWebViewFactory
import com.souly.net.core.AutoConfirmEngine
import com.souly.net.core.BrowserMode
import com.souly.net.core.PromptTemplate
import com.souly.net.core.RamMonitor
import com.souly.net.core.SoulyBrowserStore
import com.souly.net.core.SoulyHubSyncClient
import com.souly.net.core.SoulyNetConfig
import com.souly.net.core.SoulyWebSuiteJs
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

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
    private lateinit var omniboxSuggestionsBox: LinearLayout
    private lateinit var findInPageBar: LinearLayout
    private lateinit var etFindQuery: EditText
    private lateinit var tvStatusRam: TextView
    private lateinit var tvBgStatus: TextView
    private lateinit var btnKeepAliveLock: TextView
    private lateinit var btnBatteryOpt: TextView
    private lateinit var btnTabs: TextView
    private lateinit var btnMode: TextView
    private lateinit var btnAiMenu: TextView
    private lateinit var btnBack: TextView
    private lateinit var btnForward: TextView
    private lateinit var btnReload: TextView
    private lateinit var btnStop: TextView
    private lateinit var btnToggleInputBar: TextView

    // Native Command Dock views
    private lateinit var layoutNativeInputBar: LinearLayout
    private lateinit var accountSwitcherContainer: LinearLayout
    private lateinit var quickRepliesContainer: LinearLayout
    private lateinit var templateButtonsContainer: LinearLayout
    private lateinit var btnUndoPrompt: TextView
    private lateinit var etQuickPrompt: EditText
    private lateinit var tvPromptCounter: TextView
    private lateinit var btnSendPrompt: TextView
    private lateinit var btnSv5CopyResp: TextView
    private lateinit var btnSv5CopyCode: TextView
    private lateinit var btnSv5TrimDom: TextView
    private lateinit var btnSv5NotesSync: TextView
    private lateinit var btnSv5ToggleWebInput: TextView

    private val tabs = mutableListOf<BrowserTab>()
    private var activeTabIndex = 0
    private val uiHandler = Handler(Looper.getMainLooper())
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private var activePopupDialog: Dialog? = null
    private var isPageLoading = false
    private var lastComposerSnapshot: String = ""
    private var suppressUndoTrack = false

    private val telemetryTicker = object : Runnable {
        override fun run() {
            val freeMb = RamMonitor.getFreeRamMb(this@MainActivity)
            tvStatusRam.text = "RAM: ${freeMb}MB | v1.1 Pro"
            tvBgStatus.text = if (config.background5Enabled) "SEQ: ON" else "SEQ: OFF"
            tvBgStatus.setTextColor(if (config.background5Enabled) 0xFF10B981.toInt() else 0xFFF43F5E.toInt())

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

        bindViews()
        setupGlassChromeControls()
        setupOmniboxGesturesAndAutocomplete()
        setupFindInPage()
        setupNativeCommandDock()
        attachAllLongPressTooltips()

        val defaultAccount = SoulyNetConfig.ACCOUNTS.firstOrNull { it.code == config.activeAccountCode }
            ?: SoulyNetConfig.ACCOUNTS.first()
        val intentUrl = intent?.dataString
        openNewTab(
            url = if (!intentUrl.isNullOrBlank()) intentUrl else config.getAccountUrl(defaultAccount.code),
            accountCode = defaultAccount.code,
            title = "${defaultAccount.arabicName} — Gemini"
        )
        syncMasterService()

        SoulyHubSyncClient.pullFromHub(config) { ok, _ ->
            if (ok) {
                renderTemplateButtons()
                updateTrimDomButtonVisual()
            }
        }
    }

    private fun bindViews() {
        webContainer = findViewById(R.id.webContainer)
        progressPage = findViewById(R.id.progressPage)
        etUrl = findViewById(R.id.etUrl)
        omniboxSuggestionsBox = findViewById(R.id.omniboxSuggestionsBox)
        findInPageBar = findViewById(R.id.findInPageBar)
        etFindQuery = findViewById(R.id.etFindQuery)
        tvStatusRam = findViewById(R.id.tvStatusRam)
        tvBgStatus = findViewById(R.id.tvBgStatus)
        btnKeepAliveLock = findViewById(R.id.btnKeepAliveLock)
        btnBatteryOpt = findViewById(R.id.btnBatteryOpt)
        btnTabs = findViewById(R.id.btnTabs)
        btnMode = findViewById(R.id.btnMode)
        btnAiMenu = findViewById(R.id.btnAiMenu)
        btnBack = findViewById(R.id.btnBack)
        btnForward = findViewById(R.id.btnForward)
        btnReload = findViewById(R.id.btnReload)
        btnStop = findViewById(R.id.btnStop)
        btnToggleInputBar = findViewById(R.id.btnToggleInputBar)

        layoutNativeInputBar = findViewById(R.id.layoutNativeInputBar)
        accountSwitcherContainer = findViewById(R.id.accountSwitcherContainer)
        quickRepliesContainer = findViewById(R.id.quickRepliesContainer)
        templateButtonsContainer = findViewById(R.id.templateButtonsContainer)
        btnUndoPrompt = findViewById(R.id.btnUndoPrompt)
        etQuickPrompt = findViewById(R.id.etQuickPrompt)
        tvPromptCounter = findViewById(R.id.tvPromptCounter)
        btnSendPrompt = findViewById(R.id.btnSendPrompt)
        btnSv5CopyResp = findViewById(R.id.btnSv5CopyResp)
        btnSv5CopyCode = findViewById(R.id.btnSv5CopyCode)
        btnSv5TrimDom = findViewById(R.id.btnSv5TrimDom)
        btnSv5NotesSync = findViewById(R.id.btnSv5NotesSync)
        btnSv5ToggleWebInput = findViewById(R.id.btnSv5ToggleWebInput)
    }

    private fun setupGlassChromeControls() {
        btnKeepAliveLock.background = SoulyGlassUi.glassPillDrawable(0xFF131E36.toInt(), 0xFF334155.toInt(), 14f, 1)
        btnBatteryOpt.background = SoulyGlassUi.glassPillDrawable(0xFF131E36.toInt(), 0xFF334155.toInt(), 14f, 1)
        tvBgStatus.background = SoulyGlassUi.glassPillDrawable(0xFF0A2420.toInt(), 0xFF10B981.toInt(), 14f, 1)
        btnMode.background = SoulyGlassUi.glassPillDrawable(0xFF28174A.toInt(), 0xFF8B5CF6.toInt(), 14f, 1)
        btnAiMenu.background = SoulyGlassUi.glassPillDrawable(0xFF0D2842.toInt(), 0xFF00F0FF.toInt(), 14f, 1)
        btnTabs.background = SoulyGlassUi.glassPillDrawable(0xFF131E36.toInt(), 0xFF00F0FF.toInt(), 14f, 1)
        btnSendPrompt.background = SoulyGlassUi.glassPillDrawable(0xFF10B981.toInt(), 0xFF34D399.toInt(), 14f, 1)
        btnUndoPrompt.background = SoulyGlassUi.glassPillDrawable(0xFF131E36.toInt(), 0xFF334155.toInt(), 14f, 1)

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
        btnMode.setOnClickListener { showModeAndKillSwitchDialog() }
        btnAiMenu.setOnClickListener { showChromeAndAiDrawer() }
        btnTabs.setOnClickListener { showTabsDialog() }
        tvBgStatus.setOnClickListener { toggleBackground5Quick() }
    }

    private fun attachAllLongPressTooltips() {
        SoulyGlassUi.attachLongPressTooltip(btnBack, "رجوع للصفحة السابقة")
        SoulyGlassUi.attachLongPressTooltip(btnForward, "تقدم للصفحة التالية")
        SoulyGlassUi.attachLongPressTooltip(btnReload, "إعادة تحميل الصفحة")
        SoulyGlassUi.attachLongPressTooltip(btnStop, "إيقاف التحميل")
        SoulyGlassUi.attachLongPressTooltip(btnToggleInputBar, "إظهار/إخفاء شريط الأوامر الأصلي")
        SoulyGlassUi.attachLongPressTooltip(btnKeepAliveLock, "قفل إبقاء التبويب حياً في الرام (Keep-Alive)")
        SoulyGlassUi.attachLongPressTooltip(btnBatteryOpt, "استثناء التطبيق من إيقاف البطارية")
        SoulyGlassUi.attachLongPressTooltip(btnUndoPrompt, "تراجع عن آخر تعديل في النص")
        SoulyGlassUi.attachLongPressTooltip(btnSendPrompt, "حقن النص وإرساله فوراً إلى Gemini")
        SoulyGlassUi.attachLongPressTooltip(btnSv5TrimDom, "تبديل وضع تخفيف DOM التيربو (⚡keep / ∞)")
        SoulyGlassUi.attachLongPressTooltip(btnAiMenu, "قائمة أدوات المتصفح والنسخ الاحتياطي")
        SoulyGlassUi.attachLongPressTooltip(btnTabs, "إدارة التبويبات المفتوحة")
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupOmniboxGesturesAndAutocomplete() {
        var downX = 0f
        etUrl.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> downX = ev.x
                MotionEvent.ACTION_UP -> {
                    val dx = ev.x - downX
                    if (abs(dx) > 130f && tabs.size > 1) {
                        val nextIdx = if (dx > 0) (activeTabIndex + 1) % tabs.size
                        else (activeTabIndex - 1 + tabs.size) % tabs.size
                        switchToTab(nextIdx)
                        Toast.makeText(this, "تبويب ${nextIdx + 1}/${tabs.size}", Toast.LENGTH_SHORT).show()
                        return@setOnTouchListener true
                    }
                }
            }
            false
        }

        etUrl.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                omniboxSuggestionsBox.visibility = View.GONE
                navigateTo(etUrl.text.toString())
                true
            } else false
        }

        etUrl.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                renderOmniboxSuggestions(etUrl.text.toString())
            } else {
                uiHandler.postDelayed({ omniboxSuggestionsBox.visibility = View.GONE }, 150L)
            }
        }

        etUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (etUrl.hasFocus()) {
                    renderOmniboxSuggestions(s?.toString().orEmpty())
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun renderOmniboxSuggestions(query: String) {
        val items = SoulyBrowserStore.getOmniboxSuggestions(this, query)
        omniboxSuggestionsBox.removeAllViews()
        if (items.isEmpty()) {
            omniboxSuggestionsBox.visibility = View.GONE
            return
        }
        items.forEach { (title, url) ->
            val tv = TextView(this).apply {
                text = title
                textSize = 12f
                maxLines = 1
                setTextColor(0xFFE2E8F0.toInt())
                setPadding(12, 10, 12, 10)
                setOnClickListener {
                    omniboxSuggestionsBox.visibility = View.GONE
                    etUrl.clearFocus()
                    navigateTo(url)
                }
            }
            omniboxSuggestionsBox.addView(tv)
        }
        omniboxSuggestionsBox.visibility = View.VISIBLE
    }

    private fun setupFindInPage() {
        findViewById<TextView>(R.id.btnFindNext).setOnClickListener {
            tabs.getOrNull(activeTabIndex)?.webView?.findNext(true)
        }
        findViewById<TextView>(R.id.btnFindPrev).setOnClickListener {
            tabs.getOrNull(activeTabIndex)?.webView?.findNext(false)
        }
        findViewById<TextView>(R.id.btnFindClose).setOnClickListener {
            findInPageBar.visibility = View.GONE
            tabs.getOrNull(activeTabIndex)?.webView?.clearMatches()
        }
        etFindQuery.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = s?.toString().orEmpty()
                val wv = tabs.getOrNull(activeTabIndex)?.webView
                if (q.isEmpty()) wv?.clearMatches() else wv?.findAllAsync(q)
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun setupNativeCommandDock() {
        applyNativeBarVisibility()
        updateWebInputToggleVisual()
        updateTrimDomButtonVisual()
        renderAccountSwitcher()
        renderQuickReplies()
        renderTemplateButtons()

        btnToggleInputBar.setOnClickListener {
            config.nativeInputBarEnabled = !config.nativeInputBarEnabled
            applyNativeBarVisibility()
            tabs.getOrNull(activeTabIndex)?.webView?.evaluateJavascript(
                SoulyWebSuiteJs.buildSetHideInputCall(config.hideWebInputEnabled && config.nativeInputBarEnabled),
                null
            )
        }

        btnUndoPrompt.setOnClickListener {
            val current = etQuickPrompt.text.toString()
            val prev = lastComposerSnapshot
            suppressUndoTrack = true
            etQuickPrompt.setText(prev)
            etQuickPrompt.setSelection(prev.length)
            suppressUndoTrack = false
            lastComposerSnapshot = current
        }

        etQuickPrompt.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                if (!suppressUndoTrack) {
                    lastComposerSnapshot = s?.toString().orEmpty()
                }
            }
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val txt = s?.toString().orEmpty().trim()
                val words = if (txt.isEmpty()) 0 else txt.split(Regex("\\s+")).size
                tvPromptCounter.text = "${words}ك"
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnSendPrompt.setOnClickListener {
            val txt = etQuickPrompt.text.toString().trim()
            if (txt.isEmpty()) {
                Toast.makeText(this, "اكتب نصاً أولاً", Toast.LENGTH_SHORT).show()
            } else {
                injectAndSendText(txt, clearComposer = true)
            }
        }

        btnSv5CopyResp.setOnClickListener {
            tabs.getOrNull(activeTabIndex)?.webView?.evaluateJavascript(SoulyWebSuiteJs.COPY_LAST_RESPONSE_JS) { res ->
                if (res != null && res.contains("EMPTY")) {
                    Toast.makeText(this, "لا يوجد رد لنسخه بعد", Toast.LENGTH_SHORT).show()
                }
            }
        }

        btnSv5CopyCode.setOnClickListener {
            tabs.getOrNull(activeTabIndex)?.webView?.evaluateJavascript(SoulyWebSuiteJs.COPY_LAST_CODE_JS) { res ->
                if (res != null && res.contains("EMPTY")) {
                    Toast.makeText(this, "لا يوجد كود لنسخه", Toast.LENGTH_SHORT).show()
                }
            }
        }

        btnSv5TrimDom.setOnClickListener {
            config.trimTurboEnabled = !config.trimTurboEnabled
            updateTrimDomButtonVisual()
            tabs.getOrNull(activeTabIndex)?.webView?.evaluateJavascript(
                SoulyWebSuiteJs.buildTrimDomCall(config.trimTurboEnabled, config.trimDomKeepCount)
            ) { res ->
                val hidden = res?.trim()?.toIntOrNull() ?: 0
                val label = if (config.trimTurboEnabled) "⚡${config.trimDomKeepCount} (إخفاء $hidden)" else "∞ عرض الكل"
                Toast.makeText(this, "trimDom: $label", Toast.LENGTH_SHORT).show()
            }
        }

        btnSv5NotesSync.setOnClickListener {
            showNotesAndSyncDialog()
        }

        btnSv5ToggleWebInput.setOnClickListener {
            config.hideWebInputEnabled = !config.hideWebInputEnabled
            updateWebInputToggleVisual()
            tabs.getOrNull(activeTabIndex)?.webView?.evaluateJavascript(
                SoulyWebSuiteJs.buildSetHideInputCall(config.hideWebInputEnabled && config.nativeInputBarEnabled),
                null
            )
        }
    }

    private fun applyNativeBarVisibility() {
        layoutNativeInputBar.visibility = if (config.nativeInputBarEnabled) View.VISIBLE else View.GONE
        btnToggleInputBar.alpha = if (config.nativeInputBarEnabled) 1.0f else 0.45f
    }

    private fun updateWebInputToggleVisual() {
        if (config.hideWebInputEnabled) {
            btnSv5ToggleWebInput.text = "👁️ الويب: مخفي"
            btnSv5ToggleWebInput.setTextColor(0xFF94A3B8.toInt())
        } else {
            btnSv5ToggleWebInput.text = "👁️ الويب: ظاهر"
            btnSv5ToggleWebInput.setTextColor(0xFF10B981.toInt())
        }
    }

    private fun updateTrimDomButtonVisual() {
        if (config.trimTurboEnabled) {
            btnSv5TrimDom.text = "⚡${config.trimDomKeepCount}"
            btnSv5TrimDom.setTextColor(0xFF10B981.toInt())
        } else {
            btnSv5TrimDom.text = "∞"
            btnSv5TrimDom.setTextColor(0xFFF59E0B.toInt())
        }
    }

    private fun renderAccountSwitcher() {
        accountSwitcherContainer.removeAllViews()
        val activeAcc = tabs.getOrNull(activeTabIndex)?.accountCode ?: config.activeAccountCode

        SoulyNetConfig.ACCOUNTS.forEach { acc ->
            val isSelected = acc.code == activeAcc
            val pinned = config.isTargetUrlPinned(acc.code)
            val accColor = Color.parseColor(acc.colorHex)
            val pill = TextView(this).apply {
                text = "${acc.indexLabel} ${acc.arabicName}${if (pinned) " 📌" else ""}"
                textSize = 10.5f
                paint.isFakeBoldText = true
                setTextColor(if (isSelected) 0xFF070B14.toInt() else accColor)
                setPadding(16, 4, 16, 4)
                background = SoulyGlassUi.glassPillDrawable(
                    fillColor = if (isSelected) accColor else 0xFF131E36.toInt(),
                    borderColor = accColor,
                    radiusPx = 20f,
                    strokePx = 1
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = 6 }
                setOnClickListener { switchToAccount(acc.code) }
                setOnLongClickListener {
                    val curUrl = tabs.getOrNull(activeTabIndex)?.url ?: acc.defaultUrl
                    if (config.isTargetUrlPinned(acc.code)) {
                        config.clearPinnedTargetUrl(acc.code)
                        Toast.makeText(this@MainActivity, "تم فك تثبيت رابط ${acc.arabicName}", Toast.LENGTH_SHORT).show()
                    } else {
                        config.pinTargetUrl(acc.code, curUrl)
                        Toast.makeText(this@MainActivity, "📌 تم تثبيت target_url لـ ${acc.arabicName}", Toast.LENGTH_SHORT).show()
                    }
                    renderAccountSwitcher()
                    true
                }
            }
            accountSwitcherContainer.addView(pill)
        }

        val btnNewChat = TextView(this).apply {
            text = "+"
            textSize = 13f
            paint.isFakeBoldText = true
            setTextColor(0xFF00F0FF.toInt())
            setPadding(16, 2, 16, 2)
            background = SoulyGlassUi.glassPillDrawable(0xFF131E36.toInt(), 0xFF00F0FF.toInt(), 20f, 1)
            setOnClickListener {
                openNewTab("https://gemini.google.com/app", activeAcc, "محادثة جديدة")
            }
        }
        SoulyGlassUi.attachLongPressTooltip(btnNewChat, "فتح محادثة Gemini جديدة")
        accountSwitcherContainer.addView(btnNewChat)
    }

    private fun renderQuickReplies() {
        quickRepliesContainer.removeAllViews()
        SoulyNetConfig.QUICK_REPLIES.forEach { item ->
            val pill = TextView(this).apply {
                text = item.label
                textSize = 10.5f
                setTextColor(0xFFE2E8F0.toInt())
                setPadding(14, 3, 14, 3)
                background = SoulyGlassUi.glassPillDrawable(0xFF14213D.toInt(), 0xFF334155.toInt(), 14f, 1)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = 6 }
                setOnClickListener {
                    injectAndSendText(item.prompt, clearComposer = false)
                }
            }
            SoulyGlassUi.attachLongPressTooltip(pill, "إرسال سريع: ${item.prompt}")
            quickRepliesContainer.addView(pill)
        }
    }

    private fun renderTemplateButtons() {
        templateButtonsContainer.removeAllViews()
        config.getTemplates().forEach { tpl ->
            val chip = TextView(this).apply {
                text = tpl.icon
                textSize = 11.5f
                gravity = Gravity.CENTER
                paint.isFakeBoldText = true
                setTextColor(0xFF00F0FF.toInt())
                minWidth = 34
                setPadding(12, 2, 12, 2)
                background = SoulyGlassUi.glassPillDrawable(0xFF131E36.toInt(), 0xFF2B3F66.toInt(), 12f, 1)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = 6 }
                setOnClickListener {
                    val cur = etQuickPrompt.text.toString()
                    val next = if (cur.isBlank()) tpl.content else "$cur\n${tpl.content}"
                    etQuickPrompt.setText(next)
                    etQuickPrompt.setSelection(next.length)
                }
                setOnLongClickListener {
                    showEditTemplateDialog(tpl)
                    true
                }
            }
            SoulyGlassUi.attachLongPressTooltip(chip, "${tpl.label} (اضغط مطولاً للتعديل)")
            templateButtonsContainer.addView(chip)
        }
    }

    private fun switchToAccount(accountCode: String) {
        val acc = SoulyNetConfig.ACCOUNTS.firstOrNull { it.code == accountCode } ?: return
        config.activeAccountCode = acc.code
        val existingIdx = tabs.indexOfFirst { it.accountCode == acc.code }
        if (existingIdx >= 0) {
            switchToTab(existingIdx)
        } else {
            openNewTab(
                url = config.getAccountUrl(acc.code),
                accountCode = acc.code,
                title = "${acc.arabicName} — Gemini"
            )
        }
        renderAccountSwitcher()
    }

    private fun injectAndSendText(promptText: String, clearComposer: Boolean) {
        val wv = tabs.getOrNull(activeTabIndex)?.webView
        if (wv == null) {
            Toast.makeText(this, "لا يوجد تبويب نشط", Toast.LENGTH_SHORT).show()
            return
        }
        wv.evaluateJavascript(SoulyWebSuiteJs.buildInjectAndSendCall(promptText)) { res ->
            if (res != null && res.contains("OK")) {
                if (clearComposer) etQuickPrompt.setText("")
            } else if (res != null && (res.contains("NOT_READY") || res.contains("NO_EDITOR"))) {
                val hideInput = config.hideWebInputEnabled && config.nativeInputBarEnabled
                wv.evaluateJavascript(
                    SoulyWebSuiteJs.buildInitScript(hideInput, config.trimTurboEnabled, config.trimDomKeepCount)
                ) {
                    uiHandler.postDelayed({
                        wv.evaluateJavascript(SoulyWebSuiteJs.buildInjectAndSendCall(promptText)) { retry ->
                            if (retry != null && retry.contains("OK")) {
                                if (clearComposer) etQuickPrompt.setText("")
                            } else {
                                Toast.makeText(this, "لم يُعثر على محرر Gemini في الصفحة", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }, 220L)
                }
            }
        }
    }

    private fun showEditTemplateDialog(tpl: PromptTemplate) {
        SoulyGlassUi.showGlassDialog(this, "تعديل القالب #${tpl.id} (${tpl.icon})", tpl.label, 0xFF00F0FF.toInt()) { box, dismiss ->
            val etLabel = EditText(this).apply {
                setText(tpl.label)
                setTextColor(0xFFF8FAFC.toInt())
                setHintTextColor(0xFF64748B.toInt())
                hint = "اسم القالب"
            }
            val etContent = EditText(this).apply {
                setText(tpl.content)
                setTextColor(0xFFF8FAFC.toInt())
                setHintTextColor(0xFF64748B.toInt())
                hint = "نص القالب"
                minLines = 3
            }
            box.addView(etLabel)
            box.addView(etContent)
            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "حفظ ومزامنة مع Hub", 0xFF064E3B.toInt(), 0xFF10B981.toInt()) {
                    val list = config.getTemplates()
                    val idx = list.indexOfFirst { it.id == tpl.id }
                    if (idx >= 0) {
                        list[idx].label = etLabel.text.toString().ifBlank { tpl.label }
                        list[idx].content = etContent.text.toString()
                        config.saveTemplates(list)
                        renderTemplateButtons()
                        SoulyHubSyncClient.pushToHub(config) { _, msg ->
                            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                    dismiss()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = 14 }
                }
            )
        }
    }

    private fun showNotesAndSyncDialog() {
        SoulyGlassUi.showGlassDialog(
            this,
            "📝 ملاحظات souly_v22_notes",
            "مزامنة ثنائية مع Souly Hub",
            0xFF8B5CF6.toInt()
        ) { box, dismiss ->
            val etNotes = EditText(this).apply {
                setText(config.quickNotes)
                setTextColor(0xFFF8FAFC.toInt())
                setHintTextColor(0xFF64748B.toInt())
                hint = "اكتب أو الصق ملاحظاتك السريعة..."
                minLines = 4
                gravity = Gravity.TOP or Gravity.START
            }
            box.addView(etNotes)
            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "💾 حفظ ورفع إلى Hub", 0xFF064E3B.toInt(), 0xFF10B981.toInt()) {
                    config.quickNotes = etNotes.text.toString()
                    SoulyHubSyncClient.pushToHub(config) { _, msg ->
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    }
                    dismiss()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = 12 }
                }
            )
            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "⬇️ جلب التحديثات من Hub", 0xFF13264A.toInt(), 0xFF00F0FF.toInt()) {
                    SoulyHubSyncClient.pullFromHub(config) { ok, msg ->
                        if (ok) renderTemplateButtons()
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    }
                    dismiss()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = 8 }
                }
            )
        }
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

    private fun openNewTab(url: String, accountCode: String = "Main-Browser", title: String = "تبويب جديد") {
        tabs.add(BrowserTab(url = url, title = title, accountCode = accountCode))
        switchToTab(tabs.lastIndex)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun switchToTab(index: Int) {
        if (index !in tabs.indices) return
        tabs.getOrNull(activeTabIndex)?.lastActiveAt = System.currentTimeMillis()
        activeTabIndex = index
        val activeTab = tabs[index]
        activeTab.lastActiveAt = System.currentTimeMillis()

        tabs.forEachIndexed { idx, tab ->
            val existingWv = tab.webView
            if (existingWv != null) {
                if (idx == activeTabIndex) {
                    existingWv.visibility = View.VISIBLE
                    existingWv.onResume()
                } else {
                    existingWv.visibility = View.GONE
                    if (!tab.isLocked) existingWv.onPause()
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
                SoulyBrowserStore.recordHistory(this, t, u)
                if (activeTab.accountCode.startsWith("Account-")) {
                    config.saveAccountUrl(activeTab.accountCode, u)
                }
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
            },
            onDownloadUrl = { url, ua, cd, mime ->
                handleDownload(url, ua, cd, mime)
            }
        ).also { created ->
            // Lightweight pull-to-refresh when scrolled to top
            var startY = 0f
            created.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> startY = ev.y
                    MotionEvent.ACTION_UP -> {
                        if (v.scrollY == 0 && (ev.y - startY) > 220f) {
                            created.reload()
                            Toast.makeText(this, "↻ تحديث الصفحة", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                false
            }
            activeTab.webView = created
            webContainer.addView(
                created,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            created.loadUrl(activeTab.url)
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
        renderAccountSwitcher()
    }

    private fun handleDownload(url: String, userAgent: String, contentDisposition: String, mimeType: String) {
        val filename = URLUtil.guessFileName(url, contentDisposition, mimeType)
        SoulyBrowserStore.recordDownload(this, filename, url)
        runCatching {
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(mimeType)
                addRequestHeader("User-Agent", userAgent)
                addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url))
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
            }
            val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(req)
            Toast.makeText(this, "⬇️ بدأ تنزيل $filename", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(this, "تعذر التنزيل: ${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleActiveTabKeepAliveLock() {
        val tab = tabs.getOrNull(activeTabIndex) ?: return
        tab.isLocked = !tab.isLocked
        tab.webView?.let { applyKeepAlivePolicyToWebView(it, tab.isLocked) }
        config.keepAliveLockedCount = tabs.count { it.isLocked }
        syncMasterService(updateKeepAliveOnly = true)
        updateLockButtonVisual()
        Toast.makeText(
            this,
            if (tab.isLocked) "🔒 التبويب مقفول (RENDERER_PRIORITY_IMPORTANT)" else "🔓 تم فك قفل التبويب",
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
            btnKeepAliveLock.background = SoulyGlassUi.glassPillDrawable(0xFF064E3B.toInt(), 0xFF10B981.toInt(), 14f, 1)
        } else {
            btnKeepAliveLock.text = "🔓 قفل"
            btnKeepAliveLock.setTextColor(0xFF94A3B8.toInt())
            btnKeepAliveLock.background = SoulyGlassUi.glassPillDrawable(0xFF131E36.toInt(), 0xFF334155.toInt(), 14f, 1)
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
                Toast.makeText(this, "✓ التطبيق مستثنى بالفعل من توفير البطارية", Toast.LENGTH_SHORT).show()
                return
            }
            runCatching {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                })
            }.onFailure {
                runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            }
        }
    }

    private fun updateNavButtons() {
        val wv = tabs.getOrNull(activeTabIndex)?.webView
        btnBack.alpha = if (wv?.canGoBack() == true) 1.0f else 0.35f
        btnForward.alpha = if (wv?.canGoForward() == true) 1.0f else 0.35f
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
            gravity = Gravity.CENTER_VERTICAL
        }
        val tvPopupTitle = TextView(this).apply {
            text = "نافذة تسجيل / OAuth"
            setTextColor(0xFF00F0FF.toInt())
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnClosePopup = SoulyGlassUi.makeGlassActionButton(this, "إغلاق ✕", 0xFF28121E.toInt(), 0xFFF43F5E.toInt(), 0xFFF43F5E.toInt()) {
            dialog.dismiss()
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
            ): Boolean = launchFileChooser(filePathCallback, fileChooserParams)
        }
        popupWebView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("http://") || url.startsWith("https://")) return false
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
        root.addView(popupWebView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        dialog.setContentView(root)
        dialog.setOnDismissListener {
            popupWebView.stopLoading()
            popupWebView.destroy()
            if (activePopupDialog == dialog) activePopupDialog = null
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
            val acceptTypes = fileChooserParams?.acceptTypes?.filter { it.isNotBlank() }?.toTypedArray()
            val contentIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = if (acceptTypes != null && acceptTypes.size == 1) acceptTypes[0] else "*/*"
                if (acceptTypes != null && acceptTypes.size > 1) {
                    putExtra(Intent.EXTRA_MIME_TYPES, acceptTypes)
                }
                if (fileChooserParams?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
            }
            @Suppress("DEPRECATION")
            startActivityForResult(Intent.createChooser(contentIntent, "اختر ملفاً أو صورة"), REQ_FILE_CHOOSER)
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
            if (config.background5Enabled) "تم تشغيل الحلقة المتتابعة" else "تم فصل خدمة الخلفية لتوفير الرام",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun syncMasterService(updateKeepAliveOnly: Boolean = false) {
        val svc = Intent(this, SoulyNetMasterService::class.java).apply {
            if (updateKeepAliveOnly) action = SoulyNetMasterService.ACTION_UPDATE_KEEP_ALIVE
        }
        if (config.background5Enabled || config.keepAliveLockedCount > 0) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc)
            else startService(svc)
        } else {
            stopService(svc)
        }
    }

    private fun showModeAndKillSwitchDialog() {
        SoulyGlassUi.showGlassMenu(
            this,
            "أوضاع التشغيل — SoulyNet v1.1 Pro",
            "الوضع الحالي: ${config.mode.labelAr}",
            0xFF8B5CF6.toInt(),
            listOf(
                "🚀 Ultra-Lite (أسرع وضع — بدون صور أو خلفية)" to {
                    config.mode = BrowserMode.ULTRA_LITE
                    reapplyActiveSettings()
                },
                "💼 Work / Souly Mode (تصفح + AdBlock + حلقة متتابعة)" to {
                    config.mode = BrowserMode.WORK
                    reapplyActiveSettings()
                },
                "🤖 Full AI Pro (تفعيل كل القدرات)" to {
                    config.mode = BrowserMode.FULL_AI
                    reapplyActiveSettings()
                },
                "🔑 إعداد رابط و Token Souly Hub" to { showHubConfigDialog() }
            )
        )
    }

    private fun reapplyActiveSettings() {
        tabs.getOrNull(activeTabIndex)?.webView?.let { SoulyWebViewFactory.applyModeSettings(it, config) }
        syncMasterService()
    }

    private fun showHubConfigDialog() {
        SoulyGlassUi.showGlassDialog(this, "ربط Souly Hub API", "يدعم Sanctum أو MCP (smcp_...)", 0xFF00F0FF.toInt()) { box, dismiss ->
            val etHub = EditText(this).apply {
                setText(config.hubBaseUrl)
                setTextColor(0xFFF8FAFC.toInt())
                hint = "Hub Base URL"
            }
            val etTok = EditText(this).apply {
                setText(config.hubApiToken)
                setTextColor(0xFFF8FAFC.toInt())
                hint = "Token"
            }
            box.addView(etHub)
            box.addView(etTok)
            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "حفظ الإعدادات", 0xFF064E3B.toInt(), 0xFF10B981.toInt()) {
                    config.hubBaseUrl = etHub.text.toString()
                    config.hubApiToken = etTok.text.toString()
                    syncMasterService()
                    dismiss()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = 12 }
                }
            )
        }
    }

    private fun showChromeAndAiDrawer() {
        val acTotal = AutoConfirmEngine.getTotalCount(this)
        val cur = tabs.getOrNull(activeTabIndex)
        val curUrl = cur?.url ?: "https://gemini.google.com/app"
        SoulyGlassUi.showGlassMenu(
            this,
            "أدوات SoulyNet v1.1 Pro",
            "تصميم زجاجي داكن متوافق مع OPPO A5s",
            0xFF00F0FF.toInt(),
            listOf(
                "🔎 البحث في الصفحة (Find in Page)" to {
                    findInPageBar.visibility = View.VISIBLE
                    etFindQuery.requestFocus()
                },
                "🖥 وضع الكمبيوتر: ${if (config.desktopModeEnabled) "مفعّل ✓" else "معطّل"}" to {
                    config.desktopModeEnabled = !config.desktopModeEnabled
                    reapplyActiveSettings()
                    cur?.webView?.reload()
                },
                "🔤 تكبير النص: ${config.textZoomPercent}% (+15%)" to {
                    config.textZoomPercent = if (config.textZoomPercent >= 160) 85 else config.textZoomPercent + 15
                    reapplyActiveSettings()
                },
                "📸 لقطة شاشة للصفحة الحالية" to { captureWebViewScreenshot() },
                "★ إضافة/إزالة الصفحة للمفضلة" to {
                    val added = SoulyBrowserStore.toggleBookmark(this, cur?.title ?: curUrl, curUrl)
                    Toast.makeText(this, if (added) "★ أُضيفت للمفضلة" else "أُزيلت من المفضلة", Toast.LENGTH_SHORT).show()
                },
                "🕒 السجل والمفضلة والتحميلات" to { showHistoryBookmarksDownloadsDialog() },
                "🔐 كلمات مرور Chrome CSV والتعبئة التلقائية" to { showAutofillAndCsvDialog() },
                "🍪 تصدير / استيراد Cookies (JSON)" to { showCookiesJsonDialog(curUrl) },
                "☁ نسخ احتياطي / استعادة (SoulyNet_Backups)" to { showBackupRestoreDialog(curUrl) },
                "⚡ سجل Auto-Confirm الآمن ($acTotal)" to { showAutoConfirmLogDialog() },
                "📋 فتح لوحة Souly Hub" to { navigateTo("${config.hubBaseUrl}/orchestrator/tasks") },
                "🧹 تفريغ كاش الويب الآن" to {
                    cur?.webView?.clearCache(true)
                    Toast.makeText(this, "تم تفريغ الكاش وتحرير الذاكرة", Toast.LENGTH_SHORT).show()
                }
            )
        )
    }

    private fun captureWebViewScreenshot() {
        val wv = tabs.getOrNull(activeTabIndex)?.webView ?: return
        if (wv.width <= 0 || wv.height <= 0) return
        runCatching {
            val bmp = Bitmap.createBitmap(wv.width, wv.height, Bitmap.Config.RGB_565)
            val canvas = Canvas(bmp)
            wv.draw(canvas)
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "SoulyNet")
            if (!dir.exists()) dir.mkdirs()
            val out = File(dir, "soulynet_${System.currentTimeMillis()}.png")
            FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 92, it) }
            bmp.recycle()
            Toast.makeText(this, "📸 حُفظت اللقطة: ${out.name}", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(this, "تعذر حفظ اللقطة: ${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showHistoryBookmarksDownloadsDialog() {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        SoulyBrowserStore.getBookmarks(this).take(8).forEach { b ->
            items.add("★ ${b.title}" to { navigateTo(b.url) })
        }
        SoulyBrowserStore.getHistory(this).take(10).forEach { h ->
            items.add("🕒 ${h.title}" to { navigateTo(h.url) })
        }
        SoulyBrowserStore.getDownloads(this).take(6).forEach { d ->
            items.add("⬇ ${d.filename} (${d.ts})" to { navigateTo(d.url) })
        }
        if (items.isEmpty()) {
            items.add("لا توجد سجلات محفوظة بعد" to {})
        }
        SoulyGlassUi.showGlassMenu(this, "المفضلة والسجل والتحميلات", null, 0xFF00F0FF.toInt(), items)
    }

    private fun showAutofillAndCsvDialog() {
        val creds = SoulyBrowserStore.getCredentials(this)
        SoulyGlassUi.showGlassDialog(
            this,
            "🔐 Chrome Passwords CSV & Autofill",
            "الحسابات المحفوظة: ${creds.size}",
            0xFFA855F7.toInt()
        ) { box, dismiss ->
            creds.take(6).forEach { entry ->
                box.addView(
                    SoulyGlassUi.makeGlassActionButton(this, "⚡ تعبئة: ${entry.name} (${entry.username})") {
                        tabs.getOrNull(activeTabIndex)?.webView?.evaluateJavascript(
                            SoulyBrowserStore.buildAutofillJs(entry)
                        ) { res ->
                            Toast.makeText(this, "Autofill: $res", Toast.LENGTH_SHORT).show()
                        }
                        dismiss()
                    }.apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = 8 }
                    }
                )
            }
            val etCsv = EditText(this).apply {
                hint = "الصق أسطر CSV: name,url,username,password"
                setTextColor(0xFFF8FAFC.toInt())
                setHintTextColor(0xFF64748B.toInt())
                minLines = 3
            }
            box.addView(etCsv)
            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "استيراد CSV", 0xFF064E3B.toInt(), 0xFF10B981.toInt()) {
                    val count = SoulyBrowserStore.importChromePasswordsCsv(this, etCsv.text.toString())
                    Toast.makeText(this, "تم استيراد $count حساب", Toast.LENGTH_SHORT).show()
                    dismiss()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = 8 }
                }
            )
            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "نسخ CSV المُصدَّر للحافظة") {
                    val csv = SoulyBrowserStore.exportChromePasswordsCsv(this)
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("ChromePasswordsCSV", csv))
                    Toast.makeText(this, "✓ تم نسخ CSV للحافظة", Toast.LENGTH_SHORT).show()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = 8 }
                }
            )
        }
    }

    private fun showCookiesJsonDialog(curUrl: String) {
        SoulyGlassUi.showGlassDialog(this, "🍪 إدارة Cookies (JSON)", curUrl.take(48), 0xFFF59E0B.toInt()) { box, dismiss ->
            val etJson = EditText(this).apply {
                setText(SoulyBrowserStore.exportCookiesJson(curUrl))
                setTextColor(0xFFF8FAFC.toInt())
                minLines = 5
            }
            box.addView(etJson)
            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "استيراد وتطبيق Cookies", 0xFF064E3B.toInt(), 0xFF10B981.toInt()) {
                    runCatching {
                        val n = SoulyBrowserStore.importCookiesJson(etJson.text.toString())
                        Toast.makeText(this, "✓ تم حقن $n كوكي", Toast.LENGTH_SHORT).show()
                    }.onFailure {
                        Toast.makeText(this, "JSON غير صالح: ${it.message}", Toast.LENGTH_SHORT).show()
                    }
                    dismiss()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = 8 }
                }
            )
        }
    }

    private fun showBackupRestoreDialog(curUrl: String) {
        SoulyGlassUi.showGlassMenu(
            this,
            "☁ النسخ الاحتياطي والاستعادة",
            "المسار: Download/SoulyNet_Backups (جاهز لمزامنة Drive)",
            0xFF10B981.toInt(),
            listOf(
                "💾 إنشاء نسخة احتياطية كاملة الآن" to {
                    runCatching {
                        val f = SoulyBrowserStore.exportFullBackup(this, config, curUrl)
                        Toast.makeText(this, "✓ حُفظت: ${f.name}", Toast.LENGTH_LONG).show()
                    }.onFailure {
                        Toast.makeText(this, "فشل النسخ: ${it.message}", Toast.LENGTH_SHORT).show()
                    }
                },
                "♻ استعادة أحدث نسخة من SoulyNet_Backups" to {
                    val (ok, msg) = SoulyBrowserStore.restoreLatestBackup(this, config)
                    if (ok) {
                        renderTemplateButtons()
                        updateTrimDomButtonVisual()
                        reapplyActiveSettings()
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            )
        )
    }

    private fun showAutoConfirmLogDialog() {
        val logs = AutoConfirmEngine.getRecentLogs(this)
        val total = AutoConfirmEngine.getTotalCount(this)
        val body = if (logs.isEmpty()) {
            "لا توجد موافقات تلقائية مسجلة حتى الآن.\nقائمة الحظر الصارمة مفعّلة لحماية أزرار الرفض والإلغاء."
        } else {
            logs.take(12).joinToString("\n\n") { e ->
                "[${e.timestamp}] ${e.accountCode}\n${e.sourceType}: ${e.actionLabel}"
            }
        }
        SoulyGlassUi.showGlassDialog(this, "⚡ سجل Auto-Confirm الآمن ($total)", "قائمة الحظر العربية/الإنجليزية مفعّلة", 0xFF10B981.toInt()) { box, _ ->
            box.addView(TextView(this).apply {
                text = body
                textSize = 12f
                setTextColor(0xFFE2E8F0.toInt())
            })
        }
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

        @JavascriptInterface
        fun copyToClipboard(text: String) {
            uiHandler.post {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("SoulyNet", text))
                Toast.makeText(this@MainActivity, "✓ تم النسخ للحافظة", Toast.LENGTH_SHORT).show()
            }
        }

        @JavascriptInterface
        fun saveToNotes(text: String) {
            uiHandler.post {
                config.appendNoteLine(text.take(600))
                Toast.makeText(this@MainActivity, "📝 أُضيف إلى souly_v22_notes", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showTabsDialog() {
        val menuItems = mutableListOf<Pair<String, () -> Unit>>()
        tabs.forEachIndexed { i, t ->
            val lockIcon = if (t.isLocked) "🔒 " else ""
            menuItems.add("${i + 1}. $lockIcon${t.title.take(36)}" to { switchToTab(i) })
        }
        menuItems.add("+ تبويب جديد" to { openNewTab("https://www.google.com") })
        menuItems.add("✕ إغلاق التبويب الحالي" to {
            val cur = tabs.getOrNull(activeTabIndex)
            if (cur?.isLocked == true) {
                Toast.makeText(this, "🔒 التبويب مقفول! فك القفل أولاً لإغلاقه", Toast.LENGTH_SHORT).show()
            } else if (tabs.size > 1) {
                val removed = tabs.removeAt(activeTabIndex)
                removed.webView?.let {
                    webContainer.removeView(it)
                    it.destroy()
                }
                config.keepAliveLockedCount = tabs.count { it.isLocked }
                switchToTab((activeTabIndex - 1).coerceAtLeast(0))
            }
        })
        SoulyGlassUi.showGlassMenu(this, "التبويبات (${tabs.size})", "اسحب شريط العنوان للتبديل السريع", 0xFF00F0FF.toInt(), menuItems)
    }
}
