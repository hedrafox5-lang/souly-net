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
import android.text.TextUtils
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
import android.widget.ScrollView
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
import com.souly.net.zain.ZainDrawerDialog
import com.souly.net.automation.ElementGroundingCanvasOverlay
import com.souly.net.automation.ExecutionMode
import com.souly.net.automation.SoulyActionStore
import com.souly.net.automation.IdentityOtpHumanEngine
import com.souly.net.automation.IdentityProfile
import com.souly.net.core.SmartImporterAndLogs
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
    private lateinit var topStatusBar: LinearLayout
    private lateinit var webContainer: FrameLayout
    private lateinit var omniboxRow: LinearLayout
    private lateinit var bottomNavStrip: LinearLayout
    private lateinit var btnPasteGo: TextView
    private lateinit var btnCmdK: TextView
    private lateinit var btnHome: TextView
    private lateinit var etUrl: EditText
    private lateinit var omniboxSuggestionsBox: LinearLayout
    private var vQuantumProgress: SoulyQuantumProgressBar? = null
    private var hubCommandReceiver: android.content.BroadcastReceiver? = null
    private val hideTopBarsRunnable = Runnable {
        findViewById<View>(R.id.topStatusBar)?.visibility = View.GONE
        findViewById<View>(R.id.contextStrip)?.visibility = View.GONE
    }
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

    // V2.0 Daily Browser surfaces (Bento Home, Edge Rail, Zen Pill, Split View)
    private lateinit var bentoHomePanel: ScrollView
    private lateinit var bentoHomeContent: LinearLayout
    private lateinit var edgeRail: LinearLayout
    private lateinit var btnRailHome: TextView
    private lateinit var btnRailCmdK: TextView
    private lateinit var btnRailSplit: TextView
    private lateinit var btnRailZen: TextView
    private lateinit var btnRailTop: TextView
    private lateinit var zenPill: TextView
    private lateinit var splitDividerBar: LinearLayout
    private lateinit var splitWebContainer: FrameLayout
    private lateinit var etSplitUrl: EditText
    private lateinit var btnSplitGo: TextView
    private lateinit var btnSplitSwap: TextView
    private lateinit var btnSplitClose: TextView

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

    // V2.0 runtime states
    private var isBentoHomeVisible = false
    private var isZenMode = false
    private var isEdgeRailVisible = true
    private var isSplitViewActive = false
    private var splitWebView: WebView? = null
    private var splitCurrentUrl: String = "https://soulyp.fr-1.paas.massivegrid.net/hub/orchestrator/tasks"
    private lateinit var actionStore: SoulyActionStore
    private lateinit var groundingOverlay: ElementGroundingCanvasOverlay
    private var executionMode: ExecutionMode = ExecutionMode.INTERACTIVE

    private val telemetryTicker = object : Runnable {
        override fun run() {
            val freeMb = RamMonitor.getFreeRamMb(this@MainActivity)
            tvStatusRam.text = "🔒 ${freeMb}MB"
            tvBgStatus.text = if (config.background5Enabled) "● SEQ:ON" else "● SEQ:OFF"
            tvBgStatus.setTextColor(if (config.background5Enabled) SoulyGlassUi.COLOR_EMERALD else SoulyGlassUi.COLOR_ROSE)

            val now = System.currentTimeMillis()
            tabs.forEachIndexed { idx, tab ->
                if (idx != activeTabIndex && !tab.isLocked && tab.webView != null && freeMb < 240 && (now - tab.lastActiveAt) > 600_000L) {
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
        actionStore = SoulyActionStore(this)

        bindViews()
        wireV26MockupControls()
        hubCommandReceiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: android.content.Context?, intent: android.content.Intent?) {
                val cmdId = intent?.getLongExtra(SoulyNetMasterService.EXTRA_CMD_ID, 0L) ?: 0L
                val rawCmd = intent?.getStringExtra(SoulyNetMasterService.EXTRA_CMD_TEXT)?.trim().orEmpty()
                if (rawCmd.isNotBlank()) handleIncomingHubCommand(cmdId, rawCmd)
            }
        }
        val filter = android.content.IntentFilter(SoulyNetMasterService.ACTION_HUB_COMMAND)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(hubCommandReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(hubCommandReceiver, filter)
        }
        setupGlassChromeControls()
        setupV2DailyBrowserControls()
        setupOmniboxGesturesAndAutocomplete()
        setupFindInPage()
        setupNativeCommandDock()
        attachAllLongPressTooltips()
        groundingOverlay = ElementGroundingCanvasOverlay(this).apply { visibility = View.GONE }
        findViewById<FrameLayout>(R.id.viewportFrame).addView(groundingOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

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
                if (isBentoHomeVisible) renderBentoHome()
            }
        }
    }

    private fun bindViews() {
        topStatusBar = findViewById(R.id.topStatusBar)
        webContainer = findViewById(R.id.webContainer)
        omniboxRow = findViewById(R.id.omniboxRow)
        bottomNavStrip = findViewById(R.id.bottomNavStrip)
        btnPasteGo = findViewById(R.id.btnPasteGo)
        btnCmdK = findViewById(R.id.btnCmdK)
        btnHome = findViewById(R.id.btnHome)
        etUrl = findViewById(R.id.etUrl)
        omniboxSuggestionsBox = findViewById(R.id.omniboxSuggestionsBox)
        vQuantumProgress = findViewById(R.id.vQuantumProgress)
        SoulyProgressController.attachInteractions(
            context = this,
            bar = vQuantumProgress,
            config = config,
            onToggleReload = { tabs.getOrNull(activeTabIndex)?.webView?.reload() },
            onPositionChanged = { applyQuantumBarPosition() },
            onStopPage = { tabs.getOrNull(activeTabIndex)?.webView?.stopLoading() },
            isTabLockedProvider = { tabs.getOrNull(activeTabIndex)?.isLocked == true }
        )
        applyQuantumBarPosition()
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

        bentoHomePanel = findViewById(R.id.bentoHomePanel)
        bentoHomeContent = findViewById(R.id.bentoHomeContent)
        edgeRail = findViewById(R.id.edgeRail)
        btnRailHome = findViewById(R.id.btnRailHome)
        btnRailCmdK = findViewById(R.id.btnRailCmdK)
        btnRailSplit = findViewById(R.id.btnRailSplit)
        btnRailZen = findViewById(R.id.btnRailZen)
        btnRailTop = findViewById(R.id.btnRailTop)
        zenPill = findViewById(R.id.zenPill)
        splitDividerBar = findViewById(R.id.splitDividerBar)
        splitWebContainer = findViewById(R.id.splitWebContainer)
        etSplitUrl = findViewById(R.id.etSplitUrl)
        btnSplitGo = findViewById(R.id.btnSplitGo)
        btnSplitSwap = findViewById(R.id.btnSplitSwap)
        btnSplitClose = findViewById(R.id.btnSplitClose)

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
        btnKeepAliveLock.background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, 0xFF334155.toInt(), 14f, 1)
        btnBatteryOpt.background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, 0xFF334155.toInt(), 14f, 1)
        tvBgStatus.background = SoulyGlassUi.glassPillDrawable(0xFF0A2420.toInt(), SoulyGlassUi.COLOR_EMERALD, 14f, 1)
        btnPasteGo.background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_SURFACE, SoulyGlassUi.COLOR_CYAN, 14f, 1)
        btnCmdK.background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_SURFACE, SoulyGlassUi.COLOR_VIOLET, 14f, 1)
        btnMode.background = SoulyGlassUi.glassPillDrawable(0xFF28174A.toInt(), SoulyGlassUi.COLOR_VIOLET, 14f, 1)
        btnAiMenu.background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_SURFACE, SoulyGlassUi.COLOR_CYAN, 14f, 1)
        btnTabs.background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_SURFACE, SoulyGlassUi.COLOR_CYAN, 14f, 1)
        btnSendPrompt.background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_EMERALD, 0xFF34D399.toInt(), 14f, 1)
        btnUndoPrompt.background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, 0xFF334155.toInt(), 14f, 1)
        edgeRail.background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_SURFACE, SoulyGlassUi.COLOR_CYAN, 20f, 1)
        zenPill.background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_SURFACE, SoulyGlassUi.COLOR_CYAN, 24f, 2)

        btnBack.setOnClickListener {
            if (isBentoHomeVisible) {
                toggleBentoHome(false)
                return@setOnClickListener
            }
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
            if (isBentoHomeVisible) {
                renderBentoHome()
            } else {
                tabs.getOrNull(activeTabIndex)?.webView?.reload()
            }
        }
        btnStop.setOnClickListener {
            tabs.getOrNull(activeTabIndex)?.webView?.stopLoading()
            isPageLoading = false
            updateNavButtons()
        }
        btnHome.setOnClickListener { toggleBentoHome() }
        btnPasteGo.setOnClickListener { pasteAndGoFromClipboard() }
        btnCmdK.setOnClickListener { showCommandPalette() }
        btnCmdK.setOnLongClickListener { openZainDrawer(); true }
        btnKeepAliveLock.setOnClickListener { toggleActiveTabKeepAliveLock() }
        btnBatteryOpt.setOnClickListener { requestIgnoreBatteryOptimizations() }
        btnMode.setOnClickListener { showModeAndKillSwitchDialog() }
        btnAiMenu.setOnClickListener { showChromeAndAiDrawer() }
        btnTabs.setOnClickListener { showTabsDialog() }
        tvBgStatus.setOnClickListener { toggleBackground5Quick() }
    }

    private fun setupV2DailyBrowserControls() {
        btnRailHome.setOnClickListener { toggleBentoHome() }
        btnRailCmdK.setOnClickListener { showCommandPalette() }
        btnRailSplit.setOnClickListener { toggleSplitView() }
        btnRailZen.setOnClickListener { setZenMode(!isZenMode) }
        btnRailTop.setOnClickListener {
            if (isBentoHomeVisible) {
                bentoHomePanel.smoothScrollTo(0, 0)
            } else {
                tabs.getOrNull(activeTabIndex)?.webView?.scrollTo(0, 0)
            }
        }
        zenPill.setOnClickListener { setZenMode(false) }

        etSplitUrl.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                navigateSplitTo(etSplitUrl.text.toString())
                true
            } else false
        }
        btnSplitGo.setOnClickListener { navigateSplitTo(etSplitUrl.text.toString()) }
        btnSplitSwap.setOnClickListener { swapPrimaryAndSplitUrls() }
        btnSplitClose.setOnClickListener { toggleSplitView(forceEnable = false) }
    }

    private fun attachAllLongPressTooltips() {
        groundingOverlay = ElementGroundingCanvasOverlay(this).apply { visibility = View.GONE }
        findViewById<FrameLayout>(R.id.viewportFrame).addView(groundingOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        SoulyGlassUi.attachLongPressTooltip(btnBack, "رجوع للصفحة السابقة (→)")
        SoulyGlassUi.attachLongPressTooltip(btnForward, "تقدم للصفحة التالية (←)")
        SoulyGlassUi.attachLongPressTooltip(btnReload, "إعادة تحميل الصفحة")
        SoulyGlassUi.attachLongPressTooltip(btnStop, "إيقاف التحميل")
        SoulyGlassUi.attachLongPressTooltip(btnHome, "فتح أو إغلاق شاشة Bento Home")
        SoulyGlassUi.attachLongPressTooltip(btnPasteGo, "لصق وفتح الرابط أو البحث فوراً")
        SoulyGlassUi.attachLongPressTooltip(btnCmdK, "لوحة الأوامر السريعة (⌘K)")
        SoulyGlassUi.attachLongPressTooltip(btnRailHome, "شاشة Bento Home")
        SoulyGlassUi.attachLongPressTooltip(btnRailCmdK, "لوحة الأوامر ⌘K")
        SoulyGlassUi.attachLongPressTooltip(btnRailSplit, "تبديل الشاشة المقسومة Split View")
        SoulyGlassUi.attachLongPressTooltip(btnRailZen, "وضع القراءة المركّز Zen Pill")
        SoulyGlassUi.attachLongPressTooltip(btnRailTop, "الصعود لأعلى الصفحة")
        SoulyGlassUi.attachLongPressTooltip(zenPill, "إظهار أشرطة المتصفح والخروج من Zen")
        SoulyGlassUi.attachLongPressTooltip(btnSplitGo, "فتح الرابط في الشاشة الثانية")
        SoulyGlassUi.attachLongPressTooltip(btnSplitSwap, "تبديل الرابطين بين الشاشتين")
        SoulyGlassUi.attachLongPressTooltip(btnSplitClose, "إغلاق الشاشة الثانية وتحرير الرام")
        SoulyGlassUi.attachLongPressTooltip(btnToggleInputBar, "إظهار/إخفاء شريط الأوامر الأصلي")
        SoulyGlassUi.attachLongPressTooltip(btnKeepAliveLock, "قفل إبقاء التبويب حياً في الرام (Keep-Alive)")
        SoulyGlassUi.attachLongPressTooltip(btnBatteryOpt, "استثناء التطبيق من إيقاف البطارية")
        SoulyGlassUi.attachLongPressTooltip(btnUndoPrompt, "تراجع عن آخر تعديل في النص")
        SoulyGlassUi.attachLongPressTooltip(btnSendPrompt, "حقن النص وإرساله فوراً إلى Gemini")
        SoulyGlassUi.attachLongPressTooltip(btnSv5TrimDom, "تبديل وضع تخفيف DOM التيربو (⚡keep / ∞)")
        SoulyGlassUi.attachLongPressTooltip(btnAiMenu, "قائمة أدوات المتصفح والنسخ الاحتياطي")
        SoulyGlassUi.attachLongPressTooltip(btnTabs, "إدارة التبويبات المفتوحة")
    }

    private fun normalizeUrlOrSearch(raw: String): String {
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
            else -> "https://www.google.com/search?q=${Uri.encode(trimmed)}"
        }
    }

    private fun pasteAndGoFromClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
        if (text.isEmpty()) {
            Toast.makeText(this, "الحافظة فارغة", Toast.LENGTH_SHORT).show()
            return
        }
        etUrl.setText(text)
        toggleBentoHome(false)
        navigateTo(text)
        Toast.makeText(this, "⚡ لصق وفتح فوري", Toast.LENGTH_SHORT).show()
    }

    private fun toggleBentoHome(forceShow: Boolean? = null) {
        val next = forceShow ?: !isBentoHomeVisible
        isBentoHomeVisible = next
        if (next) {
            renderBentoHome()
        }
        SoulyGlassUi.animateVisibilityFast(bentoHomePanel, next)
    }

    private fun renderBentoHome() {
        bentoHomeContent.removeAllViews()
        val gap = SoulyGlassUi.dp(this, 8)
        val minTouch = SoulyGlassUi.dp(this, SoulyGlassUi.MIN_TOUCH_DP)

        val header = TextView(this).apply {
            text = "SoulyNet V2.5 — Bento Home"
            textSize = 15f
            paint.isFakeBoldText = true
            setTextColor(SoulyGlassUi.COLOR_CYAN)
            setPadding(0, 0, 0, gap)
        }
        bentoHomeContent.addView(header)

        // Quick action row (⌘K, Split View, Zen Pill, Paste & Go)
        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = gap }
        }
        val quickActions = listOf(
            "⌘K الأوامر" to { showCommandPalette() },
            "◫ Split" to { toggleBentoHome(false); toggleSplitView() },
            "◎ Zen" to { toggleBentoHome(false); setZenMode(true) },
            "📋 لصق وفتح" to { pasteAndGoFromClipboard() }
        )
        quickActions.forEachIndexed { idx, (label, fn) ->
            val btn = TextView(this).apply {
                text = label
                textSize = 11f
                minHeight = minTouch
                gravity = Gravity.CENTER
                paint.isFakeBoldText = true
                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_VIOLET, 16f, 1)
                layoutParams = LinearLayout.LayoutParams(0, minTouch, 1f).apply {
                    if (idx < quickActions.lastIndex) marginEnd = 6
                }
                setOnClickListener { fn() }
            }
            actionsRow.addView(btn)
        }
        bentoHomeContent.addView(actionsRow)

        // 2-column Bento grid for the 5 Gemini accounts
        val accounts = SoulyNetConfig.ACCOUNTS
        var i = 0
        while (i < accounts.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = gap }
            }
            for (col in 0..1) {
                val acc = accounts.getOrNull(i + col)
                if (acc != null) {
                    val accColor = Color.parseColor(acc.colorHex)
                    val pinned = if (config.isTargetUrlPinned(acc.code)) " 📌" else ""
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        minimumHeight = SoulyGlassUi.dp(this@MainActivity, 64)
                        background = SoulyGlassUi.glassCardDrawable(SoulyGlassUi.COLOR_SURFACE, accColor, 20f, 2)
                        setPadding(16, 14, 16, 14)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (col == 0) marginEnd = gap
                        }
                        setOnClickListener {
                            toggleBentoHome(false)
                            switchToAccount(acc.code)
                        }
                    }
                    card.addView(TextView(this).apply {
                        text = "${acc.indexLabel} ${acc.arabicName}$pinned"
                        textSize = 13f
                        paint.isFakeBoldText = true
                        setTextColor(accColor)
                    })
                    card.addView(TextView(this).apply {
                        text = acc.code
                        textSize = 10f
                        setTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
                    })
                    row.addView(card)
                } else {
                    row.addView(View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                    })
                }
            }
            bentoHomeContent.addView(row)
            i += 2
        }

        // Core Ecosystem Shortcuts
        val shortcuts = mutableListOf(
            "🚀 لوحة Souly Hub" to "${config.hubBaseUrl}/orchestrator/tasks",
            "💬 غرفة القيادة War Room" to "${config.hubBaseUrl}/orchestrator/chat",
            "📦 مستودع souly-net" to "https://github.com/hedrafox5-lang/souly-net",
            "🔎 Google Search" to "https://www.google.com"
        )
        SoulyBrowserStore.getBookmarks(this).take(4).forEach { bm ->
            shortcuts.add("★ ${bm.title}" to bm.url)
        }
        shortcuts.forEach { (title, url) ->
            val tile = TextView(this).apply {
                text = title
                textSize = 12f
                minHeight = minTouch
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_SURFACE, 0xFF283A5E.toInt(), 16f, 1)
                setPadding(18, 10, 18, 10)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 6 }
                setOnClickListener {
                    toggleBentoHome(false)
                    navigateTo(url)
                }
            }
            bentoHomeContent.addView(tile)
        }
    }

    private fun setZenMode(enabled: Boolean) {
        isZenMode = enabled
        SoulyGlassUi.animateVisibilityFast(topStatusBar, !enabled)
        SoulyGlassUi.animateVisibilityFast(omniboxRow, !enabled)
        SoulyGlassUi.animateVisibilityFast(bottomNavStrip, !enabled)
        if (enabled) {
            SoulyGlassUi.animateVisibilityFast(layoutNativeInputBar, false)
            SoulyGlassUi.animateVisibilityFast(edgeRail, false)
            SoulyGlassUi.animateVisibilityFast(zenPill, true)
        } else {
            SoulyGlassUi.animateVisibilityFast(zenPill, false)
            SoulyGlassUi.animateVisibilityFast(layoutNativeInputBar, config.nativeInputBarEnabled)
            SoulyGlassUi.animateVisibilityFast(edgeRail, isEdgeRailVisible)
        }
    }

    private fun toggleEdgeRail() {
        isEdgeRailVisible = !isEdgeRailVisible
        if (!isZenMode) {
            SoulyGlassUi.animateVisibilityFast(edgeRail, isEdgeRailVisible)
        }
        Toast.makeText(this, if (isEdgeRailVisible) "تم إظهار Edge Rail" else "تم إخفاء Edge Rail", Toast.LENGTH_SHORT).show()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun toggleSplitView(forceEnable: Boolean? = null) {
        val next = forceEnable ?: !isSplitViewActive
        if (next == isSplitViewActive) return
        isSplitViewActive = next

        if (next) {
            val wv = splitWebView ?: SoulyWebViewFactory.create(
                context = this,
                config = config,
                accountCodeProvider = { "Split-Pane" },
                bridge = MainAutoConfirmBridge { "Split-Pane" },
                onPageProgress = {},
                onPageStartedUrl = { u ->
                    splitCurrentUrl = u
                    etSplitUrl.setText(u)
                },
                onPageFinishedUrl = { u, _ ->
                    splitCurrentUrl = u
                    etSplitUrl.setText(u)
                },
                onCreatePopupWindow = { _, msg -> openPopupWindow(msg) },
                onShowFileChooserCallback = { cb, params -> launchFileChooser(cb, params) },
                onDownloadUrl = { url, ua, cd, mime -> handleDownload(url, ua, cd, mime) }
            ).also { created ->
                splitWebView = created
                splitWebContainer.addView(
                    created,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            }
            etSplitUrl.setText(splitCurrentUrl)
            wv.loadUrl(splitCurrentUrl)
            SoulyGlassUi.animateVisibilityFast(splitDividerBar, true)
            SoulyGlassUi.animateVisibilityFast(splitWebContainer, true)
        } else {
            SoulyGlassUi.animateVisibilityFast(splitDividerBar, false)
            SoulyGlassUi.animateVisibilityFast(splitWebContainer, false)
            splitWebView?.let { wv ->
                wv.stopLoading()
                splitWebContainer.removeView(wv)
                wv.destroy()
            }
            splitWebView = null
        }
    }

    private fun navigateSplitTo(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val url = normalizeUrlOrSearch(trimmed)
        splitCurrentUrl = url
        splitWebView?.loadUrl(url)
    }

    private fun swapPrimaryAndSplitUrls() {
        val activeTab = tabs.getOrNull(activeTabIndex) ?: return
        val primaryUrl = activeTab.url
        val secondaryUrl = splitCurrentUrl
        activeTab.url = secondaryUrl
        activeTab.webView?.loadUrl(secondaryUrl)
        splitCurrentUrl = primaryUrl
        etSplitUrl.setText(primaryUrl)
        splitWebView?.loadUrl(primaryUrl)
    }

    private fun showCommandPalette() {
        val allCommands = mutableListOf<Pair<String, () -> Unit>>(
            "⌂ فتح / إغلاق Bento Home" to { toggleBentoHome() },
            "✦ فتح نواة زَيْن (3 حالات + Get Models)" to { openZainDrawer() },
            "🎯 محرك الإجراءات، التحديد #00F0FF وTwT/TwTe" to { showAutomationAndTwTDialog() },
            "🚨 اختبار تنبيه الكابتشا (#F43F5E + صوت)" to { groundingOverlay.showCaptchaAlertBorder() },
            "🪪 الهوية والسلوك البشري وصائد OTP" to { showIdentityAndOtpDialog() },
            "⚙️ مركز الإعدادات والسجلات والاستيراد (V2.6)" to { UnifiedControlCenterDialog.show(this, config, actionStore, tabs.getOrNull(activeTabIndex)?.url ?: "", "settings") },
            "📥 المستورد الذكي (Via/Chrome) والسجلات" to { showSmartImporterAndLogsDialog() },
            "📋 لصق وفتح من الحافظة (Paste & Go)" to { pasteAndGoFromClipboard() },
            "◎ تبديل وضع Zen Pill" to { setZenMode(!isZenMode) },
                "🙈 مدير الإخفاء التلقائي (Auto-Hide)" to { showAutoHideManagerDialog() },
            "◫ تبديل الشاشة المقسومة (Split View)" to { toggleSplitView() },
            "▯ إظهار / إخفاء الشريط الجانبي (Edge Rail)" to { toggleEdgeRail() },
            "+ فتح تبويب جديد" to { openNewTab("https://www.google.com") },
            "🔒 قفل / فك قفل التبويب الحالي" to { toggleActiveTabKeepAliveLock() },
            "🔎 البحث داخل الصفحة" to {
                findInPageBar.visibility = View.VISIBLE
                etFindQuery.requestFocus()
            },
            "↻ إعادة تحميل الصفحة" to { tabs.getOrNull(activeTabIndex)?.webView?.reload() },
            "⋮ قائمة أدوات المتصفح والنسخ الاحتياطي" to { showChromeAndAiDrawer() }
        )
        SoulyNetConfig.ACCOUNTS.forEach { acc ->
            allCommands.add("🤖 التبديل إلى ${acc.arabicName} (${acc.code})" to {
                toggleBentoHome(false)
                switchToAccount(acc.code)
            })
        }

        val minTouch = SoulyGlassUi.dp(this, SoulyGlassUi.MIN_TOUCH_DP)
        SoulyGlassUi.showGlassDialog(
            this,
            "⌘K لوحة الأوامر السريعة",
            "SoulyNet V2.5 — انتقال فوري بدون blur",
            SoulyGlassUi.COLOR_VIOLET
        ) { box, dismiss ->
            val etSearch = EditText(this).apply {
                hint = "ابحث عن أمر أو حساب..."
                minHeight = minTouch
                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                setHintTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
                background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_CYAN, 14f, 1)
                setPadding(16, 8, 16, 8)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 10 }
            }
            val listBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }

            fun populate(filter: String) {
                listBox.removeAllViews()
                val q = filter.trim().lowercase()
                allCommands
                    .filter { q.isEmpty() || it.first.lowercase().contains(q) }
                    .forEach { (label, runCmd) ->
                        val item = TextView(this).apply {
                            text = label
                            textSize = 12.5f
                            minHeight = minTouch
                            gravity = Gravity.CENTER_VERTICAL or Gravity.START
                            setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                            background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, 0xFF283A5E.toInt(), 14f, 1)
                            setPadding(18, 10, 18, 10)
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = 6 }
                            setOnClickListener {
                                dismiss()
                                runCmd()
                            }
                        }
                        listBox.addView(item)
                    }
            }

            populate("")
            etSearch.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    populate(s?.toString().orEmpty())
                }
                override fun afterTextChanged(s: Editable?) {}
            })
            box.addView(etSearch)
            box.addView(listBox)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupOmniboxGesturesAndAutocomplete() {
        // Swipe left/right on the Tabs badge to quickly cycle tabs without stealing etUrl text selection
        var tabDownX = 0f
        btnTabs.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> tabDownX = ev.x
                MotionEvent.ACTION_UP -> {
                    val dx = ev.x - tabDownX
                    if (abs(dx) > 60f && tabs.size > 1) {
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
                etUrl.clearFocus()
                toggleBentoHome(false)
                navigateTo(etUrl.text.toString())
                true
            } else false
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
        val minTouch = SoulyGlassUi.dp(this, SoulyGlassUi.MIN_TOUCH_DP)
        items.forEach { (title, url) ->
            val tv = TextView(this).apply {
                text = title
                textSize = 12f
                minHeight = minTouch
                gravity = Gravity.CENTER_VERTICAL
                maxLines = 1
                setTextColor(0xFFE2E8F0.toInt())
                setPadding(12, 8, 12, 8)
                setOnClickListener {
                    omniboxSuggestionsBox.visibility = View.GONE
                    etUrl.clearFocus()
                    toggleBentoHome(false)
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
            val restoreGeminiNativeInput = !config.nativeInputBarEnabled
            tabs.getOrNull(activeTabIndex)?.webView?.evaluateJavascript(
                SoulyWebSuiteJs.buildSetHideInputCall(if (restoreGeminiNativeInput) false else config.hideWebInputEnabled),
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

    private fun isActiveTabGemini(): Boolean {
        return SoulyNetConfig.isGeminiUrl(tabs.getOrNull(activeTabIndex)?.url)
    }

    private fun applyNativeBarVisibility() {
        val isGemini = isActiveTabGemini()
        val showDock = isGemini && config.nativeInputBarEnabled && !isZenMode
        SoulyGlassUi.animateVisibilityFast(layoutNativeInputBar, showDock)
        btnToggleInputBar.visibility = if (isGemini) View.VISIBLE else View.GONE
        btnToggleInputBar.alpha = if (config.nativeInputBarEnabled) 1.0f else 0.45f
    }

    private fun updateWebInputToggleVisual() {
        if (config.hideWebInputEnabled) {
            btnSv5ToggleWebInput.text = "👁️ الويب: مخفي"
            btnSv5ToggleWebInput.setTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
        } else {
            btnSv5ToggleWebInput.text = "👁️ الويب: ظاهر"
            btnSv5ToggleWebInput.setTextColor(SoulyGlassUi.COLOR_EMERALD)
        }
    }

    private fun updateTrimDomButtonVisual() {
        if (config.trimTurboEnabled) {
            btnSv5TrimDom.text = "⚡${config.trimDomKeepCount}"
            btnSv5TrimDom.setTextColor(SoulyGlassUi.COLOR_EMERALD)
        } else {
            btnSv5TrimDom.text = "∞"
            btnSv5TrimDom.setTextColor(SoulyGlassUi.COLOR_AMBER)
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
                setTextColor(if (isSelected) SoulyGlassUi.COLOR_BASE else accColor)
                setPadding(16, 4, 16, 4)
                background = SoulyGlassUi.glassPillDrawable(
                    fillColor = if (isSelected) accColor else SoulyGlassUi.COLOR_ELEVATED,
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
            setTextColor(SoulyGlassUi.COLOR_CYAN)
            setPadding(16, 2, 16, 2)
            background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_CYAN, 20f, 1)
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
                background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, 0xFF334155.toInt(), 14f, 1)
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
                setTextColor(SoulyGlassUi.COLOR_CYAN)
                minWidth = 34
                setPadding(12, 2, 12, 2)
                background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, 0xFF2B3F66.toInt(), 12f, 1)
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
        SoulyGlassUi.showGlassDialog(this, "تعديل القالب #${tpl.id} (${tpl.icon})", tpl.label, SoulyGlassUi.COLOR_CYAN) { box, dismiss ->
            val etLabel = EditText(this).apply {
                setText(tpl.label)
                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                setHintTextColor(0xFF64748B.toInt())
                hint = "اسم القالب"
            }
            val etContent = EditText(this).apply {
                setText(tpl.content)
                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                setHintTextColor(0xFF64748B.toInt())
                hint = "نص القالب"
                minLines = 3
            }
            box.addView(etLabel)
            box.addView(etContent)
            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "حفظ ومزامنة مع Hub", 0xFF064E3B.toInt(), SoulyGlassUi.COLOR_EMERALD) {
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
            SoulyGlassUi.COLOR_VIOLET
        ) { box, dismiss ->
            val etNotes = EditText(this).apply {
                setText(config.quickNotes)
                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                setHintTextColor(0xFF64748B.toInt())
                hint = "اكتب أو الصق ملاحظاتك السريعة..."
                minLines = 4
                gravity = Gravity.TOP or Gravity.START
            }
            box.addView(etNotes)
            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "💾 حفظ ورفع إلى Hub", 0xFF064E3B.toInt(), SoulyGlassUi.COLOR_EMERALD) {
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
                SoulyGlassUi.makeGlassActionButton(this, "⬇️ جلب التحديثات من Hub", 0xFF13264A.toInt(), SoulyGlassUi.COLOR_CYAN) {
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

    override fun onDestroy() {
        uiHandler.removeCallbacks(hideTopBarsRunnable)
        runCatching { hubCommandReceiver?.let { unregisterReceiver(it) } }
        hubCommandReceiver = null
        splitWebView?.destroy()
        splitWebView = null
        super.onDestroy()
    }

    override fun onBackPressed() {
        when {
            isZenMode -> setZenMode(false)
            isBentoHomeVisible -> toggleBentoHome(false)
            isSplitViewActive -> toggleSplitView(false)
            else -> {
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
                    val freeMb = RamMonitor.getFreeRamMb(this)
                    SoulyProgressController.onProgress(vQuantumProgress, null, prog, freeMb)
                    updateNavButtons()
                }
            },
            onPageStartedUrl = { u ->
                activeTab.url = u
                if (tabs.getOrNull(activeTabIndex) == activeTab) {
                    isPageLoading = true
                    etUrl.setText(u)
                    SoulyProgressController.onPageStart(vQuantumProgress, null, u)
                    updateOmniBookmarkStar(u)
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
                    SoulyProgressController.onPageFinished(vQuantumProgress, null, u)
                    updateOmniBookmarkStar(u)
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
            // V2.5.1: Disabled naive scrollY==0 touch reload (SPAs scroll inner containers)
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
        updateOmniBookmarkStar(activeTab.url)
        btnTabs.text = tabs.size.toString()
        applyNativeBarVisibility()
        updateLockButtonVisual()
        updateNavButtons()
        renderAccountSwitcher()
    }

    private var pendingDownloadArgs: List<String>? = null
    private var topGestureStartY = 0f
    private var twoFingerStartY = 0f

    private fun handleDownload(url: String, userAgent: String, contentDisposition: String, mimeType: String) {
        val filename = URLUtil.guessFileName(url, contentDisposition, mimeType)
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownloadArgs = listOf(url, userAgent, contentDisposition, mimeType)
            requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 2701)
            Toast.makeText(this, "امنح صلاحية التخزين لبدء تنزيل $filename", Toast.LENGTH_SHORT).show()
            return
        }
        if (url.startsWith("data:", ignoreCase = true)) {
            runCatching {
                val saved = SoulyBrowserStore.saveBase64Download(this, filename, url)
                Toast.makeText(this, "✓ حُفظ الملف: ${saved.name}", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(this, "تعذر حفظ ملف data: ${it.message}", Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (url.startsWith("blob:", ignoreCase = true)) {
            val activeWv = tabs.getOrNull(activeTabIndex)?.webView
            val safeName = filename.replace("'", "")
            activeWv?.evaluateJavascript(
                "(function(){fetch('$url').then(function(r){return r.blob();}).then(function(b){var fr=new FileReader();fr.onloadend=function(){if(window.SoulyNetBridge&&window.SoulyNetBridge.saveBlob){window.SoulyNetBridge.saveBlob('$safeName',fr.result);}};fr.readAsDataURL(b);});})();",
                null
            )
            Toast.makeText(this, "⬇️ جارٍ تجهيز تنزيل $filename...", Toast.LENGTH_SHORT).show()
            return
        }
        SoulyBrowserStore.recordDownload(this, filename, url, status = "جارٍ التنزيل")
        runCatching {
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(mimeType)
                addRequestHeader("User-Agent", userAgent)
                val cookie = CookieManager.getInstance().getCookie(url)
                if (!cookie.isNullOrBlank()) {
                    addRequestHeader("Cookie", cookie)
                }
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

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        val density = resources.displayMetrics.density
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                topGestureStartY = ev.rawY
            }
            android.view.MotionEvent.ACTION_POINTER_DOWN -> {
                if (ev.pointerCount == 2) {
                    twoFingerStartY = (ev.getY(0) + ev.getY(1)) * 0.5f
                }
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                val edgeReveal = topGestureStartY <= 24f * density && (ev.rawY - topGestureStartY) >= 48f * density
                val twoFingerReveal = ev.pointerCount == 2 && twoFingerStartY > 0f &&
                    (((ev.getY(0) + ev.getY(1)) * 0.5f) - twoFingerStartY) >= 42f * density
                if (edgeReveal || twoFingerReveal) {
                    findViewById<View>(R.id.topStatusBar)?.visibility = View.VISIBLE
                    findViewById<View>(R.id.contextStrip)?.visibility = View.VISIBLE
                    uiHandler.removeCallbacks(hideTopBarsRunnable)
                    uiHandler.postDelayed(hideTopBarsRunnable, 8000L)
                }
            }
            android.view.MotionEvent.ACTION_POINTER_UP,
            android.view.MotionEvent.ACTION_UP,
            android.view.MotionEvent.ACTION_CANCEL -> {
                twoFingerStartY = 0f
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 2701 && grantResults.isNotEmpty() &&
            grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            val args = pendingDownloadArgs
            pendingDownloadArgs = null
            if (args != null && args.size == 4) {
                handleDownload(args[0], args[1], args[2], args[3])
            }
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
            btnKeepAliveLock.setTextColor(SoulyGlassUi.COLOR_EMERALD)
            btnKeepAliveLock.background = SoulyGlassUi.glassPillDrawable(0xFF064E3B.toInt(), SoulyGlassUi.COLOR_EMERALD, 14f, 1)
        } else {
            btnKeepAliveLock.text = "🔓 قفل"
            btnKeepAliveLock.setTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
            btnKeepAliveLock.background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, 0xFF334155.toInt(), 14f, 1)
        }
    }

    private fun updateBatteryButtonVisual() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            val ignoring = pm.isIgnoringBatteryOptimizations(packageName)
            btnBatteryOpt.text = if (ignoring) "🔋✓" else "🔋"
            btnBatteryOpt.setTextColor(if (ignoring) SoulyGlassUi.COLOR_EMERALD else SoulyGlassUi.COLOR_AMBER)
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
        btnBack.alpha = if (wv?.canGoBack() == true || isBentoHomeVisible) 1.0f else 0.35f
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
            setBackgroundColor(SoulyGlassUi.COLOR_BASE)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(SoulyGlassUi.COLOR_ELEVATED)
            setPadding(16, 12, 16, 12)
            gravity = Gravity.CENTER_VERTICAL
        }
        val tvPopupTitle = TextView(this).apply {
            text = "نافذة تسجيل / OAuth"
            setTextColor(SoulyGlassUi.COLOR_CYAN)
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnClosePopup = SoulyGlassUi.makeGlassActionButton(this, "إغلاق ✕", 0xFF28121E.toInt(), SoulyGlassUi.COLOR_ROSE, SoulyGlassUi.COLOR_ROSE) {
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
        val url = normalizeUrlOrSearch(trimmed)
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
            "أوضاع التشغيل — SoulyNet V2.5",
            "الوضع الحالي: ${config.mode.labelAr}",
            SoulyGlassUi.COLOR_VIOLET,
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
        SoulyGlassUi.showGlassDialog(this, "ربط Souly Hub API", "يدعم Sanctum أو MCP (smcp_...)", SoulyGlassUi.COLOR_CYAN) { box, dismiss ->
            val etHub = EditText(this).apply {
                setText(config.hubBaseUrl)
                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                hint = "Hub Base URL"
            }
            val etTok = EditText(this).apply {
                setText(config.hubApiToken)
                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                hint = "Token"
            }
            box.addView(etHub)
            box.addView(etTok)
            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "حفظ الإعدادات", 0xFF064E3B.toInt(), SoulyGlassUi.COLOR_EMERALD) {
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
            "أدوات SoulyNet V2.5",
            "تصميم زجاجي داكن بدون blur — متوافق مع OPPO A5s",
            SoulyGlassUi.COLOR_CYAN,
            listOf(
                "⌂ فتح / إغلاق Bento Home" to { toggleBentoHome() },
            "✦ فتح نواة زَيْن (3 حالات + Get Models)" to { openZainDrawer() },
            "🎯 محرك الإجراءات، التحديد #00F0FF وTwT/TwTe" to { showAutomationAndTwTDialog() },
            "🚨 اختبار تنبيه الكابتشا (#F43F5E + صوت)" to { groundingOverlay.showCaptchaAlertBorder() },
            "🪪 الهوية والسلوك البشري وصائد OTP" to { showIdentityAndOtpDialog() },
            "📥 المستورد الذكي (Via/Chrome) والسجلات" to { showSmartImporterAndLogsDialog() },
                "⌘K لوحة الأوامر السريعة" to { showCommandPalette() },
                "◫ تبديل الشاشة المقسومة (Split View)" to { toggleSplitView() },
                "◎ تبديل وضع Zen Pill" to { setZenMode(!isZenMode) },
                "🙈 مدير الإخفاء التلقائي (Auto-Hide)" to { showAutoHideManagerDialog() },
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
        val cur = tabs.getOrNull(activeTabIndex)
        val curUrl = cur?.webView?.url ?: cur?.url ?: ""
        val curTitle = cur?.title ?: curUrl
        val items = mutableListOf<Pair<String, () -> Unit>>(
            "★ فتح مدير المفضلة المستقل (Bookmarks)" to {
                BookmarksDialog.show(
                    context = this,
                    currentTitle = curTitle,
                    currentUrl = curUrl,
                    onOpenUrl = { u -> toggleBentoHome(false); navigateTo(u) },
                    onChanged = { updateOmniBookmarkStar(curUrl) }
                )
            },
            "⬇ فتح مدير التحميلات المستقل (Downloads)" to {
                DownloadsDialog.show(
                    context = this,
                    onRetryUrl = { u -> toggleBentoHome(false); navigateTo(u) }
                )
            },
            (if (config.tabsViewMode == "cards") "☰ تحويل عرض التبويبات إلى قائمة" else "⊞ تحويل عرض التبويبات إلى كروت") to {
                config.tabsViewMode = if (config.tabsViewMode == "cards") "list" else "cards"
                Toast.makeText(
                    this,
                    "✓ نمط عرض التبويبات: ${if (config.tabsViewMode == "cards") "كروت" else "قائمة"}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
        SoulyBrowserStore.getTopVisitedUnique(this, 10).forEach { h ->
            items.add("🔥 ${h.title} (×${h.visitCount})" to { toggleBentoHome(false); navigateTo(h.url) })
        }
        SoulyGlassUi.showGlassMenu(this, "المفضلة والتحميلات وأكثر الزيارات", null, SoulyGlassUi.COLOR_CYAN, items)
    }

    private fun updateOmniBookmarkStar(url: String) {
        val star = findViewById<TextView>(R.id.btnOmniBookmark) ?: return
        val saved = SoulyBrowserStore.isBookmarked(this, url)
        star.text = if (saved) "★" else "☆"
        star.setTextColor(android.graphics.Color.parseColor(if (saved) "#F59E0B" else "#94A3B8"))
    }

    private fun showAutofillAndCsvDialog() {
        val creds = SoulyBrowserStore.getCredentials(this)
        SoulyGlassUi.showGlassDialog(
            this,
            "🔐 Chrome Passwords CSV & Autofill",
            "الحسابات المحفوظة: ${creds.size}",
            SoulyGlassUi.COLOR_VIOLET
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
                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                setHintTextColor(0xFF64748B.toInt())
                minLines = 3
            }
            box.addView(etCsv)
            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "استيراد CSV", 0xFF064E3B.toInt(), SoulyGlassUi.COLOR_EMERALD) {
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
        SoulyGlassUi.showGlassDialog(this, "🍪 إدارة Cookies (JSON)", curUrl.take(48), SoulyGlassUi.COLOR_AMBER) { box, dismiss ->
            val etJson = EditText(this).apply {
                setText(SoulyBrowserStore.exportCookiesJson(curUrl))
                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                minLines = 5
            }
            box.addView(etJson)
            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "استيراد وتطبيق Cookies", 0xFF064E3B.toInt(), SoulyGlassUi.COLOR_EMERALD) {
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
            SoulyGlassUi.COLOR_EMERALD,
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
        SoulyGlassUi.showGlassDialog(this, "⚡ سجل Auto-Confirm الآمن ($total)", "قائمة الحظر العربية/الإنجليزية مفعّلة", SoulyGlassUi.COLOR_EMERALD) { box, _ ->
            box.addView(TextView(this).apply {
                text = body
                textSize = 12f
                setTextColor(0xFFE2E8F0.toInt())
            })
        }
    }

    inner class MainAutoConfirmBridge(private val accountCodeProvider: () -> String) {
        @android.webkit.JavascriptInterface
        fun saveBlob(filename: String, dataUrl: String) {
            runOnUiThread {
                runCatching {
                    val saved = SoulyBrowserStore.saveBase64Download(this@MainActivity, filename, dataUrl)
                    Toast.makeText(this@MainActivity, "✓ حُفظ الملف: ${saved.name}", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(this@MainActivity, "تعذر حفظ الملف: ${it.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }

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
        if (config.tabsViewMode == "cards") {
            SoulyGlassUi.showGlassDialog(
                this,
                "التبويبات (${tabs.size}) • نمط الكروت",
                "اسحب زر التبويبات يميناً أو يساراً للتبديل السريع",
                SoulyGlassUi.COLOR_CYAN
            ) { box, dismiss ->
                tabs.forEachIndexed { i, t ->
                    val isCur = i == activeTabIndex
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        background = SoulyGlassUi.glassPillDrawable(
                            if (isCur) 0xFF162440.toInt() else SoulyGlassUi.COLOR_ELEVATED,
                            if (isCur) SoulyGlassUi.COLOR_CYAN else SoulyGlassUi.COLOR_VIOLET,
                            14f,
                            if (isCur) 2 else 1
                        )
                        setPadding(14, 10, 14, 10)
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = 8 }
                    }
                    val lockIcon = if (t.isLocked) "🔒 " else ""
                    card.addView(TextView(this).apply {
                        text = "${i + 1}. $lockIcon${t.title.take(40)}${if (isCur) " • نشط" else ""}"
                        textSize = 11.5f
                        paint.isFakeBoldText = true
                        setTextColor(if (isCur) SoulyGlassUi.COLOR_CYAN else SoulyGlassUi.COLOR_TEXT_PRIMARY)
                    })
                    card.addView(TextView(this).apply {
                        text = t.url
                        textSize = 9.5f
                        maxLines = 1
                        textDirection = View.TEXT_DIRECTION_LTR
                        setTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
                    })
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = 6 }
                    }
                    row.addView(SoulyGlassUi.makeGlassActionButton(this, "فتح", SoulyGlassUi.COLOR_SURFACE, SoulyGlassUi.COLOR_CYAN) {
                        dismiss()
                        toggleBentoHome(false)
                        switchToTab(i)
                    }.apply {
                        layoutParams = LinearLayout.LayoutParams(0, SoulyGlassUi.dp(this@MainActivity, 32), 1f).apply { marginEnd = 6 }
                    })
                    if (tabs.size > 1 && !t.isLocked) {
                        row.addView(SoulyGlassUi.makeGlassActionButton(this, "✕ إغلاق", 0xFF1F1224.toInt(), SoulyGlassUi.COLOR_ROSE) {
                            val removed = tabs.removeAt(i)
                            removed.webView?.let { webContainer.removeView(it); it.destroy() }
                            config.keepAliveLockedCount = tabs.count { it.isLocked }
                            val next = activeTabIndex.coerceAtMost(tabs.lastIndex).coerceAtLeast(0)
                            dismiss()
                            switchToTab(next)
                        }.apply {
                            layoutParams = LinearLayout.LayoutParams(0, SoulyGlassUi.dp(this@MainActivity, 32), 1f)
                        })
                    }
                    card.addView(row)
                    box.addView(card)
                }
                box.addView(SoulyGlassUi.makeGlassActionButton(this, "+ تبويب جديد", 0xFF064E3B.toInt(), SoulyGlassUi.COLOR_EMERALD) {
                    dismiss()
                    toggleBentoHome(false)
                    openNewTab("https://www.google.com")
                })
            }
            return
        }
        val menuItems = mutableListOf<Pair<String, () -> Unit>>()
        tabs.forEachIndexed { i, t ->
            val lockIcon = if (t.isLocked) "🔒 " else ""
            menuItems.add("${i + 1}. $lockIcon${t.title.take(36)}" to {
                toggleBentoHome(false)
                switchToTab(i)
            })
        }
        menuItems.add("+ تبويب جديد" to {
            toggleBentoHome(false)
            openNewTab("https://www.google.com")
        })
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
        SoulyGlassUi.showGlassMenu(this, "التبويبات (${tabs.size})", "اسحب زر التبويبات للتبديل السريع", SoulyGlassUi.COLOR_CYAN, menuItems)
    }

    private fun showAutoHideManagerDialog() {
        val rules = SoulyNetConfig.AUTO_HIDE_RULES
        val items = rules.map { rule ->
            val hidden = config.isAutoHideRuleEnabled(rule.key)
            val badge = if (hidden) "✓ مخفي" else "👁 ظاهر"
            "[${rule.group}] ${rule.labelAr} — $badge" to {
                config.setAutoHideRuleEnabled(rule.key, !hidden)
                tabs.getOrNull(activeTabIndex)?.webView?.evaluateJavascript(
                    config.buildAutoHideInjectorJs(),
                    null
                )
                Toast.makeText(
                    this,
                    "${rule.labelAr}: " + if (!hidden) "تم الإخفاء" else "تم الإظهار",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        SoulyGlassUi.showGlassMenu(
            this,
            "🙈 مدير الإخفاء التلقائي (Auto-Hide)",
            "تحكم لكل عنصر ومجموعة بدون blur",
            SoulyGlassUi.COLOR_VIOLET,
            items
        )
    }

    private fun waitForPageSettle(maxWaitMs: Long = 4500L, onSettled: () -> Unit) {
        val startMs = android.os.SystemClock.elapsedRealtime()
        fun check() {
            val elapsed = android.os.SystemClock.elapsedRealtime() - startMs
            if ((!isPageLoading && elapsed >= 450L) || elapsed >= maxWaitMs) {
                onSettled()
            } else {
                uiHandler.postDelayed({ check() }, 300L)
            }
        }
        uiHandler.postDelayed({ check() }, 350L)
    }

    private fun handleIncomingHubCommand(cmdId: Long, rawCmd: String) {
        val activeWv = tabs.getOrNull(activeTabIndex)?.webView
        val status = when {
            rawCmd.startsWith("http", ignoreCase = true) -> {
                toggleBentoHome(false)
                openNewTab(rawCmd)
                "opened_tab:$rawCmd"
            }
            rawCmd.startsWith("open_url:", ignoreCase = true) -> {
                val u = rawCmd.substringAfter("open_url:").trim()
                toggleBentoHome(false)
                navigateTo(u)
                "navigated:$u"
            }
            rawCmd.equals("reload", ignoreCase = true) -> {
                activeWv?.reload()
                "reloaded"
            }
            rawCmd.startsWith("zain:", ignoreCase = true) -> {
                val prompt = rawCmd.substringAfter("zain:").trim()
                openZainDrawer(initialPrompt = prompt)
                "zain_dispatched:${prompt.take(40)}"
            }
            rawCmd.startsWith("click:", ignoreCase = true) -> {
                val target = rawCmd.substringAfter("click:").trim().replace("'", "\\'")
                val js = "(function(){var el=document.querySelector('$target')||Array.from(document.querySelectorAll('a,button,input[type=submit]')).find(function(x){return (x.innerText||x.value||'').indexOf('$target')>=0;});if(el){el.click();return 'OK';}return 'NOT_FOUND';})();"
                activeWv?.evaluateJavascript(js, null)
                "clicked:$target"
            }
            rawCmd.startsWith("scroll:", ignoreCase = true) -> {
                val dir = rawCmd.substringAfter("scroll:").trim()
                val dy = if (dir.equals("up", true)) -480 else 480
                activeWv?.evaluateJavascript(com.souly.net.automation.IdentityOtpHumanEngine.buildCurvedScrollJs(dy), null)
                "scrolled:$dir"
            }
            rawCmd.startsWith("eval:", ignoreCase = true) -> {
                val js = rawCmd.substringAfter("eval:").trim()
                activeWv?.evaluateJavascript(js, null)
                "evaluated_js"
            }
            else -> {
                Toast.makeText(this, "أمر من Hub: ${rawCmd.take(40)}", Toast.LENGTH_SHORT).show()
                "acknowledged"
            }
        }
        if (cmdId > 0L) {
            SoulyHubSyncClient.reportHubCommandStatus(config, cmdId, status)
        }
    }

    private fun openZainDrawer(initialPrompt: String? = null) {
        val url = tabs.getOrNull(activeTabIndex)?.let { it.webView?.url ?: it.url } ?: "https://gemini.google.com/app"
        val controller = object : com.souly.net.zain.ZainBrowserController {
            override fun getActiveUrl(): String {
                val t = tabs.getOrNull(activeTabIndex)
                return t?.webView?.url ?: t?.url ?: ""
            }

            override fun getActiveTitle(): String {
                val t = tabs.getOrNull(activeTabIndex)
                return t?.webView?.title ?: t?.title ?: ""
            }

            override fun getTabsSummary(): String {
                return tabs.mapIndexed { idx, t -> "#$idx:${t.title.take(18)}" }.joinToString(" | ")
            }

            override fun executeTool(
                tool: String,
                args: org.json.JSONObject,
                callback: (ok: Boolean, result: String) -> Unit
            ) {
                runOnUiThread {
                    when (tool.lowercase()) {
                        "new_tab" -> {
                            val target = args.optString("url").ifBlank { "https://www.google.com" }
                            toggleBentoHome(false)
                            openNewTab(target)
                            waitForPageSettle { callback(true, "فُتح تبويب جديد على ${getActiveUrl()}") }
                        }
                        "open_url" -> {
                            val target = args.optString("url")
                            if (target.isNotBlank()) {
                                toggleBentoHome(false)
                                navigateTo(target)
                                waitForPageSettle { callback(true, "تم فتح ${getActiveUrl()}") }
                            } else {
                                callback(false, "رابط فارغ")
                            }
                        }
                        "close_tab" -> {
                            val reqIdx = args.optInt("index", -1)
                            val targetIdx = if (reqIdx in tabs.indices) reqIdx else activeTabIndex
                            val tab = tabs.getOrNull(targetIdx)
                            if (tab == null) {
                                callback(false, "لا يوجد تبويب")
                            } else if (tab.isLocked) {
                                callback(false, "التبويب مقفول 🔒")
                            } else if (tabs.size <= 1) {
                                navigateTo("about:blank")
                                callback(true, "تم تفريغ التبويب الوحيد")
                            } else {
                                val removed = tabs.removeAt(targetIdx)
                                removed.webView?.let { webContainer.removeView(it); it.destroy() }
                                config.keepAliveLockedCount = tabs.count { it.isLocked }
                                switchToTab((activeTabIndex - 1).coerceAtLeast(0).coerceAtMost(tabs.lastIndex))
                                callback(true, "تم إغلاق التبويب #$targetIdx")
                            }
                        }
                        "reload" -> {
                            tabs.getOrNull(activeTabIndex)?.webView?.reload()
                            waitForPageSettle { callback(true, "تم تحديث الصفحة الحالية (${getActiveUrl()})") }
                        }
                        "switch_tab" -> {
                            val idx = args.optInt("index", 0)
                            if (idx in tabs.indices) {
                                switchToTab(idx)
                                callback(true, "تم الانتقال للتبويب #$idx")
                            } else {
                                callback(false, "رقم تبويب غير صالح")
                            }
                        }
                        "scroll" -> {
                            val dir = args.optString("direction", "down")
                            val px = args.optInt("pixels", 500)
                            val dy = if (dir == "up") -px else px
                            tabs.getOrNull(activeTabIndex)?.webView?.evaluateJavascript("window.scrollBy(0,$dy);", null)
                            callback(true, "تم التمرير $dir ($px px)")
                        }
                        "click_selector" -> {
                            val sel = args.optString("selector").replace("'", "\\'")
                            val txt = args.optString("text").replace("'", "\\'")
                            val runClick = {
                                val js = "(function(){var el=document.querySelector('$sel');if(!el&&'$txt'){el=Array.from(document.querySelectorAll('a,button,input[type=submit]')).find(function(x){return (x.innerText||x.value||'').indexOf('$txt')>=0;});}if(el){var r=el.getBoundingClientRect();el.click();return JSON.stringify({s:'CLICKED',l:r.left,t:r.top,r:r.right,b:r.bottom});}return 'NOT_FOUND';})();"
                                tabs.getOrNull(activeTabIndex)?.webView?.evaluateJavascript(js) { res ->
                                    val okClick = res?.contains("CLICKED") == true
                                    if (okClick) {
                                        runCatching {
                                            val cleanJson = res!!.trim('"').replace("\\\"", "\"")
                                            val obj = org.json.JSONObject(cleanJson)
                                            groundingOverlay.showElementTarget(
                                                obj.optDouble("l").toFloat(),
                                                obj.optDouble("t").toFloat(),
                                                obj.optDouble("r").toFloat(),
                                                obj.optDouble("b").toFloat()
                                            )
                                            uiHandler.postDelayed({ groundingOverlay.clearOverlay() }, 900L)
                                        }
                                    }
                                    callback(okClick, res ?: "NOT_FOUND")
                                } ?: callback(false, "لا يوجد تبويب نشط")
                            }
                            if (com.souly.net.automation.IdentityOtpHumanEngine.isCriticalActionLabel("$sel $txt")) {
                                SoulyGlassUi.showGlassDialog(
                                    this@MainActivity,
                                    "⚠ تأكيد إجراء حساس",
                                    "العنصر المطلوب نقره يبدو حساساً ($txt $sel). هل توافق؟",
                                    SoulyGlassUi.COLOR_ROSE
                                ) { dbox, dismiss ->
                                    dbox.addView(SoulyGlassUi.makeGlassActionButton(this@MainActivity, "✓ موافق، نفّذ", 0xFF064E3B.toInt(), SoulyGlassUi.COLOR_EMERALD) {
                                        dismiss()
                                        runClick()
                                    })
                                    dbox.addView(SoulyGlassUi.makeGlassActionButton(this@MainActivity, "✕ إلغاء", 0xFF1F1224.toInt(), SoulyGlassUi.COLOR_ROSE) {
                                        dismiss()
                                        callback(false, "ألغى المستخدم الإجراء الحساس")
                                    })
                                }
                            } else {
                                runClick()
                            }
                        }
                        "fill_input" -> {
                            val sel = args.optString("selector").replace("'", "\\'")
                            val valStr = args.optString("value").replace("'", "\\'")
                            val js = "(function(){var el=document.querySelector('$sel');if(el){el.focus();el.value='$valStr';el.dispatchEvent(new Event('input',{bubbles:true}));return 'FILLED';}return 'NOT_FOUND';})();"
                            tabs.getOrNull(activeTabIndex)?.webView?.evaluateJavascript(js) { res ->
                                callback(res?.contains("FILLED") == true, res ?: "NOT_FOUND")
                            } ?: callback(false, "لا يوجد تبويب نشط")
                        }
                        "extract_dom" -> {
                            val js = "(function(){return JSON.stringify({title:document.title,url:location.href,text:(document.body.innerText||'').slice(0,900)});})();"
                            tabs.getOrNull(activeTabIndex)?.webView?.evaluateJavascript(js) { res ->
                                callback(true, res ?: "{}")
                            } ?: callback(false, "{}")
                        }
                        else -> callback(false, "أداة غير معروفة: $tool")
                    }
                }
            }

            override fun saveAsActionTemplate(
                name: String,
                domain: String,
                steps: List<com.souly.net.zain.ZainToolAction>
            ) {
                val hostKey = domain.ifBlank { "general" }
                steps.forEachIndexed { idx, st ->
                    actionStore.insertStep(
                        com.souly.net.automation.ActionStepRecord(
                            siteHost = hostKey,
                            intentLabel = "$name #${idx + 1}",
                            actionType = st.tool,
                            cssSelector = st.args.optString("selector", ""),
                            fallbackText = st.args.optString("text", st.args.optString("url", "")),
                            fallbackCoords = "0.50,0.50",
                            valuePayload = st.args.toString()
                        )
                    )
                }
                Toast.makeText(this@MainActivity, "✓ حُفظ ${steps.size} خطوة في SQLite ($hostKey)", Toast.LENGTH_SHORT).show()
            }
        }
        ZainDrawerDialog.show(this, url, controller, initialPrompt)
    }

    private fun showAutomationAndTwTDialog() {
        val activeUrl = tabs.getOrNull(activeTabIndex)?.url ?: "https://gemini.google.com"
        val host = runCatching { Uri.parse(activeUrl).host }.getOrNull() ?: "default"
        SoulyGlassUi.showGlassDialog(
            this,
            "🎯 محرك الإجراءات ومسجّل TwT/TwTe",
            "الوضع النشط: ${executionMode.labelAr} | SQLite",
            SoulyGlassUi.COLOR_CYAN
        ) { box, dismiss ->
            val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            ExecutionMode.values().forEach { m ->
                val b = SoulyGlassUi.makeGlassActionButton(this, m.labelAr, SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_VIOLET) {
                    executionMode = m
                    Toast.makeText(this, "وضع التنفيذ: ${m.labelAr}", Toast.LENGTH_SHORT).show()
                }
                b.layoutParams = LinearLayout.LayoutParams(0, SoulyGlassUi.dp(this, 40), 1f).apply { marginEnd = 4 }
                modeRow.addView(b)
            }
            box.addView(modeRow)

            val etPlan = EditText(this).apply {
                hint = "اكتب وصفاً طبيعياً (مثال: اكتب بحث ثم اضغط بحث)"
                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                setHintTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
                minLines = 2
            }
            box.addView(etPlan)

            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "⚡ توليد وحفظ الخطوات في SQLite", SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_CYAN) {
                    val steps = actionStore.planFromNaturalText(host, etPlan.text.toString())
                    Toast.makeText(this, "✓ حُفظت ${steps.size} خطوات في SQLite", Toast.LENGTH_SHORT).show()
                    dismiss()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, SoulyGlassUi.dp(this@MainActivity, 40)).apply { topMargin = 8 }
                }
            )

            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "▶ تشغيل الخطوات المحفوظة ($host)", 0xFF162440.toInt(), SoulyGlassUi.COLOR_VIOLET) {
                    dismiss()
                    runSavedStepsForHost(host)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, SoulyGlassUi.dp(this@MainActivity, 40)).apply { topMargin = 8 }
                }
            )

            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "📋 نسخ تصدير TwT/TwTe JSON", 0xFF064E3B.toInt(), SoulyGlassUi.COLOR_EMERALD) {
                    val json = actionStore.exportAsTwTeJson("soulynet_flow_$host", host)
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("TwTeFlow", json))
                    Toast.makeText(this, "✓ نُسخ مخطط TwTe JSON للحافظة", Toast.LENGTH_SHORT).show()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, SoulyGlassUi.dp(this@MainActivity, 40)).apply { topMargin = 8 }
                }
            )
        }
    }

    private fun showIdentityAndOtpDialog() {
        val current = IdentityOtpHumanEngine.loadIdentity(this)
        SoulyGlassUi.showGlassDialog(
            this,
            "🪪 الهوية والسلوك البشري وصائد OTP",
            "تأخير بشري 45–130ms + /api/v1/sms/incoming",
            SoulyGlassUi.COLOR_CYAN
        ) { box, dismiss ->
            val etName = EditText(this).apply {
                hint = "الاسم الكامل"
                setText(current.fullName)
                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                setHintTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
            }
            val etEmail = EditText(this).apply {
                hint = "البريد الإلكتروني"
                setText(current.email)
                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                setHintTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
            }
            val etPhone = EditText(this).apply {
                hint = "رقم الهاتف"
                setText(current.phone)
                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                setHintTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
            }
            box.addView(etName)
            box.addView(etEmail)
            box.addView(etPhone)

            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "💾 حفظ الهوية وكتابة بشرية", SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_CYAN) {
                    val prof = IdentityProfile(etName.text.toString(), etEmail.text.toString(), etPhone.text.toString())
                    IdentityOtpHumanEngine.saveIdentity(this, prof)
                    if (prof.email.isNotBlank()) {
                        tabs.getOrNull(activeTabIndex)?.webView?.evaluateJavascript(
                            IdentityOtpHumanEngine.buildHumanTypingJs("input[type=email], input[name*=email i]", prof.email),
                            null
                        )
                    }
                    Toast.makeText(this, "✓ تم حفظ الهوية وتفعيل الكتابة البشرية", Toast.LENGTH_SHORT).show()
                    dismiss()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, SoulyGlassUi.dp(this@MainActivity, 40)).apply { topMargin = 8 }
                }
            )

            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "🔑 التقاط OTP من Souly Hub وتعبئته", 0xFF064E3B.toInt(), SoulyGlassUi.COLOR_EMERALD) {
                    IdentityOtpHumanEngine.huntLatestOtpFromHub(config) { ok, otp, detail ->
                        Toast.makeText(this, detail, Toast.LENGTH_LONG).show()
                        if (ok && !otp.isNullOrBlank()) {
                            tabs.getOrNull(activeTabIndex)?.webView?.evaluateJavascript(
                                IdentityOtpHumanEngine.buildHumanTypingJs("input[autocomplete='one-time-code'], input[name*=otp i], input[type=tel]", otp),
                                null
                            )
                        }
                    }
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, SoulyGlassUi.dp(this@MainActivity, 40)).apply { topMargin = 8 }
                }
            )
        }
    }

    private fun showSmartImporterAndLogsDialog() {
        val activeUrl = tabs.getOrNull(activeTabIndex)?.url ?: "https://gemini.google.com"
        val previews = SmartImporterAndLogs.scanDownloadsPreview(this)
        val withinBudget = SmartImporterAndLogs.isAppHeapWithinBudgetMb(192)
        SoulyGlassUi.showGlassDialog(
            this,
            "📥 المستورد الذكي والسجلات — V2.5",
            "ملفات Downloads: ${previews.size} | الذاكرة <=192MB: ${if (withinBudget) "✓" else "!"}",
            SoulyGlassUi.COLOR_EMERALD
        ) { box, dismiss ->
            previews.take(3).forEach { st ->
                box.addView(
                    SoulyGlassUi.makeGlassActionButton(
                        this,
                        "دمج ${st.sourceLabel} (C:${st.cookiesCount} B:${st.bookmarksCount} H:${st.historyCount})"
                    ) {
                        val msg = SmartImporterAndLogs.applySelectiveImport(
                            context = this,
                            config = config,
                            activeUrl = activeUrl,
                            stats = st,
                            mergeCookies = true,
                            mergeBookmarks = true,
                            mergeHistory = true
                        )
                        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                        dismiss()
                    }.apply {
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, SoulyGlassUi.dp(this@MainActivity, 40)).apply { bottomMargin = 6 }
                    }
                )
            }
            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "↩ تراجع عن آخر دمج (Undo)", SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_AMBER) {
                    val undone = SmartImporterAndLogs.undoLastMerge(this, config)
                    Toast.makeText(this, if (undone) "✓ تم التراجع بنجاح" else "لا توجد لقطة سابقة للتراجع", Toast.LENGTH_SHORT).show()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, SoulyGlassUi.dp(this@MainActivity, 40)).apply { topMargin = 6 }
                }
            )
            box.addView(
                SoulyGlassUi.makeGlassActionButton(this, "📤 تصدير السجلات JSON + CSV إلى SoulyNet_Backups", 0xFF064E3B.toInt(), SoulyGlassUi.COLOR_EMERALD) {
                    val jFile = SmartImporterAndLogs.writeExportFile("soulynet_logs", "json", SmartImporterAndLogs.exportFilteredLogsJson(this))
                    val cFile = SmartImporterAndLogs.writeExportFile("soulynet_logs", "csv", SmartImporterAndLogs.exportFilteredLogsCsv(this))
                    Toast.makeText(this, "✓ حُفظ: ${jFile.name} و ${cFile.name}", Toast.LENGTH_LONG).show()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, SoulyGlassUi.dp(this@MainActivity, 40)).apply { topMargin = 6 }
                }
            )
        }
    }

    private fun applyQuantumBarPosition() {
        val bar = vQuantumProgress ?: return
        val parent = bar.parent as? ViewGroup ?: return
        parent.removeView(bar)
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            SoulyGlassUi.dp(this, 3)
        )
        when (config.quantumBarPosition) {
            QuantumBarPosition.TOP_ABOVE_OMNI.id -> {
                val omniIdx = parent.indexOfChild(omniboxRow).coerceAtLeast(0)
                parent.addView(bar, omniIdx, lp)
            }
            QuantumBarPosition.BOTTOM_EDGE.id -> {
                val rootLayout = findViewById<View>(R.id.bottomNavStrip)?.parent as? ViewGroup ?: parent
                val navIdx = rootLayout.indexOfChild(findViewById(R.id.bottomNavStrip)).coerceAtLeast(0)
                rootLayout.addView(bar, navIdx, lp)
            }
            else -> {
                val editIdx = parent.indexOfChild(findViewById(R.id.svOmniEditBar))
                val insertAt = if (editIdx >= 0) editIdx + 1 else parent.indexOfChild(omniboxRow) + 1
                parent.addView(bar, insertAt.coerceAtMost(parent.childCount), lp)
            }
        }
        SoulyProgressController.applyConfig(bar, config)
    }

    private fun runSavedStepsForHost(host: String) {
        val steps = actionStore.listSteps(host, 20).reversed()
        val wv = tabs.getOrNull(activeTabIndex)?.webView
        if (steps.isEmpty() || wv == null) {
            Toast.makeText(this, "لا توجد خطوات محفوظة لـ $host", Toast.LENGTH_SHORT).show()
            return
        }
        fun execStep(idx: Int) {
            if (idx >= steps.size) {
                Toast.makeText(this, "✓ اكتمل تنفيذ ${steps.size} خطوات", Toast.LENGTH_SHORT).show()
                return
            }
            val st = steps[idx]
            val runNow = {
                when (st.actionType) {
                    "scroll" -> {
                        wv.evaluateJavascript(com.souly.net.automation.IdentityOtpHumanEngine.buildCurvedScrollJs(420), null)
                        waitForPageSettle(1500L) { execStep(idx + 1) }
                    }
                    "type_text" -> {
                        val sel = st.cssSelector.ifBlank { "input, textarea" }
                        wv.evaluateJavascript(
                            com.souly.net.automation.IdentityOtpHumanEngine.buildHumanTypingJs(sel, st.valuePayload),
                            null
                        )
                        waitForPageSettle(1500L) { execStep(idx + 1) }
                    }
                    else -> {
                        val sel = st.cssSelector.ifBlank { "button, a" }.replace("'", "\\'")
                        val txt = st.fallbackText.replace("'", "\\'")
                        val js = "(function(){var el=document.querySelector('$sel');if(!el&&'$txt'){el=Array.from(document.querySelectorAll('a,button,input[type=submit]')).find(function(x){return (x.innerText||x.value||'').indexOf('$txt')>=0;});}if(el){var r=el.getBoundingClientRect();el.click();return JSON.stringify({l:r.left,t:r.top,r:r.right,b:r.bottom});}return '';})();"
                        wv.evaluateJavascript(js) { res ->
                            runCatching {
                                val clean = res?.trim('"')?.replace("\\\"", "\"").orEmpty()
                                if (clean.startsWith("{")) {
                                    val o = org.json.JSONObject(clean)
                                    groundingOverlay.showElementTarget(
                                        o.optDouble("l").toFloat(),
                                        o.optDouble("t").toFloat(),
                                        o.optDouble("r").toFloat(),
                                        o.optDouble("b").toFloat()
                                    )
                                    uiHandler.postDelayed({ groundingOverlay.clearOverlay() }, 700L)
                                }
                            }
                            waitForPageSettle(1800L) { execStep(idx + 1) }
                        }
                    }
                }
            }
            if (executionMode == com.souly.net.automation.ExecutionMode.INTERACTIVE &&
                com.souly.net.automation.IdentityOtpHumanEngine.isCriticalActionLabel("${st.intentLabel} ${st.fallbackText}")
            ) {
                SoulyGlassUi.showGlassDialog(
                    this,
                    "⚠ تأكيد خطوة حساسة (${idx + 1}/${steps.size})",
                    st.intentLabel,
                    SoulyGlassUi.COLOR_ROSE
                ) { dbox, dismiss ->
                    dbox.addView(SoulyGlassUi.makeGlassActionButton(this, "✓ نفّذ", 0xFF064E3B.toInt(), SoulyGlassUi.COLOR_EMERALD) {
                        dismiss(); runNow()
                    })
                    dbox.addView(SoulyGlassUi.makeGlassActionButton(this, "✕ إيقاف", 0xFF1F1224.toInt(), SoulyGlassUi.COLOR_ROSE) {
                        dismiss()
                    })
                }
            } else {
                runNow()
            }
        }
        execStep(0)
    }

    private fun wireV26MockupControls() {
        val btnTopHubView = findViewById<TextView>(R.id.btnTopHub)
        btnTopHubView?.setOnClickListener {
            btnTopHubView.text = "● Hub..."
            SoulyHubSyncClient.pullFromHub(config) { ok, msg ->
                btnTopHubView.text = if (ok) "● Hub ✓" else "● Hub ✕"
                btnTopHubView.setTextColor(android.graphics.Color.parseColor(if (ok) "#10B981" else "#F43F5E"))
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        }
        btnTopHubView?.setOnLongClickListener {
            showHubConfigDialog()
            true
        }
        val zainDot = findViewById<View>(R.id.vZainStatusDot)
        val hasZainKey = com.souly.net.zain.ZainAiClient(this).apiKey.isNotBlank()
        zainDot?.setBackgroundColor(android.graphics.Color.parseColor(if (hasZainKey) "#10B981" else "#F59E0B"))
        findViewById<View>(R.id.btnTopAutoHide)?.setOnClickListener {
            showAutoHideManagerDialog()
        }
        findViewById<View>(R.id.btnTopCmdK)?.setOnClickListener {
            showCommandPalette()
        }
        val stripToggle = findViewById<TextView>(R.id.btnStripModeToggle)
        val svQuick = findViewById<View>(R.id.svQuickRepliesRow)
        val svTpl = findViewById<View>(R.id.svTemplatesRow)
        var showingTemplates = false
        stripToggle?.setOnClickListener {
            showingTemplates = !showingTemplates
            stripToggle.text = if (showingTemplates) "📑 قوالب" else "⚡ سريع"
            svQuick?.visibility = if (showingTemplates) View.GONE else View.VISIBLE
            svTpl?.visibility = if (showingTemplates) View.VISIBLE else View.GONE
        }
        val sv5Row = findViewById<View>(R.id.dockRowSv5)
        val sv5Toggle = findViewById<TextView>(R.id.btnSv5DrawerToggle)
        sv5Toggle?.setOnClickListener {
            val open = sv5Row?.visibility != View.VISIBLE
            sv5Row?.visibility = if (open) View.VISIBLE else View.GONE
            sv5Toggle.setBackgroundResource(
                if (open) R.drawable.bg_glass_pill_active else R.drawable.bg_glass_pill
            )
        }
        findViewById<View>(R.id.btnZainOmnibox)?.setOnClickListener {
            openZainDrawer()
        }
        findViewById<View>(R.id.btnOmniPrevTab)?.setOnClickListener {
            if (tabs.size > 1) {
                switchToTab((activeTabIndex - 1 + tabs.size) % tabs.size)
            }
        }
        findViewById<View>(R.id.btnOmniNextTab)?.setOnClickListener {
            if (tabs.size > 1) {
                switchToTab((activeTabIndex + 1) % tabs.size)
            }
        }
        findViewById<View>(R.id.btnOmniBookmark)?.setOnClickListener {
            val cur = tabs.getOrNull(activeTabIndex)
            val curUrl = cur?.webView?.url ?: cur?.url ?: ""
            val added = SoulyBrowserStore.toggleBookmark(this, cur?.title ?: curUrl, curUrl)
            updateOmniBookmarkStar(curUrl)
            Toast.makeText(this, if (added) "★ أُضيفت للمفضلة" else "أُزيلت من المفضلة", Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.btnContextStripAction)?.setOnClickListener {
            showAutomationAndTwTDialog()
        }
        val svTopVisited = findViewById<android.widget.HorizontalScrollView>(R.id.svTopVisitedBar)
        val llTopVisited = findViewById<LinearLayout>(R.id.llTopVisitedIcons)
        val etOmni = findViewById<EditText>(R.id.etUrl)
        fun refreshTopVisitedBar() {
            val box = llTopVisited ?: return
            box.removeAllViews()
            val top10 = SoulyBrowserStore.getTopVisitedUnique(this, 10)
            top10.forEach { item ->
                val host = runCatching { Uri.parse(item.url).host?.removePrefix("www.") }.getOrNull().orEmpty()
                val label = host.ifBlank { item.title }.take(10)
                val glyph = label.firstOrNull()?.uppercaseChar()?.toString() ?: "🌐"
                val pill = TextView(this).apply {
                    text = "$glyph $label ×${item.visitCount}"
                    textSize = 9.5f
                    setTextColor(android.graphics.Color.parseColor("#F1F5F9"))
                    setBackgroundResource(R.drawable.bg_glass_pill)
                    gravity = android.view.Gravity.CENTER
                    setPadding(16, 4, 16, 4)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        SoulyGlassUi.dp(this@MainActivity, 30)
                    ).apply { marginEnd = 6 }
                    setOnClickListener {
                        svTopVisited?.visibility = View.GONE
                        etOmni?.clearFocus()
                        toggleBentoHome(false)
                        navigateTo(item.url)
                    }
                }
                box.addView(pill)
            }
        }
        val svEditBar = findViewById<android.widget.HorizontalScrollView>(R.id.svOmniEditBar)
        val llEditChips = findViewById<LinearLayout>(R.id.llOmniEditChips)
        fun buildOmniEditChips() {
            val box = llEditChips ?: return
            box.removeAllViews()
            val actions = listOf<Pair<String, () -> Unit>>(
                "تحديد الكل" to { etOmni?.selectAll() },
                "النطاق فقط" to {
                    val cur = etOmni?.text?.toString().orEmpty()
                    val host = runCatching { Uri.parse(cur).host }.getOrNull().orEmpty()
                    val s = if (host.isNotEmpty()) cur.indexOf(host) else -1
                    if (s >= 0) etOmni?.setSelection(s, s + host.length)
                },
                "المسار" to {
                    val cur = etOmni?.text?.toString().orEmpty()
                    val schemeEnd = cur.indexOf("://").let { if (it >= 0) it + 3 else 0 }
                    val slash = cur.indexOf('/', schemeEnd)
                    if (slash >= 0) etOmni?.setSelection(slash, cur.length)
                },
                "نسخ" to {
                    val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("URL", etOmni?.text?.toString().orEmpty()))
                    Toast.makeText(this, "✓ نُسخ الرابط", Toast.LENGTH_SHORT).show()
                },
                "لصق وفتح" to { pasteAndGoFromClipboard() },
                "مسح ✕" to { etOmni?.setText("") },
                "https://" to {
                    val ed = etOmni ?: return@to
                    val next = "https://" + ed.text.toString().removePrefix("https://").removePrefix("http://")
                    ed.setText(next)
                    ed.setSelection(next.length)
                },
                "www." to { etOmni?.let { it.text.insert(it.selectionStart.coerceAtLeast(0), "www.") } },
                ".com" to { etOmni?.let { it.text.insert(it.selectionStart.coerceAtLeast(0), ".com") } },
                ".eg" to { etOmni?.let { it.text.insert(it.selectionStart.coerceAtLeast(0), ".eg") } },
                ".net" to { etOmni?.let { it.text.insert(it.selectionStart.coerceAtLeast(0), ".net") } },
                "/" to { etOmni?.let { it.text.insert(it.selectionStart.coerceAtLeast(0), "/") } }
            )
            actions.forEach { (label, fn) ->
                val chip = TextView(this).apply {
                    text = label
                    textSize = 9.5f
                    setTextColor(android.graphics.Color.parseColor("#00F0FF"))
                    setBackgroundResource(R.drawable.bg_glass_pill)
                    gravity = android.view.Gravity.CENTER
                    setPadding(14, 2, 14, 2)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        SoulyGlassUi.dp(this@MainActivity, 26)
                    ).apply { marginEnd = 5 }
                    setOnClickListener { fn() }
                }
                box.addView(chip)
            }
        }
        val omniChromeIds = listOf(
            R.id.btnZainOmnibox, R.id.btnOmniPrevTab, R.id.btnPasteGo,
            R.id.btnOmniBookmark, R.id.btnOmniNextTab, R.id.btnMode, R.id.btnTabs
        )
        etOmni?.setOnFocusChangeListener { _, hasFocus ->
            omniChromeIds.forEach { id ->
                findViewById<View>(id)?.visibility = if (hasFocus) View.GONE else View.VISIBLE
            }
            if (hasFocus) {
                buildOmniEditChips()
                svEditBar?.visibility = View.VISIBLE
                refreshTopVisitedBar()
                svTopVisited?.visibility = if ((llTopVisited?.childCount ?: 0) > 0) View.VISIBLE else View.GONE
                renderOmniboxSuggestions(etOmni?.text?.toString().orEmpty())
            } else {
                svEditBar?.visibility = View.GONE
                svTopVisited?.visibility = View.GONE
                uiHandler.postDelayed({ omniboxSuggestionsBox.visibility = View.GONE }, 160L)
            }
        }
        val topStatus = findViewById<View>(R.id.topStatusBar)
        val ctxStrip = findViewById<View>(R.id.contextStrip)
        findViewById<View>(R.id.vTopRevealHandle)?.setOnClickListener {
            val show = topStatus?.visibility != View.VISIBLE
            topStatus?.visibility = if (show) View.VISIBLE else View.GONE
            ctxStrip?.visibility = if (show) View.VISIBLE else View.GONE
            if (show) {
                topStatus?.removeCallbacks(hideTopBarsRunnable)
                topStatus?.postDelayed(hideTopBarsRunnable, 8000L)
            }
        }
        findViewById<View>(R.id.btnAiMenu)?.setOnLongClickListener {
            val curUrl = tabs.getOrNull(activeTabIndex)?.let { it.webView?.url ?: it.url } ?: ""
            UnifiedControlCenterDialog.show(
                context = this,
                config = config,
                actionStore = actionStore,
                activeUrl = curUrl,
                initialMainTab = "settings"
            )
            true
        }
    }
}
