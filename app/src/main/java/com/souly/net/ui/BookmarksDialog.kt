package com.souly.net.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.souly.net.core.SoulyBrowserStore

object BookmarksDialog {
    fun show(
        context: Context,
        currentTitle: String,
        currentUrl: String,
        onOpenUrl: (String) -> Unit,
        onChanged: () -> Unit
    ): Dialog {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setGravity(Gravity.CENTER)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = SoulyGlassUi.glassCardDrawable(
                fillColor = SoulyGlassUi.COLOR_SURFACE,
                borderColor = SoulyGlassUi.COLOR_AMBER,
                radiusPx = 24f,
                strokePx = 2
            )
            setPadding(18, 16, 18, 16)
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(context).apply {
            text = "★ إدارة المفضلة (Bookmarks)"
            textSize = 13.5f
            paint.isFakeBoldText = true
            setTextColor(SoulyGlassUi.COLOR_AMBER)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(SoulyGlassUi.makeGlassActionButton(context, "تصدير JSON", SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_CYAN) {
            val f = SoulyBrowserStore.exportBookmarksJsonFile(context)
            Toast.makeText(context, "✓ صُدّرت المفضلة: ${f.name}", Toast.LENGTH_SHORT).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, SoulyGlassUi.dp(context, 34)).apply { marginEnd = 6 }
        })
        header.addView(SoulyGlassUi.makeGlassActionButton(context, "✕", 0xFF1F1224.toInt(), SoulyGlassUi.COLOR_ROSE) {
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(SoulyGlassUi.dp(context, 34), SoulyGlassUi.dp(context, 34))
        })
        root.addView(header)

        val etSearch = EditText(context).apply {
            hint = "ابحث بالعنوان أو الرابط أو الوسم..."
            textSize = 11.5f
            setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
            setHintTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
            background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_CYAN, 12f, 1)
            setPadding(12, 8, 12, 8)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, SoulyGlassUi.dp(context, 38)).apply {
                topMargin = 8
                bottomMargin = 6
            }
        }
        root.addView(etSearch)

        var refreshListFn: (() -> Unit)? = null
        if (currentUrl.startsWith("http")) {
            root.addView(SoulyGlassUi.makeGlassActionButton(context, "+ حفظ الصفحة الحالية في المفضلة", 0xFF064E3B.toInt(), SoulyGlassUi.COLOR_EMERALD) {
                SoulyBrowserStore.updateBookmark(context, currentUrl, currentTitle, currentUrl, "عام")
                onChanged()
                refreshListFn?.invoke()
                Toast.makeText(context, "★ حُفظت الصفحة الحالية", Toast.LENGTH_SHORT).show()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, SoulyGlassUi.dp(context, 34)).apply { bottomMargin = 8 }
            })
        }

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val listBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listBox)
        root.addView(scroll)

        fun render() {
            listBox.removeAllViews()
            val q = etSearch.text.toString().trim().lowercase()
            val items = SoulyBrowserStore.getBookmarks(context).filter {
                q.isEmpty() || it.title.lowercase().contains(q) || it.url.lowercase().contains(q) || it.tag.lowercase().contains(q)
            }
            if (items.isEmpty()) {
                listBox.addView(TextView(context).apply {
                    text = "لا توجد روابط مطابقة في المفضلة."
                    textSize = 11.5f
                    setTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
                })
                return
            }
            items.forEach { bm ->
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_AMBER, 14f, 1)
                    setPadding(12, 10, 12, 10)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
                }
                card.addView(TextView(context).apply {
                    text = "★ ${bm.title}  [${bm.tag}]"
                    textSize = 11.5f
                    paint.isFakeBoldText = true
                    setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                    setOnClickListener {
                        onOpenUrl(bm.url)
                        dialog.dismiss()
                    }
                })
                card.addView(TextView(context).apply {
                    text = bm.url
                    textSize = 9.5f
                    textDirection = View.TEXT_DIRECTION_LTR
                    setTextColor(SoulyGlassUi.COLOR_CYAN)
                    setOnClickListener {
                        onOpenUrl(bm.url)
                        dialog.dismiss()
                    }
                })
                val actions = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 6 }
                }
                actions.addView(SoulyGlassUi.makeGlassActionButton(context, "فتح", SoulyGlassUi.COLOR_SURFACE, SoulyGlassUi.COLOR_CYAN) {
                    onOpenUrl(bm.url)
                    dialog.dismiss()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, SoulyGlassUi.dp(context, 30), 1f).apply { marginEnd = 4 }
                })
                actions.addView(SoulyGlassUi.makeGlassActionButton(context, "تعديل", SoulyGlassUi.COLOR_SURFACE, SoulyGlassUi.COLOR_AMBER) {
                    SoulyGlassUi.showGlassDialog(context, "تعديل المفضلة", bm.url, SoulyGlassUi.COLOR_AMBER) { editBox, dismissEdit ->
                        val etT = EditText(context).apply { setText(bm.title); setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY) }
                        val etU = EditText(context).apply { setText(bm.url); setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY) }
                        val etTag = EditText(context).apply { setText(bm.tag); setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY) }
                        editBox.addView(etT)
                        editBox.addView(etU)
                        editBox.addView(etTag)
                        editBox.addView(SoulyGlassUi.makeGlassActionButton(context, "حفظ التعديل", 0xFF064E3B.toInt(), SoulyGlassUi.COLOR_EMERALD) {
                            SoulyBrowserStore.updateBookmark(context, bm.url, etT.text.toString(), etU.text.toString(), etTag.text.toString())
                            onChanged()
                            dismissEdit()
                            render()
                        })
                    }
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, SoulyGlassUi.dp(context, 30), 1f).apply { marginEnd = 4 }
                })
                actions.addView(SoulyGlassUi.makeGlassActionButton(context, "حذف", 0xFF1F1224.toInt(), SoulyGlassUi.COLOR_ROSE) {
                    SoulyBrowserStore.deleteBookmark(context, bm.url)
                    onChanged()
                    render()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, SoulyGlassUi.dp(context, 30), 1f)
                })
                card.addView(actions)
                listBox.addView(card)
            }
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { render() }
            override fun afterTextChanged(s: Editable?) {}
        })

        refreshListFn = { render() }
        render()
        dialog.setContentView(root)
        val dm = context.resources.displayMetrics
        dialog.window?.setLayout((dm.widthPixels * 0.94f).toInt(), (dm.heightPixels * 0.80f).toInt())
        dialog.show()
        return dialog
    }
}
