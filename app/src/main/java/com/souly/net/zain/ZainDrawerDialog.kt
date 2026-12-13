package com.souly.net.zain

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.souly.net.ui.SoulyGlassUi
import org.json.JSONArray
import org.json.JSONObject

/**
 * 3-height dark-glass drawer for Zain (زَيْن) Core:
 * Heights: compact / half / full
 * Tabs: المحادثة | الخطوات | المعاينة | البيانات
 * Includes multi-chat switcher and OpenAI/Gemini settings with live Get Models dropdown.
 */
object ZainDrawerDialog {

    private enum class ZainTab(val labelAr: String) {
        CHAT("المحادثة"),
        STEPS("الخطوات"),
        PREVIEW("المعاينة"),
        DATA("البيانات")
    }

    fun show(context: Context, activePageUrl: String): Dialog {
        val client = ZainAiClient(context)
        val threads = client.loadThreads()
        var currentThreadIdx = 0
        var activeHeight = ZainDrawerHeight.HALF
        var activeTab = ZainTab.CHAT
        var settingsExpanded = false

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setGravity(Gravity.BOTTOM)

        val minTouch = SoulyGlassUi.dp(context, SoulyGlassUi.MIN_TOUCH_DP)
        val screenHeight = context.resources.displayMetrics.heightPixels

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = SoulyGlassUi.glassCardDrawable(
                fillColor = SoulyGlassUi.COLOR_SURFACE,
                borderColor = SoulyGlassUi.COLOR_CYAN,
                radiusPx = 28f,
                strokePx = 2
            )
            setPadding(20, 16, 20, 16)
        }

