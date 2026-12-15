package com.souly.net.zain

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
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
import com.souly.net.R
import com.souly.net.ui.SoulyGlassUi
import org.json.JSONArray
import org.json.JSONObject

/**
 * 3-height dark-glass drawer for Zain (زَيْن) Core V2.7:
 * Heights: compact / half / full
 * Tabs: المحادثة | الخطوات | المعاينة | البيانات
 * Executes live <zain_action> browser commands via ZainBrowserController.
 */
object ZainDrawerDialog {

    private enum class ZainTab(val labelAr: String) {
        CHAT("المحادثة"),
        STEPS("الخطوات"),
        PREVIEW("المعاينة"),
        DATA("البيانات")
    }

    private val MD_LINK_REGEX = Regex("\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)")
    private val RAW_URL_REGEX = Regex("(?<!\\()https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+")
    private val BOLD_REGEX = Regex("\\*\\*(.+?)\\*\\*")

    private fun formatMarkdownClickable(
        raw: String,
        onOpenUrl: (String) -> Unit
    ): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        var cursor = 0
        MD_LINK_REGEX.findAll(raw).forEach { m ->
            sb.append(raw.substring(cursor, m.range.first))
            val label = m.groupValues[1]
            val url = m.groupValues[2]
            val start = sb.length
            sb.append(label)
            val end = sb.length
            sb.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) { onOpenUrl(url) }
            }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(ForegroundColorSpan(SoulyGlassUi.COLOR_CYAN), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            cursor = m.range.last + 1
        }
        sb.append(raw.substring(cursor))

        // Style **bold** spans cleanly and strip literal ** markers
        val boldMatches = BOLD_REGEX.findAll(sb.toString()).toList().reversed()
        boldMatches.forEach { m ->
            val inner = m.groupValues[1]
            sb.replace(m.range.first, m.range.last + 1, inner)
            sb.setSpan(StyleSpan(Typeface.BOLD), m.range.first, m.range.first + inner.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        // Make any bare URLs clickable as well
        val currentText = sb.toString()
        RAW_URL_REGEX.findAll(currentText).forEach { m ->
            val url = m.value
            val existing = sb.getSpans(m.range.first, m.range.last + 1, ClickableSpan::class.java)
            if (existing.isEmpty()) {
                sb.setSpan(object : ClickableSpan() {
                    override fun onClick(widget: View) { onOpenUrl(url) }
                }, m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(ForegroundColorSpan(SoulyGlassUi.COLOR_CYAN), m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return sb
    }

    fun show(
        context: Context,
        activePageUrl: String,
        controller: ZainBrowserController? = null,
        initialPrompt: String? = null
    ): Dialog {
        val client = ZainAiClient(context)
        val threads = client.loadThreads()
        var currentThreadIdx = 0
        var activeHeight = ZainDrawerHeight.HALF
        var activeTab = ZainTab.CHAT
        var settingsExpanded = false
        val executedSteps = mutableListOf<ZainToolAction>()
        var lastExtractedData = JSONObject()
        var lastDomPreview = "افتح صفحة أو اطلب من زَيْن فحص الصفحة لعرض المعاينة الحية."

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setGravity(Gravity.BOTTOM)

        val minTouch = SoulyGlassUi.dp(context, 38)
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
            setPadding(18, 14, 18, 16)
        }

        fun applyDrawerHeight() {
            val targetH = (screenHeight * activeHeight.heightFraction).toInt()
            dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, targetH)
        }

        // Top Header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = "🤖 المساعد الذكي «زَيْن» • V2.7"
            textSize = 13f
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
            textSize = 14f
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
            textSize = 13f
            gravity = Gravity.CENTER
            minWidth = minTouch
            minHeight = minTouch
            setTextColor(SoulyGlassUi.COLOR_ROSE)
            background = SoulyGlassUi.glassPillDrawable(0xFF1F1224.toInt(), SoulyGlassUi.COLOR_ROSE, 12f, 1)
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(btnClose)
        root.addView(header)

        // Multi-chat thread bar + run mode row
        val threadBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 6, 0, 4)
        }
        root.addView(threadBar)

        val modeBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 2, 0, 6)
        }
        root.addView(modeBar)

        // 4 Tabs Row: المحادثة | الخطوات | المعاينة | البيانات
        val tabBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                minTouch
            ).apply { bottomMargin = 6 }
        }
        root.addView(tabBar)

        // Collapsible AI Provider & Get Models Settings Box (high-contrast dark spinner)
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
            textSize = 11f
        }
        val etApiKey = EditText(context).apply {
            hint = "API Key (Gemini / OpenAI / مخصص)"
            setText(client.apiKey)
            setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
            setHintTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
            textSize = 11f
        }
        val modelSpinner = Spinner(context).apply {
            minimumHeight = minTouch
            setPopupBackgroundDrawable(ColorDrawable(Color.parseColor("#0C1426")))
        }
        fun refreshSpinner(items: List<String>) {
            val data = if (items.isEmpty()) listOf(client.selectedModel) else items
            val adapter = ArrayAdapter(context, R.layout.item_glass_spinner, data)
            adapter.setDropDownViewResource(R.layout.item_glass_spinner_dropdown)
            modelSpinner.adapter = adapter
            val selIdx = data.indexOf(client.selectedModel).coerceAtLeast(0)
            modelSpinner.setSelection(selIdx)
        }
        refreshSpinner(client.cachedModels)

        val providerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        ZainProvider.values().forEachIndexed { idx, prov ->
            val pBtn = SoulyGlassUi.makeGlassActionButton(
                context,
                prov.label,
                SoulyGlassUi.COLOR_SURFACE,
                SoulyGlassUi.COLOR_CYAN
            ) {
                client.provider = prov
                etBaseUrl.setText(prov.defaultBaseUrl)
            }
            pBtn.layoutParams = LinearLayout.LayoutParams(0, minTouch, 1f).apply {
                if (idx < ZainProvider.values().lastIndex) marginEnd = 4
            }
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
            "Get Models ↻",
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

        // Scrollable Body with generous bottom padding so the last line never clips
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            clipToPadding = false
            setPadding(0, 0, 0, 24)
        }
        val contentBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4, 6, 4, 22)
        }
        scroll.addView(contentBox)
        root.addView(scroll)

        fun openUrlInsideBrowser(url: String) {
            if (controller != null) {
                controller.executeTool("open_url", JSONObject().put("url", url)) { ok, res ->
                    Toast.makeText(context, if (ok) "✓ فُتح الرابط داخل المتصفح" else res, Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(context, url, Toast.LENGTH_SHORT).show()
            }
        }

        fun renderThreadsAndContent() {
            threadBar.removeAllViews()
            threads.forEachIndexed { idx, th ->
                val selected = idx == currentThreadIdx
                val chip = TextView(context).apply {
                    text = th.title.take(14)
                    textSize = 10f
                    gravity = Gravity.CENTER
                    setTextColor(if (selected) SoulyGlassUi.COLOR_BASE else SoulyGlassUi.COLOR_TEXT_PRIMARY)
                    background = SoulyGlassUi.glassPillDrawable(
                        if (selected) SoulyGlassUi.COLOR_CYAN else SoulyGlassUi.COLOR_ELEVATED,
                        SoulyGlassUi.COLOR_CYAN,
                        14f,
                        1
                    )
                    setPadding(12, 5, 12, 5)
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
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(SoulyGlassUi.COLOR_EMERALD)
                background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_EMERALD, 14f, 1)
                setPadding(12, 5, 12, 5)
                setOnClickListener {
                    val nextNum = threads.size + 1
                    threads.add(ZainThread(id = "thread_$nextNum", title = "جلسة #$nextNum"))
                    currentThreadIdx = threads.lastIndex
                    client.saveThreads(threads)
                    renderThreadsAndContent()
                }
            }
            threadBar.addView(addBtn)

            modeBar.removeAllViews()
            ZainRunMode.values().forEachIndexed { i, mode ->
                val selected = mode == client.runMode
                val mChip = TextView(context).apply {
                    text = mode.labelAr
                    textSize = 9.5f
                    gravity = Gravity.CENTER
                    setTextColor(if (selected) SoulyGlassUi.COLOR_CYAN else SoulyGlassUi.COLOR_TEXT_SECONDARY)
                    background = SoulyGlassUi.glassPillDrawable(
                        if (selected) 0xFF12263F.toInt() else SoulyGlassUi.COLOR_BASE,
                        if (selected) SoulyGlassUi.COLOR_CYAN else 0xFF334155.toInt(),
                        12f,
                        1
                    )
                    setPadding(8, 4, 8, 4)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (i < ZainRunMode.values().lastIndex) marginEnd = 4
                    }
                    setOnClickListener {
                        client.runMode = mode
                        renderThreadsAndContent()
                    }
                }
                modeBar.addView(mChip)
            }

            tabBar.removeAllViews()
            ZainTab.values().forEachIndexed { i, tab ->
                val active = tab == activeTab
                val label = if (tab == ZainTab.STEPS && executedSteps.isNotEmpty()) {
                    "الخطوات (${executedSteps.size})"
                } else {
                    tab.labelAr
                }
                val tv = TextView(context).apply {
                    text = label
                    textSize = 11f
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
                            text = "نواة زَيْن متصلة بالمتصفح (${client.selectedModel}). اطلب فتح تبويب أو موقع أو النقر أو استخراج البيانات."
                            textSize = 11.5f
                            setTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
                        })
                    } else {
                        thread.messages.forEach { msg ->
                            val isUser = msg.role == "user"
                            val bubble = TextView(context).apply {
                                val prefix = if (isUser) "أنت: " else "زَيْن: "
                                text = formatMarkdownClickable(prefix + msg.content, ::openUrlInsideBrowser)
                                movementMethod = LinkMovementMethod.getInstance()
                                highlightColor = Color.TRANSPARENT
                                textSize = 12f
                                textDirection = View.TEXT_DIRECTION_ANY_RTL
                                setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                                background = SoulyGlassUi.glassPillDrawable(
                                    if (isUser) 0xFF162440.toInt() else SoulyGlassUi.COLOR_ELEVATED,
                                    if (isUser) SoulyGlassUi.COLOR_CYAN else SoulyGlassUi.COLOR_VIOLET,
                                    16f,
                                    1
                                )
                                setPadding(16, 12, 16, 14)
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT
                                ).apply { bottomMargin = 8 }
                            }
                            contentBox.addView(bubble)
                        }
                        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
                    }
                }
                ZainTab.STEPS -> {
                    if (executedSteps.isEmpty()) {
                        contentBox.addView(TextView(context).apply {
                            text = "لا توجد خطوات منفذة بعد. أرسل أمراً مثل «افتح تبويب جديد وافتح فيسبوك» لترى كل خطوة هنا."
                            textSize = 11.5f
                            setTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
                        })
                    } else {
                        executedSteps.forEachIndexed { idx, step ->
                            val card = LinearLayout(context).apply {
                                orientation = LinearLayout.VERTICAL
                                background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_CYAN, 12f, 1)
                                setPadding(12, 8, 12, 8)
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT
                                ).apply { bottomMargin = 6 }
                            }
                            card.addView(TextView(context).apply {
                                val icon = when (step.status) {
                                    "ok" -> "✓"
                                    "error" -> "✕"
                                    else -> "⏳"
                                }
                                text = "$icon ${idx + 1}. ${step.tool} ${step.args}"
                                textSize = 11f
                                textDirection = View.TEXT_DIRECTION_LTR
                                setTextColor(if (step.status == "ok") SoulyGlassUi.COLOR_EMERALD else SoulyGlassUi.COLOR_AMBER)
                            })
                            if (step.resultSummary.isNotBlank()) {
                                card.addView(TextView(context).apply {
                                    text = step.resultSummary
                                    textSize = 10f
                                    setTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
                                })
                            }
                            contentBox.addView(card)
                        }
                        contentBox.addView(
                            SoulyGlassUi.makeGlassActionButton(
                                context,
                                "💾 حفظ كقالب إجراء ذكي (TwTe)",
                                0xFF064E3B.toInt(),
                                SoulyGlassUi.COLOR_EMERALD
                            ) {
                                val domain = runCatching { Uri.parse(controller?.getActiveUrl() ?: activePageUrl).host }.getOrNull().orEmpty()
                                controller?.saveAsActionTemplate("قالب زَيْن (${executedSteps.size} خطوات)", domain.ifBlank { "general" }, executedSteps.toList())
                                Toast.makeText(context, "✓ حُفظ القالب في مكتبة الإجراءات الذكية", Toast.LENGTH_SHORT).show()
                            }.apply {
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    minTouch
                                ).apply { topMargin = 6 }
                            }
                        )
                    }
                }
                ZainTab.PREVIEW -> {
                    contentBox.addView(TextView(context).apply {
                        text = "الرابط النشط: ${controller?.getActiveUrl() ?: activePageUrl}\nالعنوان: ${controller?.getActiveTitle().orEmpty()}\n\n$lastDomPreview"
                        textSize = 11.5f
                        textDirection = View.TEXT_DIRECTION_ANY_RTL
                        setTextColor(SoulyGlassUi.COLOR_CYAN)
                    })
                    contentBox.addView(
                        SoulyGlassUi.makeGlassActionButton(context, "↻ قراءة معاينة الصفحة الحالية") {
                            controller?.executeTool("extract_dom", JSONObject().put("mode", "summary")) { _, res ->
                                lastDomPreview = res
                                renderThreadsAndContent()
                            }
                        }.apply {
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                minTouch
                            ).apply { topMargin = 8 }
                        }
                    )
                }
                ZainTab.DATA -> {
                    val dataJson = JSONObject().apply {
                        put("provider", client.provider.name)
                        put("model", client.selectedModel)
                        put("run_mode", client.runMode.name)
                        put("active_page_url", controller?.getActiveUrl() ?: activePageUrl)
                        put("executed_steps", executedSteps.size)
                        put("extracted", lastExtractedData)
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
            hint = "اطلب من زَيْن فتح موقع أو تبويب أو تنفيذ إجراء..."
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
        var loopCancelled = false
        val btnStopLoop = SoulyGlassUi.makeGlassActionButton(
            context,
            "⏹",
            0xFF1F1224.toInt(),
            SoulyGlassUi.COLOR_ROSE
        ) {
            loopCancelled = true
            Toast.makeText(context, "تم إيقاف تسلسل خطوات زَيْن", Toast.LENGTH_SHORT).show()
        }.apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(minTouch, minTouch).apply { marginEnd = 4 }
        }

        fun runAgentStep(thread: ZainThread, stepNum: Int, maxSteps: Int) {
            if (loopCancelled || com.souly.net.ui.SoulyProgressController.zainPauseRequested || stepNum > maxSteps) {
                btnStopLoop.visibility = View.GONE
                com.souly.net.ui.SoulyProgressController.onZainStep(null, 0, 0)
                return
            }
            btnStopLoop.visibility = View.VISIBLE
            com.souly.net.ui.SoulyProgressController.onZainStep(null, stepNum, maxSteps)
            client.sendChat(
                history = thread.messages,
                activeUrl = controller?.getActiveUrl() ?: activePageUrl,
                activeTitle = controller?.getActiveTitle().orEmpty(),
                tabsSummary = controller?.getTabsSummary().orEmpty()
            ) { ok, rawReply ->
                if (!ok) {
                    btnStopLoop.visibility = View.GONE
                    com.souly.net.ui.SoulyProgressController.onZainStep(null, 0, 0)
                    thread.messages.add(ZainMessage("assistant", "⚠ $rawReply"))
                    client.saveThreads(threads)
                    renderThreadsAndContent()
                    return@sendChat
                }
                val (cleanReply, actions) = ZainAiClient.parseToolActions(rawReply)
                val needsHuman = listOf("captcha", "تحقق بشري", "كابتشا", "تسجيل الدخول", "تدخل المستخدم", "otp")
                    .any { cleanReply.lowercase().contains(it) }
                if (actions.isEmpty() || controller == null || needsHuman) {
                    btnStopLoop.visibility = View.GONE
                    com.souly.net.ui.SoulyProgressController.onZainStep(null, 0, 0)
                    if (client.runMode == ZainRunMode.WATCH_LEARN && executedSteps.isNotEmpty() && controller != null) {
                        val domain = runCatching { android.net.Uri.parse(controller.getActiveUrl()).host }.getOrNull() ?: "general"
                        controller.saveAsActionTemplate("تعلّم زَيْن (${executedSteps.size})", domain, executedSteps.toList())
                    }
                    thread.messages.add(ZainMessage("assistant", cleanReply.ifBlank { "اكتملت المهمة." }))
                    client.saveThreads(threads)
                    renderThreadsAndContent()
                    if (needsHuman && actions.isNotEmpty()) {
                        Toast.makeText(context, "⏸ توقف زَيْن: مطلوب تدخل المستخدم / CAPTCHA", Toast.LENGTH_SHORT).show()
                    }
                    return@sendChat
                }
                val results = mutableListOf<String>()
                fun execIndex(i: Int) {
                    if (loopCancelled) {
                        btnStopLoop.visibility = View.GONE
                        com.souly.net.ui.SoulyProgressController.onZainStep(null, 0, 0)
                        return
                    }
                    if (i >= actions.size) {
                        val summary = listOfNotNull(
                            cleanReply.takeIf { it.isNotBlank() },
                            results.joinToString("\n")
                        ).joinToString("\n")
                        thread.messages.add(ZainMessage("assistant", summary))
                        client.saveThreads(threads)
                        renderThreadsAndContent()
                        if (client.runMode != ZainRunMode.INTERACTIVE && stepNum < maxSteps) {
                            val titleNow = controller.getActiveTitle()
                            val urlNow = controller.getActiveUrl()
                            thread.messages.add(
                                ZainMessage(
                                    "user",
                                    "[تقرير تنفيذ تلقائي للخطوة $stepNum/$maxSteps]: ${results.joinToString(" | ")} — العنوان: $titleNow | الرابط الحالي: $urlNow. أكمل الخطوة التالية فوراً أو أعلن الانتهاء بدون <zain_action>."
                                )
                            )
                            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                                runAgentStep(thread, stepNum + 1, maxSteps)
                            }, 750L)
                        } else {
                            btnStopLoop.visibility = View.GONE
                            com.souly.net.ui.SoulyProgressController.onZainStep(null, 0, 0)
                        }
                        return
                    }
                    val act = actions[i]
                    executedSteps.add(act)
                    controller.executeTool(act.tool, act.args) { ok, res ->
                        act.status = if (ok) "ok" else "error"
                        act.resultSummary = res
                        if (act.tool == "extract_dom") {
                            lastDomPreview = res
                            lastExtractedData.put("dom_snapshot", res)
                        }
                        results.add("${if (ok) "✓" else "✕"} ${act.tool}: ${res.take(180)}")
                        execIndex(i + 1)
                    }
                }
                execIndex(0)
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
            loopCancelled = false
            val thread = threads[currentThreadIdx]
            thread.messages.add(ZainMessage("user", txt))
            etPrompt.setText("")
            client.saveThreads(threads)
            activeTab = ZainTab.CHAT
            renderThreadsAndContent()
            runAgentStep(thread, 1, 8)
        }
        composerRow.addView(btnStopLoop)
        composerRow.addView(etPrompt)
        composerRow.addView(btnSend)
        root.addView(composerRow)

        renderThreadsAndContent()
        dialog.setContentView(root)
        applyDrawerHeight()
        dialog.show()
        if (!initialPrompt.isNullOrBlank()) {
            loopCancelled = false
            com.souly.net.ui.SoulyProgressController.zainPauseRequested = false
            val t = threads[currentThreadIdx]
            t.messages.add(ZainMessage("user", initialPrompt.trim()))
            client.saveThreads(threads)
            activeTab = ZainTab.CHAT
            renderThreadsAndContent()
            runAgentStep(t, 1, 8)
        }
        return dialog
    }
}
