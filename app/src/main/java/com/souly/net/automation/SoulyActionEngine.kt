package com.souly.net.automation

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioManager
import android.media.ToneGenerator
import android.view.View
import com.souly.net.ui.SoulyGlassUi
import org.json.JSONArray
import org.json.JSONObject

enum class ExecutionMode(val labelAr: String) {
    INTERACTIVE("تفاعلي"),
    SILENT_AUTO("تلقائي هادئ"),
    LEARN_BY_WATCHING("تعلّم بالمشاهدة")
}

data class ActionStepRecord(
    val id: Long = 0L,
    val siteHost: String,
    val intentLabel: String,
    val actionType: String,
    val cssSelector: String,
    val fallbackText: String,
    val fallbackCoords: String,
    val valuePayload: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * Multi-layer SQLiteOpenHelper store for site actions, DOM fingerprints,
 * and TwT / TwTe export payloads (zero external ORM overhead).
 */
class SoulyActionStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "souly_actions_v23.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS action_steps (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                site_host TEXT NOT NULL,
                intent_label TEXT NOT NULL,
                action_type TEXT NOT NULL,
                css_selector TEXT NOT NULL,
                fallback_text TEXT NOT NULL,
                fallback_coords TEXT NOT NULL,
                value_payload TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("CREATE TABLE IF NOT EXISTS action_steps (id INTEGER PRIMARY KEY AUTOINCREMENT, site_host TEXT NOT NULL, intent_label TEXT NOT NULL, action_type TEXT NOT NULL, css_selector TEXT NOT NULL, fallback_text TEXT NOT NULL, fallback_coords TEXT NOT NULL, value_payload TEXT NOT NULL, created_at INTEGER NOT NULL)")
    }

    fun insertStep(step: ActionStepRecord): Long {
        val cv = ContentValues().apply {
            put("site_host", step.siteHost)
            put("intent_label", step.intentLabel)
            put("action_type", step.actionType)
            put("css_selector", step.cssSelector)
            put("fallback_text", step.fallbackText)
            put("fallback_coords", step.fallbackCoords)
            put("value_payload", step.valuePayload)
            put("created_at", step.createdAt)
        }
        return writableDatabase.insert("action_steps", null, cv)
    }

    fun listSteps(siteHost: String? = null, limit: Int = 60): List<ActionStepRecord> {
        val out = mutableListOf<ActionStepRecord>()
        val cursor = if (siteHost.isNullOrBlank()) {
            readableDatabase.rawQuery(
                "SELECT id, site_host, intent_label, action_type, css_selector, fallback_text, fallback_coords, value_payload, created_at FROM action_steps ORDER BY id DESC LIMIT ?",
                arrayOf(limit.toString())
            )
        } else {
            readableDatabase.rawQuery(
                "SELECT id, site_host, intent_label, action_type, css_selector, fallback_text, fallback_coords, value_payload, created_at FROM action_steps WHERE site_host = ? ORDER BY id DESC LIMIT ?",
                arrayOf(siteHost, limit.toString())
            )
        }
        cursor.use { c ->
            while (c.moveToNext()) {
                out.add(
                    ActionStepRecord(
                        id = c.getLong(0),
                        siteHost = c.getString(1),
                        intentLabel = c.getString(2),
                        actionType = c.getString(3),
                        cssSelector = c.getString(4),
                        fallbackText = c.getString(5),
                        fallbackCoords = c.getString(6),
                        valuePayload = c.getString(7),
                        createdAt = c.getLong(8)
                    )
                )
            }
        }
        return out
    }

    fun exportAsTwTeJson(flowName: String, siteHost: String? = null): String {
        val stepsArr = JSONArray()
        listSteps(siteHost, 50).reversed().forEachIndexed { idx, s ->
            stepsArr.put(
                JSONObject().apply {
                    put("order", idx + 1)
                    put("action", s.actionType)
                    put("intent", s.intentLabel)
                    put(
                        "multi_selector",
                        JSONObject().apply {
                            put("css", s.cssSelector)
                            put("text_desc", s.fallbackText)
                            put("fallback_coords", s.fallbackCoords)
                        }
                    )
                    put("value", s.valuePayload)
                }
            )
        }
        return JSONObject().apply {
            put("schema", "souly.twte.v2")
            put("name", flowName)
            put("site_host", siteHost ?: "any")
            put("steps", stepsArr)
        }.toString(2)
    }

    /**
     * Converts a natural-language instruction into structured DOM step records.
     */
    fun planFromNaturalText(siteHost: String, prompt: String): List<ActionStepRecord> {
        val clean = prompt.trim()
        val parts = clean.split(Regex("(?:ثم|وبعدها|and then|\\n)")).map { it.trim() }.filter { it.isNotEmpty() }
        val generated = mutableListOf<ActionStepRecord>()
        parts.forEachIndexed { i, part ->
            val lower = part.lowercase()
            val actionType = when {
                lower.contains("اكتب") || lower.contains("type") || lower.contains("ادخل") -> "type_text"
                lower.contains("مرر") || lower.contains("scroll") -> "scroll"
                else -> "click"
            }
            val selector = when {
                actionType == "type_text" -> "input:not([type=hidden]), textarea, [contenteditable=true]"
                lower.contains("بحث") || lower.contains("search") -> "button[type=submit], [aria-label*='search' i]"
                else -> "button, a[role=button], [role=button]"
            }
            val rec = ActionStepRecord(
                siteHost = siteHost.ifBlank { "default" },
                intentLabel = "خطوة ${i + 1}: $part",
                actionType = actionType,
                cssSelector = selector,
                fallbackText = part.take(36),
                fallbackCoords = "0.50,0.50",
                valuePayload = part
            )
            insertStep(rec)
            generated.add(rec)
        }
        return generated
    }
}

/**
 * Lightweight zero-blur Canvas overlay for #00F0FF element grounding confirmation rings
 * and #F43F5E CAPTCHA / human-verification alerts.
 */
class ElementGroundingCanvasOverlay(context: Context) : View(context) {

    private var highlightRect: RectF? = null
    private var isCaptchaAlert: Boolean = false

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = SoulyGlassUi.COLOR_CYAN
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = SoulyGlassUi.COLOR_CYAN
    }

    fun showElementTarget(left: Float, top: Float, right: Float, bottom: Float) {
        isCaptchaAlert = false
        strokePaint.color = SoulyGlassUi.COLOR_CYAN
        ringPaint.color = SoulyGlassUi.COLOR_CYAN
        highlightRect = RectF(left, top, right, bottom)
        visibility = VISIBLE
        invalidate()
    }

    fun showCaptchaAlertBorder() {
        isCaptchaAlert = true
        strokePaint.color = SoulyGlassUi.COLOR_ROSE
        ringPaint.color = SoulyGlassUi.COLOR_ROSE
        highlightRect = RectF(10f, 10f, (width - 10).coerceAtLeast(20).toFloat(), (height - 10).coerceAtLeast(20).toFloat())
        visibility = VISIBLE
        invalidate()
        playCaptchaBeep()
    }

    fun clearOverlay() {
        highlightRect = null
        isCaptchaAlert = false
        visibility = GONE
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val rect = highlightRect ?: return
        canvas.drawRoundRect(rect, 18f, 18f, strokePaint)
        if (!isCaptchaAlert) {
            canvas.drawCircle(rect.centerX(), rect.centerY(), 24f, ringPaint)
        }
    }

    private fun playCaptchaBeep() {
        runCatching {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 260)
        }
    }
}
