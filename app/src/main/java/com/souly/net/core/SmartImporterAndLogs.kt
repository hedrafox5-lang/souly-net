package com.souly.net.core

import android.content.Context
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ImportPreviewStats(
    val sourceLabel: String,
    val cookiesCount: Int,
    val bookmarksCount: Int,
    val historyCount: Int,
    val rawPayload: String
)

/**
 * SoulyNet V2.5 (Phase 6):
 * - Smart Importer for Via / Chrome / Downloads exports with pre-merge preview,
 *   selective merge flags, and 1-step Undo snapshot.
 * - Filterable logs exporter (JSON & CSV).
 * - Runtime RAM ceiling check (<= 192MB target for OPPO A5s 3GB RAM).
 */
object SmartImporterAndLogs {

    private const val PREFS = "soulynet_importer_v25"
    private const val KEY_UNDO_SNAPSHOT = "undo_backup_json"

    fun scanDownloadsPreview(context: Context): List<ImportPreviewStats> {
        val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val out = mutableListOf<ImportPreviewStats>()
        val candidates = dlDir?.listFiles { f ->
            f.isFile && (f.name.endsWith(".json", true) || f.name.endsWith(".html", true) || f.name.endsWith(".csv", true))
        }?.sortedByDescending { it.lastModified() }?.take(8).orEmpty()

        candidates.forEach { file ->
            val raw = runCatching { file.readText() }.getOrDefault("")
            val cookies = Regex("\"name\"\\s*:", RegexOption.IGNORE_CASE).findAll(raw).count()
            val bookmarks = Regex("<A\\s+HREF=", RegexOption.IGNORE_CASE).findAll(raw).count()
            val history = Regex("https?://", RegexOption.IGNORE_CASE).findAll(raw).count()
            out.add(
                ImportPreviewStats(
                    sourceLabel = file.name,
                    cookiesCount = cookies,
                    bookmarksCount = bookmarks,
                    historyCount = history,
                    rawPayload = raw
                )
            )
        }
        return out
    }

    fun snapshotBeforeMerge(context: Context, config: SoulyNetConfig, activeUrl: String) {
        val snap = JSONObject().apply {
            put("ts", System.currentTimeMillis())
            put("active_url", activeUrl)
            put("prefs", config.exportAllPrefsJson())
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_UNDO_SNAPSHOT, snap.toString())
            .apply()
    }

    fun applySelectiveImport(
        context: Context,
        config: SoulyNetConfig,
        activeUrl: String,
        stats: ImportPreviewStats,
        mergeCookies: Boolean,
        mergeBookmarks: Boolean,
        mergeHistory: Boolean
    ): String {
        snapshotBeforeMerge(context, config, activeUrl)
        var imported = 0
        if (mergeCookies && stats.rawPayload.trim().startsWith("[")) {
            imported += runCatching { SoulyBrowserStore.importCookiesJson(stats.rawPayload) }.getOrDefault(0)
        }
        if (mergeBookmarks) {
            Regex("<A[^>]+HREF=\"(https?://[^\"]+)\"[^>]*>([^<]+)</A>", RegexOption.IGNORE_CASE)
                .findAll(stats.rawPayload)
                .take(100)
                .forEach { m ->
                    val url = m.groupValues[1]
                    val title = m.groupValues[2].trim().ifEmpty { url }
                    SoulyBrowserStore.toggleBookmark(context, title, url)
                    imported++
                }
        }
        if (mergeHistory) {
            Regex("https?://[^\\s\"'<>]+", RegexOption.IGNORE_CASE)
                .findAll(stats.rawPayload)
                .take(100)
                .forEach { m ->
                    SoulyBrowserStore.recordHistory(context, m.value.take(48), m.value)
                    imported++
                }
        }
        return "تم دمج $imported عنصر من ${stats.sourceLabel} (التراجع Undo متاح)"
    }

    fun undoLastMerge(context: Context, config: SoulyNetConfig): Boolean {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_UNDO_SNAPSHOT, null) ?: return false
        return runCatching {
            val snap = JSONObject(raw)
            snap.optJSONObject("prefs")?.let { config.importAllPrefsJson(it) }
            true
        }.getOrDefault(false)
    }

    fun exportFilteredLogsJson(context: Context, queryFilter: String = ""): String {
        val q = queryFilter.trim().lowercase(Locale.ROOT)
        val arr = JSONArray()
        AutoConfirmEngine.getRecentLogs(context)
            .filter {
                q.isEmpty() ||
                    it.actionLabel.lowercase(Locale.ROOT).contains(q) ||
                    it.accountCode.lowercase(Locale.ROOT).contains(q) ||
                    it.pageUrl.lowercase(Locale.ROOT).contains(q)
            }
            .forEach { e ->
                arr.put(
                    JSONObject().apply {
                        put("timestamp", e.timestamp)
                        put("account", e.accountCode)
                        put("source", e.sourceType)
                        put("label", e.actionLabel)
                        put("url", e.pageUrl)
                    }
                )
            }
        return arr.toString(2)
    }

    fun exportFilteredLogsCsv(context: Context, queryFilter: String = ""): String {
        val q = queryFilter.trim().lowercase(Locale.ROOT)
        val sb = StringBuilder("timestamp,account,source,label,url\n")
        AutoConfirmEngine.getRecentLogs(context)
            .filter {
                q.isEmpty() ||
                    it.actionLabel.lowercase(Locale.ROOT).contains(q) ||
                    it.accountCode.lowercase(Locale.ROOT).contains(q) ||
                    it.pageUrl.lowercase(Locale.ROOT).contains(q)
            }
            .forEach { e ->
                val cleanLabel = e.actionLabel.replace("\"", "\"\"")
                val cleanUrl = e.pageUrl.replace("\"", "\"\"")
                sb.append("\"${e.timestamp}\",\"${e.accountCode}\",\"${e.sourceType}\",\"$cleanLabel\",\"$cleanUrl\"\n")
            }
        return sb.toString()
    }

    fun writeExportFile(filenamePrefix: String, extension: String, content: String): File {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SoulyNet_Backups")
        if (!dir.exists()) dir.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val out = File(dir, "${filenamePrefix}_${stamp}.${extension}")
        out.writeText(content)
        return out
    }

    fun isAppHeapWithinBudgetMb(limitMb: Int = 192): Boolean {
        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)
        return usedMb <= limitMb
    }
}