        fun applyDrawerHeight() {
            val targetH = (screenHeight * activeHeight.heightFraction).toInt()
            dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, targetH)
        }

        // Top Header: Title + 3-state height pills + Settings + Close
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = "🤖 المساعد الذكي «زَيْن» • V2.6"
            textSize = 14f
            paint.isFakeBoldText = true
            setTextColor(SoulyGlassUi.COLOR_CYAN)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(title)

        ZainDrawerHeight.values().forEach { h ->
            val pill = TextView(context).apply {
                text = h.labelAr
                textSize = 10f
                minHeight = minTouch
                gravity = Gravity.CENTER
                setPadding(12, 4, 12, 4)
                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_VIOLET, 12f, 1)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    minTouch
                ).apply { marginEnd = 4 }
                setOnClickListener {
                    activeHeight = h
                    applyDrawerHeight()
                }
            }
            header.addView(pill)
        }

        val btnSettings = TextView(context).apply {
            text = "⚙"
            textSize = 15f
            gravity = Gravity.CENTER
            minWidth = minTouch
            minHeight = minTouch
            setTextColor(SoulyGlassUi.COLOR_AMBER)
            background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_AMBER, 12f, 1)
            layoutParams = LinearLayout.LayoutParams(minTouch, minTouch).apply { marginEnd = 4 }
        }
        header.addView(btnSettings)

        val btnClose = TextView(context).apply {
            text = "✕"
            textSize = 14f
            gravity = Gravity.CENTER
            minWidth = minTouch
            minHeight = minTouch
            setTextColor(SoulyGlassUi.COLOR_ROSE)
            background = SoulyGlassUi.glassPillDrawable(0xFF1F1224.toInt(), SoulyGlassUi.COLOR_ROSE, 12f, 1)
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(btnClose)
        root.addView(header)

        // Multi-chat thread bar
        val threadBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 6, 0, 6)
        }
        root.addView(threadBar)

        // 4 Tabs Row: المحادثة | الخطوات | المعاينة | البيانات
        val tabBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                minTouch
            ).apply { bottomMargin = 6 }
        }
        root.addView(tabBar)

        // Collapsible AI Provider & Get Models Settings Box
        val settingsPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_VIOLET, 16f, 1)
            setPadding(14, 12, 14, 12)
            visibility = View.GONE
        }
        val etBaseUrl = EditText(context).apply {
            hint = "Base URL"
            setText(client.baseUrl)
            setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
            setHintTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
            textSize = 11.5f
        }
        val etApiKey = EditText(context).apply {
            hint = "API Key (Gemini أو OpenAI)"
            setText(client.apiKey)
            setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
            setHintTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
            textSize = 11.5f
        }
        val modelSpinner = Spinner(context).apply {
            minimumHeight = minTouch
        }
        fun refreshSpinner(items: List<String>) {
            val data = if (items.isEmpty()) listOf(client.selectedModel) else items
            val adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, data)
            modelSpinner.adapter = adapter
            val selIdx = data.indexOf(client.selectedModel).coerceAtLeast(0)
            modelSpinner.setSelection(selIdx)
        }
        refreshSpinner(client.cachedModels)

        val providerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        ZainProvider.values().forEach { prov ->
            val pBtn = SoulyGlassUi.makeGlassActionButton(
                context,
                prov.label,
                SoulyGlassUi.COLOR_SURFACE,
                SoulyGlassUi.COLOR_CYAN
            ) {
                client.provider = prov
                etBaseUrl.setText(prov.defaultBaseUrl)
            }
            pBtn.layoutParams = LinearLayout.LayoutParams(0, minTouch, 1f).apply { marginEnd = 6 }
            providerRow.addView(pBtn)
        }

        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 6 }
        }
        val btnGetModels = SoulyGlassUi.makeGlassActionButton(
            context,
            "Get Models",
            SoulyGlassUi.COLOR_SURFACE,
            SoulyGlassUi.COLOR_CYAN
        ) {
            client.baseUrl = etBaseUrl.text.toString()
            client.apiKey = etApiKey.text.toString()
            client.fetchModels { ok, models, msg ->
                if (ok) refreshSpinner(models)
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
        btnGetModels.layoutParams = LinearLayout.LayoutParams(0, minTouch, 1f).apply { marginEnd = 6 }

        val btnSaveSettings = SoulyGlassUi.makeGlassActionButton(
            context,
            "حفظ",
            0xFF064E3B.toInt(),
            SoulyGlassUi.COLOR_EMERALD
        ) {
            client.baseUrl = etBaseUrl.text.toString()
            client.apiKey = etApiKey.text.toString()
            val picked = modelSpinner.selectedItem?.toString().orEmpty()
            if (picked.isNotBlank()) client.selectedModel = picked
            settingsExpanded = false
            SoulyGlassUi.animateVisibilityFast(settingsPanel, false)
            Toast.makeText(context, "✓ حُفظت إعدادات زَيْن (${client.selectedModel})", Toast.LENGTH_SHORT).show()
        }
        btnSaveSettings.layoutParams = LinearLayout.LayoutParams(0, minTouch, 1f)
        actionRow.addView(btnGetModels)
        actionRow.addView(btnSaveSettings)

        settingsPanel.addView(providerRow)
        settingsPanel.addView(etBaseUrl)
        settingsPanel.addView(etApiKey)
        settingsPanel.addView(modelSpinner)
        settingsPanel.addView(actionRow)
        root.addView(settingsPanel)

        btnSettings.setOnClickListener {
            settingsExpanded = !settingsExpanded
            SoulyGlassUi.animateVisibilityFast(settingsPanel, settingsExpanded)
        }

        // Scrollable Body for active tab
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val contentBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4, 8, 4, 8)
        }
        scroll.addView(contentBox)
        root.addView(scroll)

        fun renderThreadsAndContent() {
            threadBar.removeAllViews()
            threads.forEachIndexed { idx, th ->
                val selected = idx == currentThreadIdx
                val chip = TextView(context).apply {
                    text = th.title.take(14)
                    textSize = 10.5f
                    gravity = Gravity.CENTER
                    setTextColor(if (selected) SoulyGlassUi.COLOR_BASE else SoulyGlassUi.COLOR_TEXT_PRIMARY)
                    background = SoulyGlassUi.glassPillDrawable(
                        if (selected) SoulyGlassUi.COLOR_CYAN else SoulyGlassUi.COLOR_ELEVATED,
                        SoulyGlassUi.COLOR_CYAN,
                        14f,
                        1
                    )
                    setPadding(14, 6, 14, 6)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = 6 }
                    setOnClickListener {
                        currentThreadIdx = idx
                        renderThreadsAndContent()
                    }
                }
                threadBar.addView(chip)
            }
            val addBtn = TextView(context).apply {
                text = "+ محادثة"
                textSize = 10.5f
                gravity = Gravity.CENTER
                setTextColor(SoulyGlassUi.COLOR_EMERALD)
                background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_EMERALD, 14f, 1)
                setPadding(14, 6, 14, 6)
                setOnClickListener {
                    val nextNum = threads.size + 1
                    threads.add(ZainThread(id = "thread_$nextNum", title = "جلسة #$nextNum"))
                    currentThreadIdx = threads.lastIndex
                    client.saveThreads(threads)
                    renderThreadsAndContent()
                }
            }
            threadBar.addView(addBtn)

            tabBar.removeAllViews()
            ZainTab.values().forEachIndexed { i, tab ->
                val active = tab == activeTab
                val tv = TextView(context).apply {
                    text = tab.labelAr
                    textSize = 11.5f
                    minHeight = minTouch
                    gravity = Gravity.CENTER
                    paint.isFakeBoldText = active
                    setTextColor(if (active) SoulyGlassUi.COLOR_BASE else SoulyGlassUi.COLOR_TEXT_PRIMARY)
                    background = SoulyGlassUi.glassPillDrawable(
                        if (active) SoulyGlassUi.COLOR_VIOLET else SoulyGlassUi.COLOR_ELEVATED,
                        SoulyGlassUi.COLOR_VIOLET,
                        14f,
                        1
                    )
                    layoutParams = LinearLayout.LayoutParams(0, minTouch, 1f).apply {
                        if (i < ZainTab.values().lastIndex) marginEnd = 4
                    }
                    setOnClickListener {
                        activeTab = tab
                        renderThreadsAndContent()
                    }
                }
                tabBar.addView(tv)
            }

            contentBox.removeAllViews()
            val thread = threads[currentThreadIdx]
            when (activeTab) {
                ZainTab.CHAT -> {
                    if (thread.messages.isEmpty()) {
                        contentBox.addView(TextView(context).apply {
                            text = "نواة زَيْن جاهزة (${client.selectedModel}). اكتب رسالتك بالأسفل أو افتح ⚙ لجلب الموديلات."
                            textSize = 12f
                            setTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
                        })
                    } else {
                        thread.messages.forEach { msg ->
                            val isUser = msg.role == "user"
                            val bubble = TextView(context).apply {
                                text = (if (isUser) "أنت: " else "زَيْن: ") + msg.content
                                textSize = 12.5f
                                textDirection = View.TEXT_DIRECTION_ANY_RTL
                                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                                background = SoulyGlassUi.glassPillDrawable(
                                    if (isUser) 0xFF162440.toInt() else SoulyGlassUi.COLOR_ELEVATED,
                                    if (isUser) SoulyGlassUi.COLOR_CYAN else SoulyGlassUi.COLOR_VIOLET,
                                    16f,
                                    1
                                )
                                setPadding(16, 12, 16, 12)
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT
                                ).apply { bottomMargin = 8 }
                            }
                            contentBox.addView(bubble)
                        }
                    }
                }
                ZainTab.STEPS -> {
                    val lastReply = thread.messages.lastOrNull { it.role == "assistant" }?.content.orEmpty()
                    val lines = lastReply.lines().map { it.trim() }.filter { it.isNotEmpty() }
                    val display = if (lines.isEmpty()) {
                        "لا توجد خطوات مستخرجة بعد. أرسل طلباً في تبويب المحادثة لعرض الخطوات المنظمة هنا."
                    } else {
                        lines.mapIndexed { idx, line -> "${idx + 1}. $line" }.joinToString("\n")
                    }
                    contentBox.addView(TextView(context).apply {
                        text = display
                        textSize = 12f
                        setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                    })
                }
                ZainTab.PREVIEW -> {
                    val lastReply = thread.messages.lastOrNull { it.role == "assistant" }?.content
                        ?: "لا توجد معاينة نشطة حالياً."
                    contentBox.addView(TextView(context).apply {
                        text = lastReply
                        textSize = 12f
                        textDirection = View.TEXT_DIRECTION_ANY_RTL
                        setTextColor(SoulyGlassUi.COLOR_CYAN)
                    })
                }
                ZainTab.DATA -> {
                    val dataJson = JSONObject().apply {
                        put("provider", client.provider.name)
                        put("model", client.selectedModel)
                        put("active_page_url", activePageUrl)
                        put("thread_id", thread.id)
                        put("messages_count", thread.messages.size)
                        put("models_cached", JSONArray(client.cachedModels))
                    }.toString(2)
                    contentBox.addView(TextView(context).apply {
                        text = dataJson
                        textSize = 11f
                        textDirection = View.TEXT_DIRECTION_LTR
                        setTextColor(SoulyGlassUi.COLOR_EMERALD)
                    })
                    contentBox.addView(
                        SoulyGlassUi.makeGlassActionButton(context, "نسخ JSON البيانات") {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("ZainData", dataJson))
                            Toast.makeText(context, "✓ نُسخ JSON", Toast.LENGTH_SHORT).show()
                        }.apply {
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                minTouch
                            ).apply { topMargin = 8 }
                        }
                    )
                }
            }
        }

        // Bottom composer row
        val composerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 6, 0, 0)
        }
        val etPrompt = EditText(context).apply {
            hint = "اسأل زَيْن..."
            minHeight = minTouch
            maxLines = 3
            setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
            setHintTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
            background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_CYAN, 14f, 1)
            setPadding(14, 8, 14, 8)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 6
            }
        }
        val btnSend = SoulyGlassUi.makeGlassActionButton(
            context,
            "إرسال ✦",
            SoulyGlassUi.COLOR_EMERALD,
            SoulyGlassUi.COLOR_EMERALD,
            SoulyGlassUi.COLOR_BASE
        ) {
            val txt = etPrompt.text.toString().trim()
            if (txt.isEmpty()) return@makeGlassActionButton
            val thread = threads[currentThreadIdx]
            thread.messages.add(ZainMessage("user", txt))
            etPrompt.setText("")
            client.saveThreads(threads)
            activeTab = ZainTab.CHAT
            renderThreadsAndContent()
            client.sendChat(thread.messages) { _, reply ->
                thread.messages.add(ZainMessage("assistant", reply))
                client.saveThreads(threads)
                renderThreadsAndContent()
            }
        }
        composerRow.addView(etPrompt)
        composerRow.addView(btnSend)
        root.addView(composerRow)

        renderThreadsAndContent()
        dialog.setContentView(root)
        applyDrawerHeight()
        dialog.show()
        return dialog
    }
}
