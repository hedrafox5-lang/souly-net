package com.souly.net.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.souly.net.R
import com.souly.net.automation.IdentityOtpHumanEngine
import com.souly.net.automation.IdentityProfile
import com.souly.net.automation.SoulyActionStore
import com.souly.net.core.SmartImporterAndLogs
import com.souly.net.core.SoulyNetConfig
import com.souly.net.zain.ZainAiClient
import com.souly.net.zain.ZainProvider

/**
 * SoulyNet V2.6.0 — Unified Control Center matching SoulyNet_NewDesign_htmlMockup_3.html:
 * - 3 Main Tabs: ⚙️ الإعدادات | 📜 السجلات | 📥 الاستيراد
 * - 4 Settings Sub-Tabs: 🤖 مزود AI | 🌐 المواقع والإجراءات | 🪪 الهوية & OTP | 🧠 السلوك البشري
 * - Persistent Footer: active model badge + 💾 حفظ الكل
 * - Zero blur / RenderEffect; GPU-accelerated 3D Obsidian layer-list drawables.
 */
object UnifiedControlCenterDialog {

    fun show(
        context: Context,
        config: SoulyNetConfig,
        actionStore: SoulyActionStore,
        activeUrl: String,
        initialMainTab: String = "settings",
        onRefreshUi: () -> Unit = {}
    ): Dialog {
        val prefs = context.getSharedPreferences("soulynet_v26_prefs", Context.MODE_PRIVATE)
        val zain = ZainAiClient(context)

        var mainTab = initialMainTab // settings | logs | import
        var subTab = "provider"      // provider | websites | identity | behavior
        var showKey = false
        var modelFilter = ""
        var logStatusFilter = "all"
        var logSearch = ""
        var importSource = "Chrome"
        var lastImportDone = false
        val importGroups = mutableMapOf("bookmarks" to true, "history" to true, "cookies" to true)

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setGravity(Gravity.BOTTOM)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(Color.parseColor("#070B14"))
        }

