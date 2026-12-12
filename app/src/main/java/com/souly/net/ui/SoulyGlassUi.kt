package com.souly.net.ui

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * 3D Dark Glassmorphism UI builder (#070B14 base, cyan/violet borders)
 * replacing all plain white system AlertDialogs on Android 8.1 (API 27).
 */
object SoulyGlassUi {

    private val handler = Handler(Looper.getMainLooper())

    fun glassCardDrawable(
        fillColor: Int = 0xFF0C1426.toInt(),
        borderColor: Int = 0xFF00F0FF.toInt(),
        radiusPx: Float = 28f,
        strokePx: Int = 2
    ): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(fillColor, 0xFF070B14.toInt())
        ).apply {
            cornerRadius = radiusPx
            setStroke(strokePx, borderColor)
        }
    }

    fun glassPillDrawable(
        fillColor: Int = 0xFF131E36.toInt(),
        borderColor: Int = 0xFF334155.toInt(),
        radiusPx: Float = 18f,
        strokePx: Int = 1
    ): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = radiusPx
            setColor(fillColor)
            setStroke(strokePx, borderColor)
        }
    }

    fun showGlassDialog(
        context: Context,
        title: String,
        subtitle: String? = null,
        accentColor: Int = 0xFF00F0FF.toInt(),
        contentBuilder: (container: LinearLayout, dismiss: () -> Unit) -> Unit
    ): Dialog {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = glassCardDrawable(0xFF0E172A.toInt(), accentColor, 28f, 2)
            setPadding(28, 24, 28, 22)
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 12)
        }

        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val tvTitle = TextView(context).apply {
            text = title
            textSize = 15f
            setTextColor(0xFFF8FAFC.toInt())
            paint.isFakeBoldText = true
            textDirection = View.TEXT_DIRECTION_ANY_RTL
        }
        titleCol.addView(tvTitle)

        if (!subtitle.isNullOrBlank()) {
            val tvSub = TextView(context).apply {
                text = subtitle
                textSize = 11f
                setTextColor(0xFF94A3B8.toInt())
                textDirection = View.TEXT_DIRECTION_ANY_RTL
                setPadding(0, 4, 0, 0)
            }
            titleCol.addView(tvSub)
        }

        val btnClose = TextView(context).apply {
            text = "✕"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(0xFFF43F5E.toInt())
            background = glassPillDrawable(0xFF1F1224.toInt(), 0xFFF43F5E.toInt(), 16f, 1)
            setPadding(18, 6, 18, 6)
            setOnClickListener { dialog.dismiss() }
        }

        headerRow.addView(titleCol)
        headerRow.addView(btnClose)
        outer.addView(headerRow)

        val scroll = ScrollView(context).apply {
            isFillViewport = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        contentBuilder(body) { dialog.dismiss() }
        scroll.addView(body)
        outer.addView(scroll)

        dialog.setContentView(outer)
        val widthPx = (context.resources.displayMetrics.widthPixels * 0.93f).toInt()
        dialog.window?.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
        return dialog
    }

    fun showGlassMenu(
        context: Context,
        title: String,
        subtitle: String? = null,
        accentColor: Int = 0xFF8B5CF6.toInt(),
        items: List<Pair<String, () -> Unit>>
    ): Dialog {
        return showGlassDialog(context, title, subtitle, accentColor) { container, dismiss ->
            items.forEach { (label, action) ->
                val row = TextView(context).apply {
                    text = label
                    textSize = 13f
                    setTextColor(0xFFE2E8F0.toInt())
                    textDirection = View.TEXT_DIRECTION_ANY_RTL
                    gravity = Gravity.CENTER_VERTICAL or Gravity.START
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    background = glassPillDrawable(0xFF142038.toInt(), 0xFF283A5E.toInt(), 16f, 1)
                    setPadding(22, 16, 22, 16)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = 10
                    }
                    setOnClickListener {
                        dismiss()
                        action()
                    }
                }
                container.addView(row)
            }
        }
    }

    fun makeGlassActionButton(
        context: Context,
        label: String,
        bgColor: Int = 0xFF162440.toInt(),
        borderColor: Int = 0xFF00F0FF.toInt(),
        textColor: Int = 0xFFF8FAFC.toInt(),
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            textSize = 12f
            gravity = Gravity.CENTER
            paint.isFakeBoldText = true
            setTextColor(textColor)
            background = glassPillDrawable(bgColor, borderColor, 16f, 1)
            setPadding(18, 12, 18, 12)
            setOnClickListener { onClick() }
        }
    }

    /**
     * Long-press 1.6s tooltip hint for every icon button (per spec_soulynet_v1_1_pro_native_suite).
     */
    @SuppressLint("ClickableViewAccessibility")
    fun attachLongPressTooltip(view: View, hintText: String) {
        var pending: Runnable? = null
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pending?.let { handler.removeCallbacks(it) }
                    val r = Runnable {
                        Toast.makeText(v.context, "💡 $hintText", Toast.LENGTH_SHORT).show()
                    }
                    pending = r
                    handler.postDelayed(r, 1600L)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    pending?.let { handler.removeCallbacks(it) }
                    pending = null
                }
            }
            false
        }
    }
}
