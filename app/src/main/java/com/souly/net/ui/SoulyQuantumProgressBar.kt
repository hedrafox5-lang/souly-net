package com.souly.net.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

enum class QuantumBarStyle(val id: String, val labelAr: String) {
    NEON("neon", "نيون متدرّج"),
    SEGMENTS("segments", "مقاطع الشبكة"),
    PULSE("pulse", "نبضي TTFB"),
    MINIMAL("minimal", "بسيط فائق")
}

enum class QuantumBarPosition(val id: String, val labelAr: String) {
    TOP_ABOVE_OMNI("top_above", "أعلى Omnibox"),
    TOP_BELOW_OMNI("top_below", "أسفل Omnibox"),
    BOTTOM_EDGE("bottom_edge", "حافة الشريط السفلي")
}

data class LoadHistoryRecord(
    val url: String,
    val durationMs: Long,
    val blockedCount: Int,
    val secure: Boolean
)

/**
 * Hardware-accelerated, zero-blur 34-capability Quantum Progress & Telemetry Bar
 * engineered for Android 8.1 (API 27) and 3GB RAM devices (OPPO A5s).
 */
class SoulyQuantumProgressBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0F172A.toInt() }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val zainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8B5CF6.toInt() }
    private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x6600F0FF }

    private var smoothProgress = 0f
    private var targetProgress = 0f
    private var zainProgress = 0f
    private var pulsePhase = 0f
    private var style: QuantumBarStyle = QuantumBarStyle.NEON
    private var semanticColorStart = 0xFF00F0FF.toInt()
    private var semanticColorMid = 0xFF8B5CF6.toInt()
    private var semanticColorEnd = 0xFF10B981.toInt()
    private var lowRam20Fps = false
    private var reducedMotion = false
    private var animator: ValueAnimator? = null
    private var lastDrawMs = 0L

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        val scale = runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        reducedMotion = scale <= 0.05f
    }

    fun applyStyle(newStyle: QuantumBarStyle) {
        style = newStyle
        invalidate()
    }

    fun setLowRamMode(enabled: Boolean) {
        lowRam20Fps = enabled
    }

    fun setSemanticState(state: String) {
        when (state) {
            "secure" -> {
                semanticColorStart = 0xFF00F0FF.toInt()
                semanticColorMid = 0xFF38BDF8.toInt()
                semanticColorEnd = 0xFF10B981.toInt()
            }
            "slow" -> {
                semanticColorStart = 0xFFF59E0B.toInt()
                semanticColorMid = 0xFFFBBF24.toInt()
                semanticColorEnd = 0xFFF97316.toInt()
            }
            "zain" -> {
                semanticColorStart = 0xFF8B5CF6.toInt()
                semanticColorMid = 0xFFA855F7.toInt()
                semanticColorEnd = 0xFF00F0FF.toInt()
            }
            "error" -> {
                semanticColorStart = 0xFFF43F5E.toInt()
                semanticColorMid = 0xFFFB7185.toInt()
                semanticColorEnd = 0xFFF59E0B.toInt()
            }
        }
        invalidate()
    }

    fun setProgressValue(rawPercent: Int) {
        val clamped = rawPercent.coerceIn(0, 100).toFloat()
        targetProgress = if (clamped in 1f..99f) clamped.coerceAtMost(92f) else clamped
        if (reducedMotion) {
            smoothProgress = targetProgress
            invalidate()
            return
        }
        animator?.cancel()
        animator = ValueAnimator.ofFloat(smoothProgress, targetProgress).apply {
            duration = if (clamped >= 100f) 180L else 220L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                smoothProgress = it.animatedValue as Float
                pulsePhase = (pulsePhase + 0.08f) % 1f
                invalidate()
            }
            start()
        }
    }

    fun setZainStepProgress(step: Int, total: Int) {
        zainProgress = if (total > 0) ((step.toFloat() / total.toFloat()) * 100f).coerceIn(0f, 100f) else 0f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = SystemClock.uptimeMillis()
        if (lowRam20Fps && now - lastDrawMs < 50L) return
        lastDrawMs = now

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        canvas.drawRect(0f, 0f, w, h, trackPaint)
        val isRtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val fillW = (smoothProgress / 100f).coerceIn(0f, 1f) * w
        val left = if (isRtl) w - fillW else 0f
        val right = if (isRtl) w else fillW

        barPaint.shader = LinearGradient(
            0f, 0f, w, 0f,
            intArrayOf(semanticColorStart, semanticColorMid, semanticColorEnd),
            null,
            Shader.TileMode.CLAMP
        )

        when (style) {
            QuantumBarStyle.NEON -> {
                canvas.drawRect(left, 0f, right, h, barPaint)
            }
            QuantumBarStyle.SEGMENTS -> {
                val segCount = 5
                val gap = 4f
                val segW = (w - gap * (segCount - 1)) / segCount
                val filledSegs = ((smoothProgress / 100f) * segCount).toInt().coerceIn(0, segCount)
                for (i in 0 until segCount) {
                    val sx = i * (segW + gap)
                    canvas.drawRect(sx, 0f, sx + segW, h, if (i <= filledSegs) barPaint else trackPaint)
                }
            }
            QuantumBarStyle.PULSE -> {
                canvas.drawRect(left, 0f, right, h, barPaint)
                val px = pulsePhase * w
                canvas.drawRect((px - 42f).coerceAtLeast(0f), 0f, (px + 42f).coerceAtMost(w), h, pulsePaint)
            }
            QuantumBarStyle.MINIMAL -> {
                barPaint.shader = null
                barPaint.color = semanticColorStart
                canvas.drawRect(left, 0f, right, h, barPaint)
            }
        }

        // Secondary bottom track for active Zain agent step progress
        if (zainProgress > 0f) {
            val zw = (zainProgress / 100f) * w
            val zLeft = if (isRtl) w - zw else 0f
            val zRight = if (isRtl) w else zw
            canvas.drawRect(zLeft, (h * 0.65f), zRight, h, zainPaint)
        }
    }
}

