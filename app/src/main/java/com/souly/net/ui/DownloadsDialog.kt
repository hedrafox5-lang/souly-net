package com.souly.net.ui

import android.app.Dialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.webkit.MimeTypeMap
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.souly.net.core.SoulyBrowserStore
import java.io.File

object DownloadsDialog {
    fun show(context: Context, onRetryUrl: (String) -> Unit): Dialog {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setGravity(Gravity.CENTER)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = SoulyGlassUi.glassCardDrawable(
                fillColor = SoulyGlassUi.COLOR_SURFACE,
                borderColor = SoulyGlassUi.COLOR_CYAN,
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
            text = "⬇ مدير التحميلات المستقل"
            textSize = 13.5f
            paint.isFakeBoldText = true
            setTextColor(SoulyGlassUi.COLOR_CYAN)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(SoulyGlassUi.makeGlassActionButton(context, "تنزيلات النظام", SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_EMERALD) {
            runCatching {
                context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure {
                Toast.makeText(context, "افتح مجلد Download من مدير الملفات", Toast.LENGTH_SHORT).show()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, SoulyGlassUi.dp(context, 34)).apply { marginEnd = 6 }
        })
        header.addView(SoulyGlassUi.makeGlassActionButton(context, "✕", 0xFF1F1224.toInt(), SoulyGlassUi.COLOR_ROSE) {
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(SoulyGlassUi.dp(context, 34), SoulyGlassUi.dp(context, 34))
        })
        root.addView(header)

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = 10 }
        }
        val listBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listBox)
        root.addView(scroll)

        fun render() {
            listBox.removeAllViews()
            val items = SoulyBrowserStore.getDownloads(context)
            if (items.isEmpty()) {
                listBox.addView(TextView(context).apply {
                    text = "لا توجد تحميلات مسجّلة بعد. أي ملف http/https أو blob/data سيظهر هنا."
                    textSize = 11.5f
                    setTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
                })
                return
            }
            items.forEachIndexed { idx, item ->
                val f = if (item.localPath.isNotBlank()) File(item.localPath) else null
                val exists = f?.exists() == true
                val sizeKb = if (exists) "${(f!!.length() / 1024L).coerceAtLeast(1)} KB" else item.status
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = SoulyGlassUi.glassPillDrawable(SoulyGlassUi.COLOR_ELEVATED, SoulyGlassUi.COLOR_CYAN, 14f, 1)
                    setPadding(12, 10, 12, 10)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
                }
                card.addView(TextView(context).apply {
                    text = "📄 ${item.filename}"
                    textSize = 11.5f
                    paint.isFakeBoldText = true
                    setTextColor(SoulyGlassUi.COLOR_TEXT_PRIMARY)
                })
                card.addView(TextView(context).apply {
                    text = "${item.ts} • $sizeKb • ${item.localPath}"
                    textSize = 9.5f
                    textDirection = View.TEXT_DIRECTION_LTR
                    setTextColor(SoulyGlassUi.COLOR_TEXT_SECONDARY)
                })
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 6 }
                }
                row.addView(SoulyGlassUi.makeGlassActionButton(context, "فتح الملف", 0xFF064E3B.toInt(), SoulyGlassUi.COLOR_EMERALD) {
                    if (exists) {
                        runCatching {
                            val ext = f!!.extension.lowercase()
                            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
                            val contentUri = androidx.core.content.FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                f
                            )
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(contentUri, mime)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(intent)
                        }.onFailure {
                            context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    } else {
                        context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, SoulyGlassUi.dp(context, 32), 1f).apply { marginEnd = 4 }
                })
                row.addView(SoulyGlassUi.makeGlassActionButton(context, "إعادة", SoulyGlassUi.COLOR_SURFACE, SoulyGlassUi.COLOR_CYAN) {
                    if (item.url.startsWith("http")) {
                        onRetryUrl(item.url)
                        dialog.dismiss()
                    } else {
                        Toast.makeText(context, "ملف محلي مباشر (${item.filename})", Toast.LENGTH_SHORT).show()
                    }
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, SoulyGlassUi.dp(context, 32), 1f).apply { marginEnd = 4 }
                })
                row.addView(SoulyGlassUi.makeGlassActionButton(context, "حذف", 0xFF1F1224.toInt(), SoulyGlassUi.COLOR_ROSE) {
                    SoulyBrowserStore.deleteDownload(context, idx)
                    render()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, SoulyGlassUi.dp(context, 32), 1f)
                })
                card.addView(row)
                listBox.addView(card)
            }
        }

        render()
        dialog.setContentView(root)
        val dm = context.resources.displayMetrics
        dialog.window?.setLayout((dm.widthPixels * 0.94f).toInt(), (dm.heightPixels * 0.80f).toInt())
        dialog.show()
        return dialog
    }
}
