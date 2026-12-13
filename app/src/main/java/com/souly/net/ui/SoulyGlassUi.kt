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
import android.util.TypedValue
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
 * SoulyNet V2.0 Dark Glassmorphism UI System:
 * Strict palette (#070B14 base, #0C1426 surface, #0F172A elevated, #00F0FF cyan, #8B5CF6 violet),
 * ZERO blur / RenderEffect, fast transitions <= 120ms, touch targets >= 40dp, 1600ms tooltips.
 */
object SoulyGlassUi {

    const val COLOR_BASE = 0xFF070B14.toInt()
    const val COLOR_SURFACE = 0xFF0C1426.toInt()
    const val COLOR_ELEVATED = 0xFF0F172A.toInt()
    const val COLOR_CYAN = 0xFF00F0FF.toInt()
    const val COLOR_VIOLET = 0xFF8B5CF6.toInt()
    const val COLOR_EMERALD = 0xFF10B981.toInt()
    const val COLOR_AMBER = 0xFFF59E0B.toInt()
    const val COLOR_ROSE = 0xFFF43F5E.toInt()
    const val COLOR_TEXT_PRIMARY = 0xFFF8FAFC.toInt()
    const val COLOR_TEXT_SECONDARY = 0xFF94A3B8.toInt()

    const val ANIM_DURATION_MS = 110L
    const val MIN_TOUCH_DP = 40
    const val TOOLTIP_DELAY_MS = 1600L

    private val handler = Handler(Looper.getMainLooper())

    fun dp(context: Context, value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }

    /**
     * Zero-blur visibility transition strictly capped at <= 120ms (110ms).
     */
    fun animateVisibilityFast(view: View, visible: Boolean) {
        view.animate().cancel()
        if (visible) {
            if (view.visibility != View.VISIBLE) {
                view.alpha = 0f
                view.visibility = View.VISIBLE
            }
            view.animate()
                .alpha(1f)
                .setDuration(ANIM_DURATION_MS)
                .start()
        } else {
            if (view.visibility == View.GONE) return
            view.animate()
                .alpha(0f)
                .setDuration(ANIM_DURATION_MS)
                .withEndAction {
                    view.visibility = View.GONE
                    view.alpha = 1f
                }
                .start()
        }
    }

    fun glassCardDrawable(
        fillColor: Int = COLOR_SURFACE,
        borderColor: Int = COLOR_CYAN,
        radiusPx: Float = 28f,
        strokePx: Int = 2
    ): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(fillColor, COLOR_BASE)
        ).apply {
            cornerRadius = radiusPx
            setStroke(strokePx, borderColor)
        }
    }

    fun glassPillDrawable(
        fillColor: Int = COLOR_ELEVATED,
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
        accentColor: Int = COLOR_CYAN,
        contentBuilder: (container: LinearLayout, dismiss: () -> Unit) -> Unit
    ): Dialog {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = glassCardDrawable(COLOR_SURFACE, accentColor, 28f, 2)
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
            setTextColor(COLOR_TEXT_PRIMARY)
            paint.isFakeBoldText = true
            textDirection = View.TEXT_DIRECTION_ANY_RTL
        }
        titleCol.addView(tvTitle)

        if (!subtitle.isNullOrBlank()) {
            val tvSub = TextView(context).apply {
                text = subtitle
                textSize = 11f
                setTextColor(COLOR_TEXT_SECONDARY)
                textDirection = View.TEXT_DIRECTION_ANY_RTL
                setPadding(0, 4, 0, 0)
            }
            titleCol.addView(tvSub)
        }

        val touchMin = dp(context, MIN_TOUCH_DP)
        val btnClose = TextView(context).apply {
            text = "✕"
            textSize = 14f
            gravity = Gravity.CENTER
            minWidth = touchMin
            minHeight = touchMin
            setTextColor(COLOR_ROSE)
            background = glassPillDrawable(0xFF1F1224.toInt(), COLOR_ROSE, 16f, 1)
            setOnClickListener { dialog.dismiss() }
        }
        attachLongPressTooltip(btnClose, "إغلاق النافذة")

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
        accentColor: Int = COLOR_VIOLET,
        items: List<Pair<String, () -> Unit>>
    ): Dialog {
        val touchMin = dp(context, MIN_TOUCH_DP)
        return showGlassDialog(context, title, subtitle, accentColor) { container, dismiss ->
            items.forEach { (label, action) ->
                val row = TextView(context).apply {
                    text = label
                    textSize = 13f
                    minHeight = touchMin
                    setTextColor(0xFFE2E8F0.toInt())
                    textDirection = View.TEXT_DIRECTION_ANY_RTL
                    gravity = Gravity.CENTER_VERTICAL or Gravity.START
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    background = glassPillDrawable(COLOR_ELEVATED, 0xFF283A5E.toInt(), 16f, 1)
                    setPadding(22, 14, 22, 14)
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
        bgColor: Int = COLOR_ELEVATED,
        borderColor: Int = COLOR_CYAN,
        textColor: Int = COLOR_TEXT_PRIMARY,
        onClick: () -> Unit
    ): TextView {
        val touchMin = dp(context, MIN_TOUCH_DP)
        return TextView(context).apply {
            text = label
            textSize = 12f
            minHeight = touchMin
            minWidth = touchMin
            gravity = Gravity.CENTER
            paint.isFakeBoldText = true
            setTextColor(textColor)
            background = glassPillDrawable(bgColor, borderColor, 16f, 1)
            setPadding(18, 10, 18, 10)
            setOnClickListener { onClick() }
        }
    }

    /**
     * Long-press 1600ms tooltip hint for every icon button.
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
                    handler.postDelayed(r, TOOLTIP_DELAY_MS)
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