        // Top Header (Mockup 3)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#070B14"))
            setPadding(24, 18, 24, 16)
        }
        val headerIcon = TextView(context).apply {
            text = "⚙️"
            textSize = 14f
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_glass_pill_active)
            layoutParams = LinearLayout.LayoutParams(68, 68).apply { marginEnd = 16 }
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(context).apply {
            text = "مركز الإعدادات والسجلات والاستيراد"
            textSize = 12.5f
            paint.isFakeBoldText = true
            setTextColor(SoulyGlassUi.COLOR_CYAN)
        })
        titleCol.addView(TextView(context).apply {
            text = "SoulyNet × Zain • By Hedra Adel"
            textSize = 9.5f
            setTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
        })
        val badgeOk = TextView(context).apply {
            text = "Android 8.1 OK"
            textSize = 9.5f
            paint.isFakeBoldText = true
            setTextColor(SoulyGlassUi.COLOR_EMERALD)
            setBackgroundResource(R.drawable.bg_glass_pill)
            setPadding(16, 8, 16, 8)
        }
        val closeBtn = TextView(context).apply {
            text = "✕"
            textSize = 14f
            setTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
            setPadding(18, 8, 8, 8)
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(headerIcon)
        header.addView(titleCol)
        header.addView(badgeOk)
        header.addView(closeBtn)
        root.addView(header)

        // 3 Main Tabs Row (Mockup 3)
        val mainTabsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#090F1D"))
            setPadding(16, 12, 16, 12)
        }
        root.addView(mainTabsRow)

        // 4 Sub-Tabs Row for Settings (Mockup 3)
        val subScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(Color.parseColor("#0B1222"))
            setPadding(16, 10, 16, 10)
        }
        val subTabsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        subScroll.addView(subTabsRow)
        root.addView(subScroll)

        // Scrollable Content Area
        val contentScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isFillViewport = true
        }
        val contentArea = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 20, 22, 20)
        }
        contentScroll.addView(contentArea)
        root.addView(contentScroll)

        var render: () -> Unit = {}

        // Footer (Mockup 3)
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#070B14"))
            setPadding(22, 14, 22, 14)
        }
        val tvActiveModel = TextView(context).apply {
            text = "Model: ${zain.selectedModel}"
            textSize = 10f
            setTextColor(SoulyGlassUi.COLOR_CYAN)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnSaveAll = TextView(context).apply {
            text = if (config.settingsViewMode == "cards") "☰ قائمة | 💾 حفظ" else "⊞ كروت | 💾 حفظ"
            textSize = 10.5f
            paint.isFakeBoldText = true
            setTextColor(Color.parseColor("#6EE7B7"))
            setBackgroundResource(R.drawable.bg_glass_pill)
            setPadding(22, 10, 22, 10)
            setOnClickListener {
                config.settingsViewMode = if (config.settingsViewMode == "cards") "list" else "cards"
                text = if (config.settingsViewMode == "cards") "☰ قائمة | 💾 حفظ" else "⊞ كروت | 💾 حفظ"
                com.souly.net.core.SoulyBrowserStore.exportFullBackup(context, config, activeUrl)
                onRefreshUi()
                render()
                Toast.makeText(context, "✓ نمط الإعدادات: ${if (config.settingsViewMode == "cards") "كروت" else "قائمة"} + نسخة احتياطية", Toast.LENGTH_SHORT).show()
            }
        }
        footer.addView(tvActiveModel)
        footer.addView(btnSaveAll)
        root.addView(footer)

        fun pill(label: String, active: Boolean, color: Int = Color.parseColor("#F1F5F9"), onClick: () -> Unit): TextView {
            return TextView(context).apply {
                text = label
                textSize = 10.5f
                paint.isFakeBoldText = true
                gravity = Gravity.CENTER
                setTextColor(color)
                setBackgroundResource(if (active) R.drawable.bg_glass_pill_active else R.drawable.bg_glass_pill)
                setPadding(20, 12, 20, 12)
                setOnClickListener { onClick() }
            }
        }

        fun card(): LinearLayout {
            val isList = config.settingsViewMode == "list"
            return LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(if (isList) R.drawable.bg_glass_pill else R.drawable.bg_glass_card)
                if (isList) setPadding(14, 10, 14, 10) else setPadding(22, 20, 22, 20)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = if (isList) 8 else 18 }
            }
        }

        render = {
            tvActiveModel.text = "Model: ${zain.selectedModel}"
            mainTabsRow.removeAllViews()
            listOf(
                "settings" to "⚙️ الإعدادات",
                "logs" to "📜 السجلات",
                "import" to "📥 الاستيراد"
            ).forEachIndexed { idx, (key, label) ->
                val p = pill(label, mainTab == key) {
                    mainTab = key
                    render()
                }
                p.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < 2) marginEnd = 10
                }
                mainTabsRow.addView(p)
            }

            subScroll.visibility = if (mainTab == "settings") View.VISIBLE else View.GONE
            subTabsRow.removeAllViews()
            if (mainTab == "settings") {
                listOf(
                    "provider" to "🤖 مزود AI",
                    "websites" to "🌐 المواقع والإجراءات",
                    "identity" to "🪪 الهوية & OTP",
                    "behavior" to "🧠 السلوك البشري"
                ).forEach { (key, label) ->
                    val p = pill(label, subTab == key) {
                        subTab = key
                        render()
                    }
                    p.layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = 8 }
                    subTabsRow.addView(p)
                }
            }

            contentArea.removeAllViews()
            when (mainTab) {
                "settings" -> when (subTab) {
                    "provider" -> {
                        val c1 = card()
                        c1.addView(TextView(context).apply {
                            text = "اختيار قالب المزود السريع"
                            textSize = 12f
                            paint.isFakeBoldText = true
                            setTextColor(SoulyGlassUi.COLOR_CYAN)
                            setPadding(0, 0, 0, 12)
                        })
                        val pRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                        ZainProvider.values().forEachIndexed { i, prov ->
                            val b = pill(prov.label, zain.provider == prov) {
                                zain.provider = prov
                                zain.baseUrl = prov.defaultBaseUrl
                                render()
                            }
                            b.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                if (i < ZainProvider.values().lastIndex) marginEnd = 8
                            }
                            pRow.addView(b)
                        }
                        c1.addView(pRow)

                        c1.addView(TextView(context).apply {
                            text = "Provider Base URL"
                            textSize = 10f
                            setTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
                            setPadding(0, 14, 0, 4)
                        })
                        val etBase = EditText(context).apply {
                            setText(zain.baseUrl)
                            textSize = 10.5f
                            setTextColor(Color.WHITE)
                            setBackgroundResource(R.drawable.bg_omnibox_shell)
                            setPadding(16, 12, 16, 12)
                            textDirection = View.TEXT_DIRECTION_LTR
                        }
                        c1.addView(etBase)

                        c1.addView(TextView(context).apply {
                            text = "API Key"
                            textSize = 10f
                            setTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
                            setPadding(0, 12, 0, 4)
                        })
                        val keyRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                        val etKey = EditText(context).apply {
                            setText(zain.apiKey)
                            hint = "AIza... أو sk-..."
                            setHintTextColor(Color.parseColor("#64748B"))
                            textSize = 10.5f
                            setTextColor(Color.WHITE)
                            inputType = if (showKey) InputType.TYPE_CLASS_TEXT else (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
                            setBackgroundResource(R.drawable.bg_omnibox_shell)
                            setPadding(16, 12, 16, 12)
                            textDirection = View.TEXT_DIRECTION_LTR
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 8 }
                        }
                        val btnEye = pill(if (showKey) "🙈" else "👁️", false) {
                            zain.apiKey = etKey.text.toString().trim()
                            showKey = !showKey
                            render()
                        }
                        keyRow.addView(etKey)
                        keyRow.addView(btnEye)
                        c1.addView(keyRow)

                        val btnRow = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            setPadding(0, 14, 0, 0)
                        }
                        val btnTest = pill("اختبار الاتصال", false, Color.parseColor("#6EE7B7")) {
                            zain.baseUrl = etBase.text.toString().trim()
                            zain.apiKey = etKey.text.toString().trim()
                            zain.fetchModels { ok, _, msg ->
                                Toast.makeText(context, if (ok) "✓ الاتصال ناجح ($msg)" else msg, Toast.LENGTH_SHORT).show()
                            }
                        }
                        btnTest.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 8 }
                        val btnFetch = TextView(context).apply {
                            text = "Get Models ↻"
                            textSize = 10.5f
                            paint.isFakeBoldText = true
                            gravity = Gravity.CENTER
                            setTextColor(Color.parseColor("#070B14"))
                            setBackgroundResource(R.drawable.bg_accent_gradient)
                            setPadding(18, 12, 18, 12)
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                            setOnClickListener {
                                zain.baseUrl = etBase.text.toString().trim()
                                zain.apiKey = etKey.text.toString().trim()
                                zain.fetchModels { _, models, msg ->
                                    if (models.isNotEmpty()) zain.cachedModels = models
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    render()
                                }
                            }
                        }
                        btnRow.addView(btnTest)
                        btnRow.addView(btnFetch)
                        c1.addView(btnRow)
                        contentArea.addView(c1)

                        val c2 = card()
                        c2.addView(TextView(context).apply {
                            text = "اختيار النموذج (SelectBox) • نشط: ${zain.selectedModel}"
                            textSize = 11f
                            paint.isFakeBoldText = true
                            setTextColor(Color.parseColor("#C4B5FD"))
                            setPadding(0, 0, 0, 10)
                        })
                        val etFilter = EditText(context).apply {
                            setText(modelFilter)
                            hint = "فلترة النماذج..."
                            setHintTextColor(Color.parseColor("#64748B"))
                            textSize = 11f
                            setTextColor(Color.WHITE)
                            setBackgroundResource(R.drawable.bg_omnibox_shell)
                            setPadding(16, 10, 16, 10)
                            addTextChangedListener(object : TextWatcher {
                                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                                override fun afterTextChanged(s: Editable?) {
                                    modelFilter = s?.toString().orEmpty()
                                }
                            })
                        }
                        c2.addView(etFilter)
                        val models = zain.cachedModels.ifEmpty {
                            listOf("gemini-2.5-pro", "gemini-2.5-flash", "gemini-2.0-flash-lite", "gpt-4o")
                        }.filter { modelFilter.isBlank() || it.contains(modelFilter, true) }
                        models.forEach { m ->
                            val row = pill(if (m == zain.selectedModel) "$m   ✓" else m, m == zain.selectedModel) {
                                zain.selectedModel = m
                                render()
                            }
                            row.gravity = Gravity.START
                            row.layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = 8 }
                            c2.addView(row)
                        }
                        contentArea.addView(c2)
                    }

                    "websites" -> {
                        val saved = actionStore.listSteps(limit = 30)
                        if (saved.isEmpty()) {
                            val c = card()
                            c.addView(TextView(context).apply {
                                text = "⚡ لا توجد إجراءات محفوظة بعد — افتح درج «زَيْن» واختر «تعلّم بالمشاهدة» لتسجيل بصمات العناصر متعددة الطبقات."
                                textSize = 11.5f
                                setTextColor(Color.parseColor("#CBD5E1"))
                            })
                            contentArea.addView(c)
                        } else {
                            saved.groupBy { it.siteHost }.forEach { (host, steps) ->
                                val c = card()
                                c.addView(TextView(context).apply {
                                    text = "🌐 $host  •  ${steps.size} خطوة"
                                    textSize = 12f
                                    paint.isFakeBoldText = true
                                    setTextColor(SoulyGlassUi.COLOR_CYAN)
                                    setPadding(0, 0, 0, 8)
                                })
                                steps.forEach { st ->
                                    c.addView(TextView(context).apply {
                                        text = "⚡ ${st.intentLabel} (${st.actionType})\nSelector: ${st.cssSelector} | Fallback: ${st.fallbackText}"
                                        textSize = 10f
                                        setTextColor(Color.parseColor("#CBD5E1"))
                                        setPadding(0, 4, 0, 6)
                                    })
                                }
                                contentArea.addView(c)
                            }
                        }
                    }

                    "identity" -> {
                        val id = IdentityOtpHumanEngine.loadIdentity(context)
                        val c = card()
                        c.addView(TextView(context).apply {
                            text = "🪪 الهوية الشخصية للملء الذكي"
                            textSize = 12f
                            paint.isFakeBoldText = true
                            setTextColor(SoulyGlassUi.COLOR_CYAN)
                            setPadding(0, 0, 0, 10)
                        })
                        val etName = EditText(context).apply {
                            setText(id.fullName)
                            hint = "الاسم الكامل"
                            textSize = 11f
                            setTextColor(Color.WHITE)
                            setBackgroundResource(R.drawable.bg_omnibox_shell)
                            setPadding(16, 10, 16, 10)
                        }
                        val etMail = EditText(context).apply {
                            setText(id.email)
                            hint = "البريد الإلكتروني"
                            textSize = 11f
                            setTextColor(Color.WHITE)
                            setBackgroundResource(R.drawable.bg_omnibox_shell)
                            setPadding(16, 10, 16, 10)
                            textDirection = View.TEXT_DIRECTION_LTR
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8 }
                        }
                        val etPhone = EditText(context).apply {
                            setText(id.phone)
                            hint = "رقم الهاتف"
                            textSize = 11f
                            setTextColor(Color.WHITE)
                            setBackgroundResource(R.drawable.bg_omnibox_shell)
                            setPadding(16, 10, 16, 10)
                            textDirection = View.TEXT_DIRECTION_LTR
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8 }
                        }
                        c.addView(etName)
                        c.addView(etMail)
                        c.addView(etPhone)
                        val btnSaveId = pill("💾 حفظ بيانات الهوية", true) {
                            IdentityOtpHumanEngine.saveIdentity(
                                context,
                                IdentityProfile(
                                    fullName = etName.text.toString().trim(),
                                    email = etMail.text.toString().trim(),
                                    phone = etPhone.text.toString().trim()
                                )
                            )
                            Toast.makeText(context, "✓ تم حفظ الهوية الشخصية", Toast.LENGTH_SHORT).show()
                        }
                        btnSaveId.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 12 }
                        c.addView(btnSaveId)
                        contentArea.addView(c)

                        val otpCard = card()
                        val otpSrc = prefs.getString("otp_source", "SMS (Souly Hub)") ?: "SMS (Souly Hub)"
                        val otpFill = prefs.getBoolean("otp_autofill", true)
                        otpCard.addView(TextView(context).apply {
                            text = "🎯 صيّاد الـ OTP التلقائي"
                            textSize = 12f
                            paint.isFakeBoldText = true
                            setTextColor(SoulyGlassUi.COLOR_AMBER)
                            setPadding(0, 0, 0, 10)
                        })
                        otpCard.addView(pill("مصدر المراقبة: $otpSrc", false, SoulyGlassUi.COLOR_CYAN) {
                            val next = if (otpSrc.contains("SMS")) "البريد الإلكتروني" else "SMS (Souly Hub)"
                            prefs.edit().putString("otp_source", next).apply()
                            render()
                        })
                        val fillBtn = pill("التعبئة التلقائية: ${if (otpFill) "ON" else "OFF"}", otpFill) {
                            prefs.edit().putBoolean("otp_autofill", !otpFill).apply()
                            render()
                        }
                        fillBtn.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8 }
                        otpCard.addView(fillBtn)
                        contentArea.addView(otpCard)
                    }

                    "behavior" -> {
                        val maxDelay = prefs.getInt("typing_max_ms", 130)
                        val pauseOn = prefs.getBoolean("reading_pause", true)
                        val healMode = prefs.getString("heal_mode", "متوازن") ?: "متوازن"
                        val gateOn = prefs.getBoolean("confirm_gate", true)
                        val c = card()
                        c.addView(TextView(context).apply {
                            text = "🧠 إعدادات السلوك البشري الطبيعي"
                            textSize = 12f
                            paint.isFakeBoldText = true
                            setTextColor(Color.parseColor("#C4B5FD"))
                            setPadding(0, 0, 0, 10)
                        })
                        val tvRange = TextView(context).apply {
                            text = "سرعة الكتابة البشرية المتغيرة: 45–${maxDelay}ms"
                            textSize = 11f
                            setTextColor(SoulyGlassUi.COLOR_CYAN)
                        }
                        c.addView(tvRange)
                        c.addView(SeekBar(context).apply {
                            max = 170
                            progress = (maxDelay - 30).coerceIn(0, 170)
                            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                                    val v = 30 + p
                                    tvRange.text = "سرعة الكتابة البشرية المتغيرة: 45–${v}ms"
                                    prefs.edit().putInt("typing_max_ms", v).apply()
                                }
                                override fun onStartTrackingTouch(sb: SeekBar?) {}
                                override fun onStopTrackingTouch(sb: SeekBar?) {}
                            })
                        })
                        val bPause = pill("وقفات قراءة وتمرير منحني: ${if (pauseOn) "ON" else "OFF"}", pauseOn) {
                            prefs.edit().putBoolean("reading_pause", !pauseOn).apply()
                            render()
                        }
                        bPause.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 10 }
                        c.addView(bPause)

                        val bHeal = pill("تسامح الإصلاح الذاتي (Self-Healing): $healMode", false, SoulyGlassUi.COLOR_AMBER) {
                            val opts = listOf("منخفض", "متوازن", "مرن")
                            val next = opts[(opts.indexOf(healMode) + 1) % opts.size]
                            prefs.edit().putString("heal_mode", next).apply()
                            render()
                        }
                        bHeal.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8 }
                        c.addView(bHeal)

                        val bGate = pill("🛡️ بوابة التأكيد الإلزامية للأفعال الحساسة: ${if (gateOn) "إلزامي" else "معطل"}", gateOn, Color.parseColor("#FDA4AF")) {
                            prefs.edit().putBoolean("confirm_gate", !gateOn).apply()
                            render()
                        }
                        bGate.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 12 }
                        c.addView(bGate)
                        contentArea.addView(c)
                    }
                }

                "logs" -> {
                    val etQ = EditText(context).apply {
                        setText(logSearch)
                        hint = "بحث في السجلات (موقع، إجراء، محدد)..."
                        setHintTextColor(Color.parseColor("#64748B"))
                        textSize = 11f
                        setTextColor(Color.WHITE)
                        setBackgroundResource(R.drawable.bg_omnibox_shell)
                        setPadding(18, 12, 18, 12)
                    }
                    contentArea.addView(etQ)

                    val chipScroll = HorizontalScrollView(context).apply {
                        isHorizontalScrollBarEnabled = false
                        setPadding(0, 12, 0, 12)
                    }
                    val chips = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    listOf(
                        "all" to "الكل",
                        "done" to "ناجح",
                        "healed" to "مُصلح ذاتياً",
                        "waiting" to "بانتظارك",
                        "error" to "متعثر"
                    ).forEach { (k, lbl) ->
                        val p = pill(lbl, logStatusFilter == k) {
                            logSearch = etQ.text.toString().trim()
                            logStatusFilter = k
                            render()
                        }
                        p.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = 8 }
                        chips.addView(p)
                    }
                    chipScroll.addView(chips)
                    contentArea.addView(chipScroll)

                    val expRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, 0, 0, 12)
                    }
                    val bJson = pill("تصدير JSON", false, SoulyGlassUi.COLOR_CYAN) {
                        val payload = SmartImporterAndLogs.exportFilteredLogsJson(context, etQ.text.toString().trim())
                        val f = SmartImporterAndLogs.writeExportFile("souly_logs", "json", payload)
                        Toast.makeText(context, "✓ تم التصدير: ${f.name}", Toast.LENGTH_SHORT).show()
                    }
                    bJson.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 8 }
                    val bCsv = pill("تصدير CSV", false, Color.parseColor("#6EE7B7")) {
                        val payload = SmartImporterAndLogs.exportFilteredLogsCsv(context, etQ.text.toString().trim())
                        val f = SmartImporterAndLogs.writeExportFile("souly_logs", "csv", payload)
                        Toast.makeText(context, "✓ تم التصدير: ${f.name}", Toast.LENGTH_SHORT).show()
                    }
                    bCsv.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    expRow.addView(bJson)
                    expRow.addView(bCsv)
                    contentArea.addView(expRow)

                    val c = card()
                    val previewJson = SmartImporterAndLogs.exportFilteredLogsJson(context, logSearch)
                    c.addView(TextView(context).apply {
                        text = previewJson.take(1200).ifBlank { "السجل فارغ" }
                        textSize = 10f
                        setTextColor(Color.parseColor("#CBD5E1"))
                        textDirection = View.TEXT_DIRECTION_LTR
                    })
                    contentArea.addView(c)
                }

                "import" -> {
                    val c = card()
                    c.addView(TextView(context).apply {
                        text = "📥 الاستيراد الذكي من المتصفحات"
                        textSize = 12f
                        paint.isFakeBoldText = true
                        setTextColor(SoulyGlassUi.COLOR_CYAN)
                        setPadding(0, 0, 0, 10)
                    })
                    val srcRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    listOf("Via", "Chrome", "التنزيلات").forEachIndexed { idx, src ->
                        val p = pill(src, importSource == src) {
                            importSource = src
                            render()
                        }
                        p.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (idx < 2) marginEnd = 8
                        }
                        srcRow.addView(p)
                    }
                    c.addView(srcRow)

                    val scanned = SmartImporterAndLogs.scanDownloadsPreview(context)
                    val totalBm = scanned.sumOf { it.bookmarksCount }
                    val totalHist = scanned.sumOf { it.historyCount }
                    val totalCk = scanned.sumOf { it.cookiesCount }
                    c.addView(TextView(context).apply {
                        text = "📊 معاينة قبل الدمج ($importSource — ${scanned.size} ملف): مفضلة $totalBm • سجل $totalHist • كوكيز $totalCk"
                        textSize = 10.5f
                        paint.isFakeBoldText = true
                        setTextColor(SoulyGlassUi.COLOR_AMBER)
                        setPadding(0, 14, 0, 8)
                    })

                    listOf(
                        "bookmarks" to "المفضلة (Bookmarks)",
                        "history" to "السجل (History)",
                        "cookies" to "الكوكيز (Cookies)"
                    ).forEach { (k, lbl) ->
                        c.addView(CheckBox(context).apply {
                            text = lbl
                            isChecked = importGroups[k] == true
                            setTextColor(Color.WHITE)
                            textSize = 11f
                            setOnCheckedChangeListener { _, checked -> importGroups[k] = checked }
                        })
                    }

                    val actRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, 12, 0, 0)
                    }
                    val btnMerge = TextView(context).apply {
                        text = "✓ اعتماد ودمج المحدد"
                        textSize = 11f
                        paint.isFakeBoldText = true
                        gravity = Gravity.CENTER
                        setTextColor(Color.parseColor("#070B14"))
                        setBackgroundResource(R.drawable.bg_accent_gradient)
                        setPadding(16, 14, 16, 14)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        setOnClickListener {
                            val first = scanned.firstOrNull()
                            if (first != null) {
                                SmartImporterAndLogs.applySelectiveImport(
                                    context = context,
                                    config = config,
                                    activeUrl = activeUrl,
                                    stats = first,
                                    mergeCookies = importGroups["cookies"] == true,
                                    mergeBookmarks = importGroups["bookmarks"] == true,
                                    mergeHistory = importGroups["history"] == true
                                )
                                lastImportDone = true
                                Toast.makeText(context, "✓ تم استيراد ودمج ${first.sourceLabel}", Toast.LENGTH_SHORT).show()
                                render()
                            } else {
                                Toast.makeText(context, "ضع ملف تصدير JSON/HTML/CSV في Downloads أولاً", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    actRow.addView(btnMerge)
                    if (lastImportDone) {
                        val btnUndo = pill("↩ تراجع", false, Color.parseColor("#FDA4AF")) {
                            SmartImporterAndLogs.undoLastMerge(context, config)
                            lastImportDone = false
                            Toast.makeText(context, "↩ تم التراجع عن آخر دفعة استيراد", Toast.LENGTH_SHORT).show()
                            render()
                        }
                        btnUndo.layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { marginStart = 8 }
                        actRow.addView(btnUndo)
                    }
                    c.addView(actRow)
                    contentArea.addView(c)

                    val driveCard = card()
                    driveCard.addView(TextView(context).apply {
                        text = "☁️ النسخ الاحتياطي على Google Drive"
                        textSize = 12f
                        paint.isFakeBoldText = true
                        setTextColor(Color.parseColor("#6EE7B7"))
                        setPadding(0, 0, 0, 8)
                    })
                    driveCard.addView(TextView(context).apply {
                        text = "نسخة احتياطية شاملة للكوكيز، المفضلة، السجل، وقوالب زَيْن في Download/SoulyNet_Backups (الذاكرة: ${if (SmartImporterAndLogs.isAppHeapWithinBudgetMb()) "ضمن 192MB ✓" else "مرتفعة"})." + " [نمط العرض: ${if (config.settingsViewMode == "cards") "كروت" else "قائمة"}]"
                        textSize = 10.5f
                        setTextColor(Color.parseColor("#CBD5E1"))
                    })
                    contentArea.addView(driveCard)
                }
            }
        }

        render()
        dialog.setContentView(root)
        val screenH = context.resources.displayMetrics.heightPixels
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (screenH * 0.90f).toInt())
        dialog.show()
        return dialog
    }
}