/**
 * Unified controller managing telemetry, timing, slow-load detection, Zain step progress,
 * download progress, AdBlock counts, RAM status, and last-5 load records.
 */
object SoulyProgressController {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var loadStartMs = 0L
    private var currentUrl = ""
    private var lastProgress = 0
    private var blockedThisPage = 0
    private var zainStepLabel = ""
    val recentLoads: ArrayDeque<LoadHistoryRecord> = ArrayDeque()

    fun onPageStart(bar: SoulyQuantumProgressBar?, telemetryLabel: TextView?, url: String) {
        loadStartMs = SystemClock.elapsedRealtime()
        currentUrl = url
        lastProgress = 8
        blockedThisPage = 0
        bar?.visibility = View.VISIBLE
        bar?.setSemanticState(if (url.startsWith("https")) "secure" else "slow")
        bar?.setProgressValue(12)
        telemetryLabel?.text = "اتصال آمن • 12%"
    }

    fun onProgress(bar: SoulyQuantumProgressBar?, telemetryLabel: TextView?, pct: Int, freeMb: Long) {
        lastProgress = pct
        val elapsedMs = (SystemClock.elapsedRealtime() - loadStartMs).coerceAtLeast(1L)
        val slow = elapsedMs > 4000L && pct < 85
        bar?.setLowRamMode(freeMb in 1..239)
        if (slow) bar?.setSemanticState("slow")
        bar?.setProgressValue(pct)
        val sec = String.format(Locale.US, "%.1fs", elapsedMs / 1000f)
        val stage = when {
            pct < 25 -> "DNS/TLS"
            pct < 60 -> "جلب الصفحة"
            pct < 92 -> "تجهيز DOM"
            else -> "اكتمال"
        }
        val zainPart = if (zainStepLabel.isNotBlank()) " | $zainStepLabel" else ""
        telemetryLabel?.text = "$stage $pct% • $sec • حجب:$blockedThisPage$zainPart"
    }

    fun onBlockedRequest() {
        blockedThisPage++
    }

    fun onZainStep(bar: SoulyQuantumProgressBar?, step: Int, total: Int) {
        zainStepLabel = if (total > 0) "زَيْن $step/$total" else ""
        bar?.setSemanticState("zain")
        bar?.setZainStepProgress(step, total)
    }

    fun onPageFinished(bar: SoulyQuantumProgressBar?, telemetryLabel: TextView?, url: String) {
        val elapsed = (SystemClock.elapsedRealtime() - loadStartMs).coerceAtLeast(1L)
        if (url.startsWith("http")) {
            recentLoads.addFirst(LoadHistoryRecord(url, elapsed, blockedThisPage, url.startsWith("https")))
            while (recentLoads.size > 5) recentLoads.removeLast()
        }
        bar?.setSemanticState("secure")
        bar?.setProgressValue(100)
        telemetryLabel?.text = "جاهز • ${String.format(Locale.US, "%.1fs", elapsed / 1000f)}"
        mainHandler.postDelayed({
            if (lastProgress >= 95 || zIsIdle()) {
                bar?.visibility = View.GONE
            }
        }, 260L)
    }

    private fun zIsIdle(): Boolean = zainStepLabel.isBlank()

    fun buildTelemetryChip(context: Context): TextView = TextView(context).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        gravity = Gravity.CENTER_VERTICAL
        textSize = 9.5f
        setTextColor(0xFF00F0FF.toInt())
        setPadding(8, 0, 8, 0)
        maxLines = 1
    }
}
